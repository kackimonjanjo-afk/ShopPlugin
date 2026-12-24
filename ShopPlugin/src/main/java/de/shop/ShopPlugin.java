package de.shop;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.*;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class ShopPlugin extends JavaPlugin implements Listener {
    static final long MAX = 1_000_000_000_000L;
    YamlConfiguration data;
    Shop shop;
    Market market;
    Worth worth;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "shop.yml").exists()) saveResource("shop.yml", false);
        if (!new File(getDataFolder(), "worth.yml").exists()) saveResource("worth.yml", false);
        data = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "data.yml"));
        shop = new Shop(this);
        worth = new Worth(this);
        market = new Market(this);
        getServer().getPluginManager().registerEvents(market, this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new Menu.Events(this), this);
        getServer().getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers().forEach(this::board), 20, 20);
    }

    @Override
    public void onDisable() {
        // Offene Menues schliessen, damit Items aus /sell zurueckgegeben werden
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
        save();
    }

    void save() {
        try { data.save(new File(getDataFolder(), "data.yml")); }
        catch (IOException e) { getLogger().severe("data.yml konnte nicht gespeichert werden: " + e); }
    }

    // ---------- Waehrung ----------
    long money(UUID id) { return data.getLong("money." + id, getConfig().getLong("startgeld")); }
    void setMoney(UUID id, long v) { data.set("money." + id, Math.max(0, Math.min(MAX, v))); save(); }
    void add(UUID id, long v) { setMoney(id, money(id) + v); }
    boolean pay(Player p, long v) {
        if (v < 0 || money(p.getUniqueId()) < v) { p.sendMessage("§cDu hast nicht genug Geld!"); return false; }
        add(p.getUniqueId(), -v);
        return true;
    }
    String fmt(long v) {
        long unit = v >= 1_000_000_000 ? 1_000_000_000 : v >= 1_000_000 ? 1_000_000 : v >= 1_000 ? 1_000 : 1;
        String suffix = unit == 1_000_000_000 ? "B" : unit == 1_000_000 ? "M" : unit == 1_000 ? "k" : "";
        // abrunden, damit nie mehr angezeigt wird als man hat
        String n = java.math.BigDecimal.valueOf(v)
                .divide(java.math.BigDecimal.valueOf(unit), 2, java.math.RoundingMode.DOWN)
                .stripTrailingZeros().toPlainString() + suffix;
        return "$" + n;
    }

    // ---------- Items ----------
    static void give(Player p, ItemStack item, int amount) {
        while (amount > 0) {
            ItemStack s = item.clone();
            s.setAmount(Math.min(amount, s.getMaxStackSize()));
            amount -= s.getAmount();
            p.getInventory().addItem(s).values().forEach(r -> p.getWorld().dropItem(p.getLocation(), r));
        }
    }

    // ---------- Scoreboard ----------
    /** Farbverlauf von Lila nach Tuerkis, fett. */
    private static String gradient(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            double f = text.length() < 2 ? 0 : (double) i / (text.length() - 1);
            String hex = String.format("%02x%02x%02x", (int) (168 - 168 * f), (int) (85 + 144 * f), (int) (247 + 8 * f));
            out.append("§x");
            for (char c : hex.toCharArray()) out.append('§').append(c);
            out.append("§l").append(text.charAt(i));
        }
        return out.toString();
    }

    /** Ryze Shards aus dem Plugin RyzeShards, "-" wenn es nicht laeuft. */
    @SuppressWarnings("unchecked")
    private String ryze(UUID id) {
        var plugin = getServer().getPluginManager().getPlugin("RyzeShards");
        if (plugin != null && plugin.isEnabled() && plugin instanceof java.util.function.ToLongFunction<?> f)
            return String.valueOf(((java.util.function.ToLongFunction<UUID>) f).applyAsLong(id));
        return "-";
    }

    /** Rang aus LuckPerms: Prefix, sonst Gruppenname. Per Reflection, damit die pom.xml LuckPerms nicht braucht. */
    private String rank(Player p) {
        var plugin = getServer().getPluginManager().getPlugin("LuckPerms");
        if (plugin == null || !plugin.isEnabled()) return "-";
        try {
            ClassLoader cl = plugin.getClass().getClassLoader();
            Object lp = cl.loadClass("net.luckperms.api.LuckPermsProvider").getMethod("get").invoke(null);
            Object adapter = cl.loadClass("net.luckperms.api.LuckPerms")
                    .getMethod("getPlayerAdapter", Class.class).invoke(lp, Player.class);
            Class<?> type = cl.loadClass("net.luckperms.api.platform.PlayerAdapter");
            Object meta = type.getMethod("getMetaData", Object.class).invoke(adapter, p);
            String prefix = (String) cl.loadClass("net.luckperms.api.cacheddata.CachedMetaData")
                    .getMethod("getPrefix").invoke(meta);
            if (prefix != null && !prefix.isBlank()) return ChatColor.translateAlternateColorCodes('&', prefix.strip());
            Object user = type.getMethod("getUser", Object.class).invoke(adapter, p);
            String group = (String) cl.loadClass("net.luckperms.api.model.user.User")
                    .getMethod("getPrimaryGroup").invoke(user);
            return group.substring(0, 1).toUpperCase(Locale.ROOT) + group.substring(1);
        } catch (ReflectiveOperationException e) {
            return "-";
        }
    }

    private void board(Player p) {
        String name = getConfig().getString("server-name", "Ryze SMP");
        Scoreboard b = p.getScoreboard();
        Objective o = b.getObjective("shop");
        if (o == null) {
            b = Bukkit.getScoreboardManager().getNewScoreboard();
            o = b.registerNewObjective("shop", Criteria.DUMMY, gradient(name));
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank()); // rote Zahlen ausblenden
            p.setScoreboard(b);
        }
        long minutes = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200; // Statistik zaehlt Ticks
        String line = "§8§m                      ";
        String[] lines = {
                line,
                "§d§l│ §f" + p.getName(),
                "§d§l│ §7Rang: §f" + rank(p),
                " ",
                "§6◆ §7Geld: §e" + fmt(money(p.getUniqueId())),
                "§d✦ §7Ryze: §d" + ryze(p.getUniqueId()),
                "§a⚔ §7Kills: §a" + p.getStatistic(Statistic.PLAYER_KILLS),
                "§c☠ §7Deaths: §c" + p.getStatistic(Statistic.DEATHS),
                "§b⌚ §7Playtime: §b" + (minutes / 60) + "h " + (minutes % 60) + "m",
                line,
                "§d" + getConfig().getString("server-ip", "ryzesmp.mcwhost.de")
        };
        for (int i = 0; i < lines.length; i++) {
            String key = ChatColor.values()[i] + "§r";
            Team t = b.getTeam("l" + i);
            if (t == null) { t = b.registerNewTeam("l" + i); t.addEntry(key); o.getScore(key).setScore(lines.length - i); }
            t.setPrefix(lines[i]);
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent e) { UUID id = e.getPlayer().getUniqueId();
        if (!data.contains("money." + id)) setMoney(id, money(id)); // fuer /baltop merken
        board(e.getPlayer());
    }

    /** Unsere Geld-Befehle haben Vorrang vor Skript, Essentials usw. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void override(org.bukkit.event.player.PlayerCommandPreprocessEvent e) {
        String[] parts = e.getMessage().substring(1).split(" ", 2);
        String own = switch (parts[0].toLowerCase(Locale.ROOT)) {
            case "bal", "balance", "money" -> "money";
            case "baltop", "balancetop" -> "baltop";
            case "pay" -> "pay";
            case "sell" -> "sell";
            case "worth" -> "worth";
            default -> null;
        };
        if (own != null) e.setMessage("/shopplugin:" + own + (parts.length > 1 ? " " + parts[1] : ""));
    }

    // ---------- Befehle ----------
    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        String c = cmd.getName();
        if (c.equals("eco")) {
            Player t = a.length == 3 ? Bukkit.getPlayerExact(a[1]) : null;
            long v = a.length == 3 ? number(a[2]) : -1;
            if (t == null || v < 0 || !List.of("give", "take", "set").contains(a[0])) return false;
            if (a[0].equals("set")) setMoney(t.getUniqueId(), v);
            else add(t.getUniqueId(), a[0].equals("give") ? v : -v);
            sender.sendMessage("§aNeuer Kontostand: " + fmt(money(t.getUniqueId())));
            return true;
        }
        if (!(sender instanceof Player p)) return true;
        switch (c) {
            case "money" -> {
                OfflinePlayer t = a.length == 0 ? p : Bukkit.getOfflinePlayerIfCached(a[0]);
                if (t == null) p.sendMessage("§cSpieler nicht gefunden.");
                else p.sendMessage("§7Kontostand von §f" + t.getName() + "§7: §a" + fmt(money(t.getUniqueId())));
            }
            case "baltop" -> baltop(p);
            case "worth" -> {
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) p.sendMessage("§cNimm ein Item in die Hand.");
                else {
                    long one = shop.sellPrice(hand);
                    p.sendMessage("§7Wert: §a" + fmt(one) + " §7pro Stück, ganzer Stapel §a" + fmt(one * hand.getAmount()));
                }
            }
            case "pay" -> {
                Player t = a.length == 2 ? Bukkit.getPlayerExact(a[0]) : null;
                long v = a.length == 2 ? number(a[1]) : -1;
                if (t == null || t == p || v <= 0) return false;
                if (pay(p, v)) {
                    add(t.getUniqueId(), v);
                    p.sendMessage("§aDu hast " + fmt(v) + " gesendet.");
                    t.sendMessage("§a" + p.getName() + " hat dir " + fmt(v) + " gesendet.");
                }
            }
            case "shop" -> shop.command(p, a);
            case "sell" -> shop.sell(p);
            case "ah" -> {
                if (a.length == 0) market.auctions(p, 0);
                else if (a.length == 2 && a[0].equalsIgnoreCase("sell")) market.sellHand(p, number(a[1]));
                else p.sendMessage("§eBenutzung: /ah oder /ah sell <preis>");
            }
            case "order" -> market.orders(p, 0);
        }
        return true;
    }

    /** Die 45 reichsten Spieler als Koepfe. */
    private void baltop(Player p) {
        var section = data.getConfigurationSection("money");
        List<String> ids = section == null ? new ArrayList<>() : new ArrayList<>(section.getKeys(false));
        ids.sort(Comparator.comparingLong((String id) -> data.getLong("money." + id)).reversed());
        Menu m = new Menu("§8Top Kontostände");
        for (int i = 0; i < Math.min(45, ids.size()); i++) {
            OfflinePlayer t = Bukkit.getOfflinePlayer(UUID.fromString(ids.get(i)));
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            var meta = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(t);
            head.setItemMeta(meta);
            m.set(i, Menu.label(head, "§d#" + (i + 1) + " §f" + t.getName(),
                    "§7Geld: §a" + fmt(data.getLong("money." + ids.get(i)))), null);
        }
        p.openInventory(m.inv);
    }

    /** Versteht 500, 1k, 1.5k, 2m. -1 = ungueltig. */
    static long number(String s) {
        s = s.toLowerCase(Locale.ROOT).replace(',', '.');
        long unit = s.endsWith("k") ? 1_000 : s.endsWith("m") ? 1_000_000 : 1;
        if (unit > 1) s = s.substring(0, s.length() - 1);
        if (!s.matches("\\d+(\\.\\d+)?")) return -1;
        return Math.min(MAX, (long) (Double.parseDouble(s) * unit));
    }
}
