package com.example.genreshop;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;

/** prices.yml(基準価格)を読み込み、「サバイバルで入手可能 かつ スタック数が基準以上」のものだけを保持する。 */
public final class PriceBook {

    public record Entry(Material material, double price) {}

    /** サバイバルでは(通常)入手できないアイテム。名前で判定するので、バージョン差でも壊れない。 */
    private static final Set<String> UNOBTAINABLE = Set.of(
            "bedrock", "barrier", "light", "command_block", "chain_command_block",
            "repeating_command_block", "command_block_minecart", "structure_block",
            "structure_void", "jigsaw", "debug_stick", "knowledge_book", "spawner",
            "trial_spawner", "vault", "end_portal_frame", "end_portal", "end_gateway",
            "nether_portal", "reinforced_deepslate", "petrified_oak_slab", "farmland",
            "dirt_path", "budding_amethyst", "suspicious_sand", "suspicious_gravel",
            "test_block", "test_instance_block", "frogspawn"
    );

    private final GenreShop plugin;
    private final Map<String, List<Entry>> genres = new LinkedHashMap<>();
    private final Map<String, Map<Material, Double>> priceMaps = new HashMap<>();

    PriceBook(GenreShop plugin) {
        this.plugin = plugin;
    }

    void load() {
        genres.clear();
        priceMaps.clear();

        File file = new File(plugin.getDataFolder(), "prices.yml");
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("prices");
        if (root == null) {
            plugin.getLogger().warning("prices.yml に prices: セクションがありません。");
            return;
        }

        int minStack = Math.max(1, plugin.getConfig().getInt("min-stack-size", 2));
        double multiplier = Math.max(0.01, plugin.getConfig().getDouble("buy-multiplier", 3.0));
        Set<Material> excluded = new HashSet<>();
        for (String s : plugin.getConfig().getStringList("excluded-materials")) {
            Material m = Material.matchMaterial(s);
            if (m != null) excluded.add(m);
        }

        Set<Material> seen = new HashSet<>();
        int total = 0;
        for (String genre : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(genre);
            if (sec == null) continue;

            List<Entry> list = new ArrayList<>();
            Map<Material, Double> map = new HashMap<>();
            for (String key : sec.getKeys(false)) {
                Material m = Material.matchMaterial(key);
                if (m == null) continue;
                // prices.yml の値は「買取価格」なので、倍率をかけて「販売価格」にする
                double price = Math.round(sec.getDouble(key, 0.0) * multiplier * 100.0) / 100.0;
                if (price <= 0) continue;
                if (!isSellable(m, minStack) || excluded.contains(m)) continue;
                if (!seen.add(m)) continue; // 重複は最初のジャンルを優先
                list.add(new Entry(m, price));
                map.put(m, price);
            }
            if (!list.isEmpty()) {
                String id = genre.toLowerCase(Locale.ROOT);
                genres.put(id, Collections.unmodifiableList(list));
                priceMaps.put(id, Collections.unmodifiableMap(map));
                total += list.size();
            }
        }
        plugin.getLogger().info("販売対象: " + genres.size() + "ジャンル / " + total + "アイテム (最小スタック数 " + minStack + ")");
    }

    private static boolean isSellable(Material m, int minStack) {
        if (m.isLegacy() || m.isAir() || !m.isItem()) return false;
        if (m.getMaxStackSize() < minStack) return false;
        String n = m.name().toLowerCase(Locale.ROOT);
        if (UNOBTAINABLE.contains(n)) return false;
        if (n.endsWith("_spawn_egg") || n.startsWith("infested_")) return false;
        return true;
    }

    public Set<String> genreKeys() { return genres.keySet(); }

    public List<Entry> entries(String genre) { return genres.get(genre); }

    public Map<Material, Double> priceMap(String genre) {
        return priceMaps.getOrDefault(genre, Map.of());
    }

    /** キー名または表示名からジャンルIDを探す。 */
    public String resolveGenre(String input) {
        String s = input.toLowerCase(Locale.ROOT);
        if (genres.containsKey(s)) return s;
        for (String key : genres.keySet()) {
            if (plugin.genreName(key).equalsIgnoreCase(input)) return key;
        }
        return null;
    }
}
