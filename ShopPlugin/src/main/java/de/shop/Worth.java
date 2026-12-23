package de.shop;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.*;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Verkaufspreis fuer jedes Item. Fehlende Preise werden berechnet und in worth.yml gespeichert. */
class Worth {
    private final ShopPlugin plugin;
    private YamlConfiguration yml;

    Worth(ShopPlugin plugin) { this.plugin = plugin; load(); }

    long get(Material m) { return yml.getLong(m.name(), 1); }

    void load() {
        File file = new File(plugin.getDataFolder(), "worth.yml");
        yml = YamlConfiguration.loadConfiguration(file);

        Map<Material, List<Recipe>> recipes = new HashMap<>();
        Bukkit.recipeIterator().forEachRemaining(r ->
                recipes.computeIfAbsent(r.getResult().getType(), k -> new ArrayList<>()).add(r));

        // feste Werte: worth.yml, Shop, seltene Items
        Map<Material, Double> value = new HashMap<>();
        Set<Material> fixed = new HashSet<>();
        for (Material m : Material.values()) {
            if (m.name().startsWith("LEGACY_") || !m.isItem() || m.isAir()) continue;
            long v = plugin.shop != null ? plugin.shop.shopSell(m) : 0;
            if (yml.contains(m.name())) v = yml.getLong(m.name());
            if (v <= 0) v = rare(m.name());
            if (v > 0) { value.put(m, (double) v); fixed.add(m); }
            else if (!recipes.containsKey(m)) value.put(m, 2.0);
        }

        // hergestellte Items = Wert der Zutaten (guenstigstes Rezept)
        for (int pass = 0; pass < 10; pass++) {
            for (var entry : recipes.entrySet()) {
                Material result = entry.getKey();
                if (fixed.contains(result)) continue;
                for (Recipe r : entry.getValue()) {
                    double cost = cost(r, value);
                    if (cost > 0) value.merge(result, cost / r.getResult().getAmount(), Math::min);
                }
            }
        }

        for (Material m : Material.values()) {
            if (m.name().startsWith("LEGACY_") || !m.isItem() || m.isAir() || yml.contains(m.name())) continue;
            yml.set(m.name(), Math.max(1L, (long) Math.floor(value.getOrDefault(m, 2.0))));
        }
        try { yml.save(file); } catch (IOException e) { plugin.getLogger().severe(e.toString()); }
    }

    private static long rare(String n) {
        if (n.endsWith("_SMITHING_TEMPLATE")) return 1500;
        if (n.startsWith("MUSIC_DISC")) return 500;
        if (n.endsWith("_HEAD") || n.endsWith("_SKULL")) return 400;
        if (n.endsWith("_BANNER_PATTERN")) return 200;
        if (n.endsWith("_POTTERY_SHERD")) return 150;
        if (n.equals("ENCHANTED_BOOK")) return 100;
        if (n.endsWith("_ORE")) return n.contains("DIAMOND") ? 260 : n.contains("EMERALD") ? 100 : 12;
        if (n.startsWith("RAW_") && !n.endsWith("_BLOCK")) return 10;
        if (n.endsWith("_SAPLING")) return 4;
        if (n.endsWith("_LOG") || n.endsWith("_STEM")) return 3;
        if (n.contains("CORAL")) return 8;
        return 0;
    }

    /** Summe der Zutaten, 0 = unbekannt. */
    private static double cost(Recipe r, Map<Material, Double> value) {
        List<RecipeChoice> in = new ArrayList<>();
        if (r instanceof ShapedRecipe s) {
            for (String row : s.getShape())
                for (char c : row.toCharArray()) in.add(s.getChoiceMap().get(c));
        } else if (r instanceof ShapelessRecipe s) in.addAll(s.getChoiceList());
        else if (r instanceof CookingRecipe<?> s) in.add(s.getInputChoice());
        else if (r instanceof StonecuttingRecipe s) in.add(s.getInputChoice());
        else if (r instanceof SmithingTransformRecipe s) {
            in.add(s.getTemplate());
            in.add(s.getBase());
            in.add(s.getAddition());
        }
        double sum = 0;
        for (RecipeChoice choice : in) {
            if (choice == null) continue;
            List<Material> options = new ArrayList<>();
            if (choice instanceof RecipeChoice.MaterialChoice mc) options = mc.getChoices();
            else if (choice instanceof RecipeChoice.ExactChoice ec)
                options = ec.getChoices().stream().map(ItemStack::getType).toList();
            double best = options.stream().filter(value::containsKey).mapToDouble(value::get).min().orElse(0);
            if (best == 0) return 0;
            sum += best;
        }
        return sum;
    }
}
