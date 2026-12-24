package de.shop;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;

/** Auktionshaus und Kaufauftraege. */
class Market implements Listener {
    private final Set<UUID> searching = ConcurrentHashMap.newKeySet();
    private final ShopPlugin plugin;
    Market(ShopPlugin plugin) { this.plugin = plugin; }

    private Menu list(Player p, String title, String path, int page, IntConsumer open, BiConsumer<Integer, String> entry) {
        Menu m = new Menu(title);
        ConfigurationSection s = plugin.data.getConfigurationSection(path);
        List<String> ids = s == null ? List.of() : new ArrayList<>(s.getKeys(false));
        for (int i = 0; i < 45 && page * 45 + i < ids.size(); i++) entry.accept(i, ids.get(page * 45 + i));
        m.bottomBar();
        if (page > 0) m.set(45, Menu.icon(Material.ARROW, "§7Vorherige Seite"), e -> open.accept(page - 1));
        if ((page + 1) * 45 < ids.size()) m.set(53, Menu.icon(Material.ARROW, "§7Nächste Seite"), e -> open.accept(page + 1));
        return m;
    }

    private String newId() { return UUID.randomUUID().toString(); }

    private int count(Player p, ItemStack item) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents())
            if (s != null && s.isSimilar(item)) n += s.getAmount();
        return n;
    }

    private void take(Player p, ItemStack item, int amount) {
        ItemStack[] c = p.getInventory().getStorageContents();
        for (int i = 0; i < c.length && amount > 0; i++) {
            if (c[i] == null || !c[i].isSimilar(item)) continue;
            int n = Math.min(amount, c[i].getAmount());
            c[i].setAmount(c[i].getAmount() - n);
            amount -= n;
        }
        p.getInventory().setStorageContents(c);
    }

    private void pick(Player p, String title, Consumer<ItemStack> chosen, Runnable back) {
        Menu m = new Menu(title);
        m.set(22, Menu.icon(Material.HOPPER, "§eKlicke unten auf ein Item in deinem Inventar"), null);
        m.set(45, Menu.icon(Material.ARROW, "§7Zurück"), e -> back.run());
        m.ownClick = chosen;
        p.openInventory(m.inv);
    }

    // ---------- Auktionshaus ----------
    void auctions(Player p, int page) {
        Menu[] m = new Menu[1];
        List<Runnable> fill = new ArrayList<>();
        m[0] = list(p, "§8Auktionshaus", "ah", page, n -> auctions(p, n), (slot, id) -> fill.add(() -> {
            String k = "ah." + id;
            ItemStack item = plugin.data.getItemStack(k + ".item");
            long price = plugin.data.getLong(k + ".price");
            UUID owner = UUID.fromString(plugin.data.getString(k + ".owner"));
            boolean own = owner.equals(p.getUniqueId());
            m[0].set(slot, Menu.label(item, null, "§7Preis: §a" + plugin.fmt(price),
                    "§7Von: §f" + Bukkit.getOfflinePlayer(owner).getName(),
                    own ? "§cKlick: zurücknehmen" : "§eKlick: kaufen"), e -> {
                if (own) finishAuction(p, k, item, 0, owner);
                else confirm(p, item, "§a§lKaufen", price, () -> finishAuction(p, k, item, price, owner), () -> auctions(p, page));
            });
        }));
        fill.forEach(Runnable::run);
        m[0].set(49, Menu.icon(Material.EMERALD, "§aItem anbieten"), e -> pick(p, "§8Item anbieten", item -> {
            int invSlot = -1;
            for (int i = 0; i < 36; i++)
                if (item.equals(p.getInventory().getItem(i))) { invSlot = i; break; }
            if (invSlot < 0) return;
            int from = invSlot;
            Menu.amount(p, "§8Preis (ganzer Stapel)", item, 100, 1_000_000_000L, true,
                    n -> "§7Preis: §a" + plugin.fmt(n), n -> {
                        if (!item.equals(p.getInventory().getItem(from))) { p.sendMessage("§cItem nicht mehr da."); return; }
                        p.getInventory().setItem(from, null);
                        String k = "ah." + newId();
                        plugin.data.set(k + ".item", item);
                        plugin.data.set(k + ".price", n);
                        plugin.data.set(k + ".owner", p.getUniqueId().toString());
                        plugin.save();
                        p.sendMessage("§aAngebot erstellt.");
                    }, () -> auctions(p, 0));
        }, () -> auctions(p, 0)));
        p.openInventory(m[0].inv);
    }

    /** /ah sell <preis>: den Stapel in der Hand anbieten. */
    void sellHand(Player p, long price) {
        ItemStack item = p.getInventory().getItemInMainHand().clone();
        if (item.getType().isAir()) { p.sendMessage("§cNimm zuerst ein Item in die Hand."); return; }
        if (price <= 0 || price > 1_000_000_000L) { p.sendMessage("§cUngültiger Preis. Beispiel: /ah sell 500 oder /ah sell 1k"); return; }
        p.getInventory().setItemInMainHand(null);
        String k = "ah." + newId();
        plugin.data.set(k + ".item", item);
        plugin.data.set(k + ".price", price);
        plugin.data.set(k + ".owner", p.getUniqueId().toString());
        plugin.save();
        p.sendMessage("§aIm Auktionshaus für " + plugin.fmt(price) + " angeboten.");
    }

    private void confirm(Player p, ItemStack item, String button, long price, Runnable buy, Runnable back) {
        Menu m = new Menu("§8Kauf bestätigen");
        boolean[] done = {false};
        m.set(22, item, null);
        m.set(45, Menu.icon(Material.ARROW, "§7Zurück"), e -> back.run());
        m.set(49, Menu.icon(Material.EMERALD, button, "§7Gesamt: §a" + plugin.fmt(price)), e -> {
            if (done[0]) return;
            done[0] = true;
            p.closeInventory();
            buy.run();
        });
        p.openInventory(m.inv);
    }

    private void finishAuction(Player p, String k, ItemStack item, long price, UUID owner) {
        if (!plugin.data.contains(k)) { p.sendMessage("§cAngebot ist schon weg."); p.closeInventory(); return; }
        if (price > 0 && !plugin.pay(p, price)) return;
        plugin.data.set(k, null);
        if (price > 0) plugin.add(owner, price); else plugin.save();
        ShopPlugin.give(p, item, item.getAmount());
        p.closeInventory();
        p.sendMessage("§aItem erhalten.");
    }

    // ---------- Kaufauftraege ----------
    void orders(Player p, int page) {
        Menu[] m = new Menu[1];
        List<Runnable> fill = new ArrayList<>();
        m[0] = list(p, "§8Kaufaufträge", "order", page, n -> orders(p, n), (slot, id) -> fill.add(() -> {
            String k = "order." + id;
            ItemStack item = plugin.data.getItemStack(k + ".item");
            long price = plugin.data.getLong(k + ".price");
            int left = plugin.data.getInt(k + ".left");
            UUID owner = UUID.fromString(plugin.data.getString(k + ".owner"));
            boolean own = owner.equals(p.getUniqueId());
            m[0].set(slot, Menu.label(item, null, "§7Pro Stück: §a" + plugin.fmt(price), "§7Gesucht: §f" + left,
                    "§7Von: §f" + Bukkit.getOfflinePlayer(owner).getName(),
                    own ? "§cShift-Klick: abbrechen" : "§eKlick: liefern"), e -> {
                if (own) {
                    if (e.isShiftClick() && plugin.data.contains(k)) {
                        long refund = plugin.data.getInt(k + ".left") * price;
                        plugin.data.set(k, null);
                        plugin.add(owner, refund);
                        orders(p, page);
                    }
                } else deliver(p, k, item, price, owner);
            });
        }));
        fill.forEach(Runnable::run);
        m[0].set(48, Menu.icon(Material.CHEST, "§6Abholfach"), e -> collect(p, 0));
        m[0].set(49, Menu.icon(Material.OAK_SIGN, "§aItem suchen (neuer Auftrag)"), e -> ask(p));
        p.openInventory(m[0].inv);
    }

    /** Spieler tippt den Item-Namen in den Chat. */
    private void ask(Player p) {
        p.closeInventory();
        searching.add(p.getUniqueId());
        p.sendMessage("§d§lOrder: §7Schreib den Item-Namen in den Chat (englisch, z. B. §fdiamond§7 oder §foak log§7).");
        p.sendMessage("§7Zum Abbrechen schreib §cabbrechen§7.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void chat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        if (!searching.remove(p.getUniqueId())) return;
        e.setCancelled(true); // Eingabe nicht im Chat anzeigen
        String text = e.getMessage().trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        // Chat laeuft nebenher, Menues nur im Haupt-Thread oeffnen
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (text.equals("abbrechen")) orders(p, 0);
            else results(p, text);
        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) { searching.remove(e.getPlayer().getUniqueId()); }

    private void results(Player p, String text) {
        List<Material> found = Arrays.stream(Material.values())
                .filter(x -> !x.name().startsWith("LEGACY_") && x.isItem() && !x.isAir()
                        && x.name().toLowerCase(Locale.ROOT).contains(text))
                .sorted(Comparator.comparingInt(x -> x.name().length()))
                .limit(45).toList();
        Menu m = new Menu("§8Suche: " + (text.length() > 20 ? text.substring(0, 20) : text));
        for (int i = 0; i < found.size(); i++) {
            Material mat = found.get(i);
            m.set(i, new ItemStack(mat), e -> order(p, new ItemStack(mat)));
        }
        if (found.isEmpty()) m.set(22, Menu.icon(Material.BARRIER, "§cNichts gefunden"), null);
        m.bottomBar();
        m.set(45, Menu.icon(Material.ARROW, "§7Zurück"), e -> orders(p, 0));
        m.set(49, Menu.icon(Material.OAK_SIGN, "§eNeu suchen"), e -> ask(p));
        m.ownClick = item -> order(p, item.asOne());
        p.openInventory(m.inv);
    }

    private void order(Player p, ItemStack item) {
        Menu.amount(p, "§8Anzahl", item, 1, 2304, false, n -> "§7Stück: §f" + n,
                count -> Menu.amount(p, "§8Preis pro Stück", item, 10, 1_000_000L, true,
                        n -> "§7Gesamt: §a" + plugin.fmt(n * count),
                        price -> confirm(p, Menu.label(item, null, "§7Anzahl: §f" + count,
                                        "§7Pro Stück: §a" + plugin.fmt(price)),
                                "§a§lAuftrag bestätigen", price * count, () -> {
                                    if (!plugin.pay(p, price * count)) return;
                                    String k = "order." + newId();
                                    plugin.data.set(k + ".item", item);
                                    plugin.data.set(k + ".price", price);
                                    plugin.data.set(k + ".left", (int) count);
                                    plugin.data.set(k + ".owner", p.getUniqueId().toString());
                                    plugin.save();
                                    p.sendMessage("§aAuftrag erstellt.");
                                    orders(p, 0);
                                }, () -> orders(p, 0)),
                        () -> orders(p, 0)),
                () -> orders(p, 0));
    }

    private void deliver(Player p, String k, ItemStack item, long price, UUID owner) {
        int max = Math.min(count(p, item), plugin.data.getInt(k + ".left"));
        if (max <= 0) { p.sendMessage("§cDu hast dieses Item nicht."); return; }
        Menu.amount(p, "§8Liefern", item, max, max, false, n -> "§7Du bekommst: §a" + plugin.fmt(n * price), n -> {
            int left = plugin.data.getInt(k + ".left");
            if (!plugin.data.contains(k) || n > left || count(p, item) < n) {
                p.sendMessage("§cAuftrag oder Inventar hat sich geändert.");
                return;
            }
            take(p, item, (int) n);
            if (n == left) plugin.data.set(k, null);
            else plugin.data.set(k + ".left", left - (int) n);
            String box = "box." + owner + "." + newId();
            plugin.data.set(box + ".item", item);
            plugin.data.set(box + ".amount", (int) n);
            plugin.add(p.getUniqueId(), n * price);
            p.sendMessage("§aGeliefert für " + plugin.fmt(n * price));
        }, () -> orders(p, 0));
    }

    private void collect(Player p, int page) {
        String path = "box." + p.getUniqueId();
        Menu[] m = new Menu[1];
        List<Runnable> fill = new ArrayList<>();
        m[0] = list(p, "§8Abholfach", path, page, n -> collect(p, n), (slot, id) -> fill.add(() -> {
            String k = path + "." + id;
            ItemStack item = plugin.data.getItemStack(k + ".item");
            int amount = plugin.data.getInt(k + ".amount");
            m[0].set(slot, Menu.label(item, null, "§7Menge: §f" + amount, "§eKlick: abholen"), e -> {
                if (!plugin.data.contains(k)) return;
                plugin.data.set(k, null);
                plugin.save();
                ShopPlugin.give(p, item, amount);
                collect(p, 0);
            });
        }));
        fill.forEach(Runnable::run);
        m[0].set(49, Menu.icon(Material.BARRIER, "§7Zurück"), e -> orders(p, 0));
        p.openInventory(m[0].inv);
    }
}
