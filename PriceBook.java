package com.example.genreshop;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.FireworkEffect;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkEffectMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.util.*;

/**
 * 売り物の一覧。
 *  1) prices.yml の通常アイテム(サバイバルで入手可能 かつ スタック数が基準以上)
 *  2) 中身違いのアイテム(エンチャント本・ポーション・矢)を自動生成
 *  3) custom-items.yml で自分で決めたアイテム(エンチャント付きツールなど)
 */
public final class PriceBook {

    public record Entry(ItemStack item, double price, String search) {
        public Material material() { return item.getType(); }
    }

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

    /** 「中身」で別物になるので、まっさらな状態では売らないアイテム。 */
    private static final Set<String> VARIANT_ONLY = Set.of(
            "potion", "splash_potion", "lingering_potion", "tipped_arrow",
            "enchanted_book", "filled_map", "written_book"
    );

    /** config に genre-overrides が無いときの、レッドストーンジャンルの中身。*は前方/後方一致。 */
    private static final List<String> DEFAULT_REDSTONE = List.of(
            "redstone", "redstone_block", "redstone_torch", "redstone_lamp", "repeater",
            "comparator", "observer", "piston", "sticky_piston", "slime_block", "honey_block",
            "hopper", "dropper", "dispenser", "lever", "tripwire_hook", "string", "target",
            "daylight_detector", "note_block", "jukebox", "tnt", "rail", "powered_rail",
            "detector_rail", "activator_rail", "lectern", "sculk_sensor", "calibrated_sculk_sensor",
            "lightning_rod", "crafter", "trapped_chest", "iron_door", "iron_trapdoor",
            "*_button", "*_pressure_plate", "*copper_bulb"
    );

    private static final Set<String> TREASURE_ENCHANTS = Set.of(
            "mending", "frost_walker", "soul_speed", "swift_sneak", "wind_burst");
    private static final Set<String> BASIC_POTIONS = Set.of("water", "mundane", "thick", "awkward");
    private static final Set<String> UNOBTAINABLE_POTIONS = Set.of("luck");

    private final GenreShop plugin;
    private final Map<String, List<Entry>> genres = new LinkedHashMap<>();
    /** 検索用の日本語→英語キーワード(search-aliases.yml)。 */
    private final Map<String, List<String>> aliases = new LinkedHashMap<>();

    PriceBook(GenreShop plugin) {
        this.plugin = plugin;
    }

    void load() {
        genres.clear();
        Map<String, List<Entry>> work = new LinkedHashMap<>();

        loadAliases();
        loadPlainItems(work);
        addEnchantedBooks(work);
        addPotions(work);
        addFireworks(work);
        addCustomItems(work);

        int total = 0;
        for (Map.Entry<String, List<Entry>> e : work.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            genres.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
            total += e.getValue().size();
        }
        plugin.getLogger().info("販売対象: " + genres.size() + "ジャンル / " + total + "アイテム");
    }

    // ---------- 1) 通常アイテム ----------

