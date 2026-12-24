package de.shop;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;
import java.util.function.*;

/** Basis fuer alle GUIs. */
class Menu implements InventoryHolder {
    final Inventory inv;
    final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();
    Consumer<ItemStack> ownClick;     // Klick ins eigene Inventar (Item auswaehlen)
    Consumer<Player> onClose;
    boolean editable;                 // true = /sell (Items reinlegen erlaubt)

    Menu(String title) { inv = Bukkit.createInventory(this, 54, title); }
    @Override public Inventory getInventory() { return inv; }

    void set(int slot, ItemStack item, Consumer<InventoryClickEvent> action) {
        inv.setItem(slot, item);
        if (action != null) actions.put(slot, action);
    }

    void bottomBar() {
        for (int i = 45; i < 54; i++) set(i, icon(Material.GRAY_STAINED_GLASS_PANE, " "), null);
    }

    static ItemStack icon(Material m, String name, String... lore) {
        return label(new ItemStack(m), name, lore);
    }

    static ItemStack label(ItemStack base, String name, String... lore) {
        ItemStack s = base.clone();
        ItemMeta meta = s.getItemMeta();
        if (name != null) meta.setDisplayName(name);
        List<String> l = new ArrayList<>(meta.hasLore() ? meta.getLore() : List.of());
        l.addAll(List.of(lore));
        meta.setLore(l);
        s.setItemMeta(meta);
        return s;
    }

    /** Mengen-/Preisauswahl mit Emerald unten in der Mitte. */
    static void amount(Player p, String title, ItemStack item, long start, long max, boolean big,
                       LongFunction<String> info, LongConsumer confirm, Runnable back) {
        amount(p, title, item, start, max, big, info, confirm, back, false);
    }

    /** stay = true: nach dem Bestaetigen offen bleiben (Shop). */
    static void amount(Player p, String title, ItemStack item, long start, long max, boolean big,
                       LongFunction<String> info, LongConsumer confirm, Runnable back, boolean stay) {
        Menu m = new Menu(title);
        long[] value = {Math.min(start, max)};
        boolean[] done = {false};
        Runnable draw = () -> {
            m.set(13, label(item, null, "§7Ausgewählt: §f" + value[0], info.apply(value[0])), null);
            m.set(49, icon(Material.EMERALD, "§a§lBestätigen", "§7Ausgewählt: §f" + value[0], info.apply(value[0])), e -> {
                if (!stay) {
                    if (done[0]) return;
                    done[0] = true;
                    p.closeInventory();
                }
                confirm.accept(value[0]);
            });
        };
        int[] slots = {21, 20, 19, 23, 24, 25, 30, 29, 32, 33};
        long[] steps = {-1, -10, -64, 1, 10, 64, -100, -1000, 100, 1000};
        for (int i = 0; i < (big ? 10 : 6); i++) {
            long step = steps[i];
            Material mat = step < 0 ? Material.RED_STAINED_GLASS_PANE : Material.LIME_STAINED_GLASS_PANE;
            m.set(slots[i], icon(mat, (step < 0 ? "§c" : "§a+") + step), e -> {
                value[0] = Math.max(1, Math.min(max, value[0] + step));
                draw.run();
            });
        }
        m.set(45, icon(Material.ARROW, "§7Zurück"), e -> back.run());
        draw.run();
        p.openInventory(m.inv);
    }

    static class Events implements Listener {
        private final ShopPlugin plugin;
        Events(ShopPlugin plugin) { this.plugin = plugin; }

        @EventHandler
        public void click(InventoryClickEvent e) {
            if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
            int slot = e.getRawSlot();
            if (m.editable && (slot < 0 || slot < 45 || slot >= 54)
                    && e.getClick() != ClickType.DOUBLE_CLICK) return;
            e.setCancelled(true);
            if (e.getClick() == ClickType.DOUBLE_CLICK) return;
            Player p = (Player) e.getWhoClicked();
            ItemStack clicked = slot >= 54 ? e.getCurrentItem() : null;
            ItemStack own = clicked == null ? null : clicked.clone();
            // Einen Tick spaeter, da Menues waehrend des Klicks gewechselt werden
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.getOpenInventory().getTopInventory().getHolder() != m) return;
                if (slot >= 0 && slot < 54) {
                    if (m.actions.containsKey(slot)) m.actions.get(slot).accept(e);
                } else if (m.ownClick != null && own != null && !own.getType().isAir()) {
                    m.ownClick.accept(own);
                }
            });
        }

        @EventHandler
        public void drag(InventoryDragEvent e) {
            if (e.getView().getTopInventory().getHolder() instanceof Menu m
                    && (!m.editable || e.getRawSlots().stream().anyMatch(s -> s >= 45 && s < 54)))
                e.setCancelled(true);
        }

        @EventHandler
        public void close(InventoryCloseEvent e) {
            if (e.getInventory().getHolder() instanceof Menu m && m.onClose != null)
                m.onClose.accept((Player) e.getPlayer());
        }
    }
}
