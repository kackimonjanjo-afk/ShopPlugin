package de.shop;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;

class Shop {
    private static final String[] CATS = {"pvp", "bloecke", "nether", "end"};
    private final ShopPlugin plugin;
    private YamlConfiguration yml;

    Shop(ShopPlugin plugin) { this.plugin = plugin; load(); }

    private File file() { return new File(plugin.getDataFolder(), "shop.yml"); }
    private void load() { yml = YamlConfiguration.loadConfiguration(file()); }

    private List<Map<?, ?>> entries(String cat) { return new ArrayList<>(yml.getMapList(cat)); }

    private static ItemStack item(Map<?, ?> e) {
        if (e.get("item") instanceof ItemStack s) return s.clone();
        Material m = Material.matchMaterial(String.valueOf(e.get("material")));
        if (m == null || !m.isItem() || m.isAir()) return null;
        ItemStack s = new ItemStack(m);
        if (e.get("enchants") instanceof Map<?, ?> enchants)
            enchants.forEach((name, level) -> {
                var ench = org.bukkit.Registry.ENCHANTMENT.get(org.bukkit.NamespacedKey.minecraft(String.valueOf(name)));
                if (ench != null && level instanceof Number n) s.addUnsafeEnchantment(ench, n.intValue());
            });
        return s;
    }

    private static long price(Map<?, ?> e, String key) {
        return e.get(key) instanceof Number n ? Math.max(0, Math.min(1_000_000_000L, n.longValue())) : 0;
    }

    private void store(String cat, List<Map<?, ?>> list) {
        yml.set(cat, list);
        try { yml.save(file()); } catch (IOException e) { plugin.getLogger().severe(e.toString()); }
    }

    void command(Player p, String[] a) {
        if (a.length == 0) { main(p); return; }
        if (!p.hasPermission("shop.admin")) { p.sendMessage("§cKeine Rechte."); return; }
        if (a[0].equals("reload")) {
            load(); plugin.reloadConfig(); plugin.worth.load(); p.sendMessage("§aNeu geladen.");
        } else if (a[0].equals("add") && a.length == 4 && List.of(CATS).contains(a[1])) {
            ItemStack hand = p.getInventory().getItemInMainHand().clone();
            long buy = ShopPlugin.number(a[2]), sell = ShopPlugin.number(a[3]);
            if (hand.getType().isAir() || buy <= 0 || sell < 0 || sell > buy) {
                p.sendMessage("§cItem in die Hand nehmen. Kaufpreis > 0, Verkaufspreis zwischen 0 und Kaufpreis.");
                return;
            }
            hand.setAmount(1);
            List<Map<?, ?>> list = entries(a[1]);
            list.removeIf(e -> hand.isSimilar(item(e)));
            if (list.size() >= 45) { p.sendMessage("§cKategorie ist voll (45)."); return; }
            list.add(Map.of("item", hand, "buy", buy, "sell", sell));
            store(a[1], list);
            p.sendMessage("§aGespeichert.");
        } else if (a[0].equals("edit") && a.length == 2 && List.of(CATS).contains(a[1])) {
            category(p, a[1], true);
        } else {
            p.sendMessage("§e/shop add <pvp|bloecke|nether|end> <kaufpreis> <verkaufspreis>\n§e/shop edit <kategorie>\n§e/shop reload");
        }
    }

    private void main(Player p) {
        Menu m = new Menu("§8Shop");
        Material[] icons = {Material.DIAMOND_SWORD, Material.GRASS_BLOCK, Material.NETHERRACK, Material.END_STONE};
        String[] names = {"§cPvP", "§aBlöcke", "§4Nether", "§5End"};
        int[] slots = {19, 21, 23, 25};
        for (int i = 0; i < 4; i++) {
            String cat = CATS[i];
            m.set(slots[i], Menu.icon(icons[i], names[i]), e -> category(p, cat, false));
        }
        p.openInventory(m.inv);
    }

    private void category(Player p, String cat, boolean edit) {
        Menu m = new Menu(edit ? "§cBearbeiten: " + cat : "§8Shop: " + cat);
        List<Map<?, ?>> list = entries(cat);
        for (int i = 0; i < Math.min(45, list.size()); i++) {
            Map<?, ?> entry = list.get(i);
            ItemStack item = item(entry);
            if (item == null) continue;
            long buy = price(entry, "buy");
            m.set(i, Menu.label(item, null, "§7Kaufen: §a" + plugin.fmt(buy),
                    edit ? "§cShift+Rechtsklick: entfernen" : "§eKlick zum Kaufen"), e -> {
                if (edit) {
                    if (!e.isShiftClick() || !e.isRightClick()) return;
                    List<Map<?, ?>> now = entries(cat);
                    now.remove(entry);
                    store(cat, now);
                    category(p, cat, true);
                } else if (buy > 0) {
                    Menu.amount(p, "§8Kaufen", item, 1, 2304, false,
                            n -> "§7Gesamt: §a" + plugin.fmt(n * buy),
                            n -> {
                                if (!plugin.pay(p, n * buy)) return;
                                ShopPlugin.give(p, item, (int) n);
                                p.sendMessage("§a" + n + "x für " + plugin.fmt(n * buy) + " gekauft.");
                            },
                            () -> category(p, cat, false));
                }
            });
        }
        m.bottomBar();
        m.set(45, Menu.icon(Material.ARROW, "§7Zurück"), e -> main(p));
        p.openInventory(m.inv);
    }

    /** Verkaufspreis eines unveraenderten Shop-Materials, 0 = nicht im Shop. */
    long shopSell(Material m) {
        for (String cat : CATS)
            for (Map<?, ?> e : entries(cat))
                if (new ItemStack(m).isSimilar(item(e))) return price(e, "sell");
        return 0;
    }

    private long sellPrice(ItemStack s) {
        for (String cat : CATS)
            for (Map<?, ?> e : entries(cat))
                if (s.isSimilar(item(e))) return price(e, "sell");
        return filled(s) ? 0 : plugin.worth.get(s.getType());
    }

    /** Volle Shulkerkisten und Buendel nicht verkaufen, sonst ist der Inhalt weg. */
    private static boolean filled(ItemStack s) {
        var meta = s.getItemMeta();
        if (meta instanceof org.bukkit.inventory.meta.BundleMeta b && b.hasItems()) return true;
        return meta instanceof org.bukkit.inventory.meta.BlockStateMeta m
                && m.getBlockState() instanceof org.bukkit.block.Container c && !c.getInventory().isEmpty();
    }

    void sell(Player p) {
        Menu m = new Menu("§8Verkaufen - Items reinlegen");
        m.editable = true;
        m.bottomBar();
        m.set(49, Menu.icon(Material.EMERALD, "§a§lVerkaufen"), e -> {
            long total = 0;
            for (int i = 0; i < 45; i++) {
                ItemStack s = m.inv.getItem(i);
                if (s == null) continue;
                long worth = sellPrice(s) * s.getAmount();
                if (worth > 0) { total += worth; m.inv.setItem(i, null); }
            }
            if (total > 0) plugin.add(p.getUniqueId(), total);
            p.sendMessage("§aVerkauft für " + plugin.fmt(total));
            p.closeInventory();
        });
        // Alles nicht Verkaufte zurueckgeben
        m.onClose = pl -> {
            for (int i = 0; i < 45; i++) {
                ItemStack s = m.inv.getItem(i);
                if (s != null) { m.inv.setItem(i, null); ShopPlugin.give(pl, s, s.getAmount()); }
            }
        };
        p.openInventory(m.inv);
    }
}