    private void loadPlainItems(Map<String, List<Entry>> work) {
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

        List<String> always = new ArrayList<>();
        for (String s : plugin.getConfig().getStringList("always-include")) always.add(s.toLowerCase(Locale.ROOT));
        if (always.isEmpty()) always.add("*shulker_box");

        Set<String> skipPlain = section("variants.fireworks").getBoolean("enabled", true)
                ? Set.of("firework_rocket", "firework_star") : Set.of();

        Map<String, List<String>> overrides = genreOverrides();
        Map<String, List<Entry>> moved = new LinkedHashMap<>();

        Set<Material> seen = new HashSet<>();
        for (String genre : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(genre);
            if (sec == null) continue;
            for (String key : sec.getKeys(false)) {
                Material m = Material.matchMaterial(key);
                if (m == null) continue;
                // prices.yml の値は「買取価格」なので、倍率をかけて「販売価格」にする
                double price = round2(sec.getDouble(key, 0.0) * multiplier);
                if (price <= 0) continue;
                if (!isSellable(m, minStack, always) || excluded.contains(m)) continue;
                if (!seen.add(m)) continue; // 重複は最初のジャンルを優先
                String target = genre;
                String lower = m.name().toLowerCase(Locale.ROOT);
                if (skipPlain.contains(lower)) continue;
                for (Map.Entry<String, List<String>> o : overrides.entrySet()) {
                    for (String pattern : o.getValue()) {
                        if (matches(pattern, lower)) { target = o.getKey(); break; }
                    }
                    if (!target.equals(genre)) break;
                }
                // 移動先のジャンルは、元のジャンルのあとに並べる
                add(target.equals(genre) ? work : moved, target, new ItemStack(m), price, "");
            }
        }
        for (Map.Entry<String, List<Entry>> e : moved.entrySet()) {
            work.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).addAll(e.getValue());
        }
    }

    /** ジャンル名 → アイテム名パターン。configの genre-overrides、無ければ標準のレッドストーン。 */
    private Map<String, List<String>> genreOverrides() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("genre-overrides");
        if (sec != null) {
            for (String g : sec.getKeys(false)) {
                List<String> patterns = new ArrayList<>();
                for (String s : sec.getStringList(g)) patterns.add(s.toLowerCase(Locale.ROOT));
                if (!patterns.isEmpty()) map.put(g.toLowerCase(Locale.ROOT), patterns);
            }
        }
        if (map.isEmpty()) map.put("redstone", DEFAULT_REDSTONE);
        return map;
    }

    private static boolean matches(String pattern, String name) {
        if (pattern.startsWith("*")) return name.endsWith(pattern.substring(1));
        if (pattern.endsWith("*")) return name.startsWith(pattern.substring(0, pattern.length() - 1));
        return name.equals(pattern);
    }

    private static boolean isSellable(Material m, int minStack, List<String> always) {
        if (m.isLegacy() || m.isAir() || !m.isItem()) return false;
        String n = m.name().toLowerCase(Locale.ROOT);
        if (m.getMaxStackSize() < minStack) {
            boolean forced = false;
            for (String pattern : always) {
                if (matches(pattern, n)) { forced = true; break; }
            }
            if (!forced) return false;
        }
        if (UNOBTAINABLE.contains(n) || VARIANT_ONLY.contains(n)) return false;
        if (n.endsWith("_spawn_egg") || n.startsWith("infested_")) return false;
        return true;
    }

    // ---------- 2) エンチャント本 ----------

    private void addEnchantedBooks(Map<String, List<Entry>> work) {
        ConfigurationSection c = section("variants.enchanted-books");
        if (!c.getBoolean("enabled", true)) return;

        String genre = c.getString("genre", "enchanting");
        double base = c.getDouble("base-price", 300);
        double levelMult = c.getDouble("level-multiplier", 2.0);
        double treasureMult = c.getDouble("treasure-multiplier", 3.0);
        boolean curses = c.getBoolean("include-curses", false);

        Registry<Enchantment> reg = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        TreeMap<String, Enchantment> sorted = new TreeMap<>();
        for (Enchantment e : reg) {
            NamespacedKey k = reg.getKey(e);
            if (k != null) sorted.put(k.getKey(), e);
        }

        for (Map.Entry<String, Enchantment> en : sorted.entrySet()) {
            String name = en.getKey();
            Enchantment ench = en.getValue();
            boolean curse = name.endsWith("_curse");
            if (curse && !curses) continue;

            for (int lvl = 1; lvl <= ench.getMaxLevel(); lvl++) {
                ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
                if (!(book.getItemMeta() instanceof EnchantmentStorageMeta meta)) continue;
                meta.addStoredEnchant(ench, lvl, true);
                book.setItemMeta(meta);

                double price = base * Math.pow(levelMult, lvl - 1);
                if (TREASURE_ENCHANTS.contains(name)) price *= treasureMult;
                if (curse) price *= 0.5;
                add(work, genre, book, round2(price), name + " " + lvl);
            }
        }
    }

    // ---------- 2) ポーション・矢 ----------

    private void addPotions(Map<String, List<Entry>> work) {
        ConfigurationSection c = section("variants.potions");
        if (!c.getBoolean("enabled", true)) return;

        String genre = c.getString("genre", "brewing");
        double longMult = c.getDouble("long-multiplier", 1.5);
        double strongMult = c.getDouble("strong-multiplier", 2.0);
        double basicMult = c.getDouble("basic-multiplier", 0.3);

        LinkedHashMap<Material, Double> forms = new LinkedHashMap<>();
        forms.put(Material.POTION, c.getDouble("potion-price", 60));
        forms.put(Material.SPLASH_POTION, c.getDouble("splash-price", 90));
        forms.put(Material.LINGERING_POTION, c.getDouble("lingering-price", 120));
        forms.put(Material.TIPPED_ARROW, c.getDouble("arrow-price", 30));

        Registry<PotionType> reg = RegistryAccess.registryAccess().getRegistry(RegistryKey.POTION);
        TreeMap<String, PotionType> sorted = new TreeMap<>();
        for (PotionType t : reg) {
            NamespacedKey k = reg.getKey(t);
            if (k != null && !UNOBTAINABLE_POTIONS.contains(k.getKey())) sorted.put(k.getKey(), t);
        }

        for (Map.Entry<Material, Double> form : forms.entrySet()) {
            for (Map.Entry<String, PotionType> en : sorted.entrySet()) {
                String name = en.getKey();
                ItemStack item = new ItemStack(form.getKey());
                if (!(item.getItemMeta() instanceof PotionMeta meta)) continue;
                meta.setBasePotionType(en.getValue());
                item.setItemMeta(meta);

                double price = form.getValue();
                if (name.startsWith("long_")) price *= longMult;
                if (name.startsWith("strong_")) price *= strongMult;
                if (BASIC_POTIONS.contains(name)) price *= basicMult;
                add(work, genre, item, round2(price), name);
            }
        }
    }

    // ---------- 2) 花火(ロケット・星) ----------

    private void addFireworks(Map<String, List<Entry>> work) {
        ConfigurationSection c = section("variants.fireworks");
        if (!c.getBoolean("enabled", true)) return;

        String genre = c.getString("genre", "firework");
        double rocketPrice = c.getDouble("rocket-price", 15);
        double powerMult = c.getDouble("power-multiplier", 1.5);
        double starPrice = c.getDouble("star-price", 20);

        FireworkEffect.Type[] shapes = {
                FireworkEffect.Type.BALL, FireworkEffect.Type.BALL_LARGE, FireworkEffect.Type.STAR,
                FireworkEffect.Type.BURST, FireworkEffect.Type.CREEPER};
        double[] shapeMult = {1.0, 1.5, 1.5, 2.0, 3.0};

        // 1) 効果なしのロケット(飛ぶだけ)
        for (int power = 1; power <= 3; power++) {
            ItemStack rocket = new ItemStack(Material.FIREWORK_ROCKET);
            if (!(rocket.getItemMeta() instanceof FireworkMeta fm)) continue;
            fm.setPower(power);
            rocket.setItemMeta(fm);
            add(work, genre, rocket, round2(rocketPrice * Math.pow(powerMult, power - 1)), "power " + power);
        }

        // 2) 色×形の星
        for (int s = 0; s < shapes.length; s++) {
            for (DyeColor dye : DyeColor.values()) {
                FireworkEffect effect = FireworkEffect.builder()
                        .with(shapes[s]).withColor(dye.getFireworkColor()).build();
                ItemStack star = new ItemStack(Material.FIREWORK_STAR);
                if (!(star.getItemMeta() instanceof FireworkEffectMeta em)) continue;
                em.setEffect(effect);
                star.setItemMeta(em);
                add(work, genre, star, round2(starPrice * shapeMult[s]),
                        dye.name() + " " + shapes[s].name());
            }
        }

        // 3) 色つきの打ち上げ花火(大玉・飛行時間1〜3)
        for (int power = 1; power <= 3; power++) {
            for (DyeColor dye : DyeColor.values()) {
                FireworkEffect effect = FireworkEffect.builder()
                        .with(FireworkEffect.Type.BALL_LARGE).withColor(dye.getFireworkColor()).build();
                ItemStack rocket = new ItemStack(Material.FIREWORK_ROCKET);
                if (!(rocket.getItemMeta() instanceof FireworkMeta fm)) continue;
                fm.setPower(power);
                fm.addEffect(effect);
                rocket.setItemMeta(fm);
                double price = rocketPrice * Math.pow(powerMult, power - 1) + starPrice * shapeMult[1];
                add(work, genre, rocket, round2(price), dye.name() + " ball large power " + power);
            }
        }
    }

    private ConfigurationSection section(String path) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection(path);
        return s != null ? s : new YamlConfiguration();
    }

    // ---------- 3) custom-items.yml ----------

    private void addCustomItems(Map<String, List<Entry>> work) {
        File f = new File(plugin.getDataFolder(), "custom-items.yml");
        if (!f.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
        Registry<Enchantment> reg = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);

        for (Map<?, ?> m : yml.getMapList("items")) {
            Object matObj = m.get("material");
            if (matObj == null || !(m.get("price") instanceof Number num)) continue;
            Material mat = Material.matchMaterial(String.valueOf(matObj));
            if (mat == null || mat.isAir() || !mat.isItem()) {
                plugin.getLogger().warning("custom-items.yml: 不明なアイテム " + matObj);
                continue;
            }
            double price = num.doubleValue();
            if (price <= 0) continue;
            String genre = m.get("genre") == null ? "tools_armor" : String.valueOf(m.get("genre"));

            ItemStack item = new ItemStack(mat);
            ItemMeta meta = item.getItemMeta();
            StringBuilder extra = new StringBuilder();
            if (m.get("name") != null) extra.append(m.get("name")).append(' ');
            if (meta != null) {
                if (m.get("name") != null) {
                    meta.displayName(Component.text(String.valueOf(m.get("name")))
                            .decoration(TextDecoration.ITALIC, false));
                }
                if (m.get("enchantments") instanceof Map<?, ?> enchants) {
                    for (Map.Entry<?, ?> en : enchants.entrySet()) {
                        String id = String.valueOf(en.getKey()).toLowerCase(Locale.ROOT);
                        Enchantment ench = reg.get(NamespacedKey.minecraft(id));
                        if (ench == null || !(en.getValue() instanceof Number lvl)) {
                            plugin.getLogger().warning("custom-items.yml: 不明なエンチャント " + id);
                            continue;
                        }
                        extra.append(id).append(' ').append(lvl.intValue()).append(' ');
                        if (meta instanceof EnchantmentStorageMeta esm) {
                            esm.addStoredEnchant(ench, lvl.intValue(), true);
                        } else {
                            meta.addEnchant(ench, lvl.intValue(), true);
                        }
                    }
                }
                item.setItemMeta(meta);
            }
            add(work, genre, item, round2(price), extra.toString());
        }
    }

    // ---------- 共通 ----------

    private static void add(Map<String, List<Entry>> work, String genre, ItemStack item, double price, String extra) {
        String search = normalize(item.getType().name() + " " + extra);
        work.computeIfAbsent(genre.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                .add(new Entry(item, price, search));
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('_', ' ').replace('\u3000', ' ').trim();
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private void loadAliases() {
        aliases.clear();
        File f = new File(plugin.getDataFolder(), "search-aliases.yml");
        if (!f.exists()) return;
        ConfigurationSection sec = YamlConfiguration.loadConfiguration(f).getConfigurationSection("aliases");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            List<String> values = new ArrayList<>();
            for (String v : sec.getStringList(key)) values.add(normalize(v));
            if (!values.isEmpty()) aliases.put(normalize(key), values);
        }
    }

    /**
     * 検索。英語名(diamond など)と、search-aliases.yml にある日本語に対応。
     * 複数の言葉はすべてに合うものだけ(AND)。
     */
    public List<Entry> search(String query) {
        String q = normalize(query);
        List<List<String>> groups = new ArrayList<>();

        List<Map.Entry<String, List<String>>> al = new ArrayList<>(aliases.entrySet());
        al.sort((a, b) -> Integer.compare(b.getKey().length(), a.getKey().length()));
        for (Map.Entry<String, List<String>> a : al) {
            if (q.contains(a.getKey())) {
                groups.add(a.getValue());
                q = q.replace(a.getKey(), " ");
            }
        }
        q = q.replace("の", " ");
        for (String t : q.split("\\s+")) {
            if (!t.isBlank()) groups.add(List.of(t));
        }
        if (groups.isEmpty()) return List.of();

        List<Entry> out = new ArrayList<>();
        for (List<Entry> list : genres.values()) {
            for (Entry e : list) {
                boolean all = true;
                for (List<String> g : groups) {
                    boolean any = false;
                    for (String t : g) {
                        if (e.search().contains(t)) { any = true; break; }
                    }
                    if (!any) { all = false; break; }
                }
                if (all) out.add(e);
            }
        }
        return out;
    }

    public Set<String> genreKeys() { return genres.keySet(); }

    public List<Entry> entries(String genre) { return genres.get(genre); }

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
