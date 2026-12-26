package com.mlc.mlc.mlcmain.mlcworld.fishing;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * {@code seasonal_fishing_gear.yml} 钓具配置注册表（鱼竿 / 鱼漂 / 鱼钩 / 鱼饵）。
 */
public final class FishingGearConfig {
    public static final String FILE_NAME = "seasonal_fishing_gear.yml";

    public enum GearType {
        ROD("鱼竿"),
        BOBBER("鱼漂"),
        HOOK("鱼钩"),
        BAIT("鱼饵");

        private final String label;

        GearType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record RodDef(
            String id,
            String displayName,
            String description,
            double price,
            Material material,
            String itemModel,
            String colorHex,
            boolean glint,
            boolean allowBobber,
            boolean allowHook,
            boolean allowBait,
            double waitReduction,
            double rareBonus,
            double legendaryBonus,
            double qualityBonus,
            double sizeBonus
    ) {
    }

    public record BobberDef(
            String id,
            String displayName,
            String description,
            double price,
            Material material,
            String itemModel,
            String colorHex,
            boolean glint,
            double waitReduction,
            double rareBonus,
            double legendaryBonus,
            double qualityBonus,
            double sizeBonus,
            Particle particle
    ) {
    }

    public record HookDef(
            String id,
            String displayName,
            String description,
            double price,
            Material material,
            String itemModel,
            String colorHex,
            boolean glint,
            double waitReduction,
            double rareBonus,
            double legendaryBonus,
            double qualityBonus,
            double sizeBonus
    ) {
    }

    public record BaitDef(
            String id,
            String displayName,
            String description,
            double price,
            Material material,
            String itemModel,
            String colorHex,
            boolean glint,
            double waitReduction,
            double rareBonus,
            double legendaryBonus,
            double qualityBonus,
            double sizeBonus,
            boolean ignoreWeather
    ) {
    }

    /** 汇总后的单次垂钓有效属性。 */
    public record TackleStats(
            double waitReduction,
            double rareBonus,
            double legendaryBonus,
            double qualityBonus,
            double sizeBonus,
            boolean ignoreWeather,
            Particle bobberParticle
    ) {
        public static final TackleStats EMPTY = new TackleStats(0, 0, 0, 0, 0, false, Particle.SPLASH);

        public double clampedWaitReduction() {
            return Math.max(0.0, Math.min(0.70, waitReduction));
        }
    }

    private final Map<String, RodDef> rods;
    private final Map<String, BobberDef> bobbers;
    private final Map<String, HookDef> hooks;
    private final Map<String, BaitDef> baits;

    private FishingGearConfig(Map<String, RodDef> rods, Map<String, BobberDef> bobbers,
                              Map<String, HookDef> hooks, Map<String, BaitDef> baits) {
        this.rods = Collections.unmodifiableMap(rods);
        this.bobbers = Collections.unmodifiableMap(bobbers);
        this.hooks = Collections.unmodifiableMap(hooks);
        this.baits = Collections.unmodifiableMap(baits);
    }

    public static FishingGearConfig load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            plugin.saveResource(FILE_NAME, false);
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource(FILE_NAME)) {
            if (in != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(in, StandardCharsets.UTF_8));
                cfg.setDefaults(defaults);
            }
        } catch (Exception ignored) {
        }
        return fromYaml(cfg);
    }

    public static FishingGearConfig fromYaml(YamlConfiguration cfg) {
        Map<String, RodDef> rods = new LinkedHashMap<>();
        ConfigurationSection rodSec = cfg.getConfigurationSection("rods");
        if (rodSec != null) {
            for (String key : rodSec.getKeys(false)) {
                ConfigurationSection e = rodSec.getConfigurationSection(key);
                if (e == null) continue;
                String id = norm(key);
                rods.put(id, new RodDef(
                        id,
                        e.getString("name", id),
                        e.getString("description", ""),
                        Math.max(0.0, e.getDouble("price", 60.0)),
                        parseMaterial(e.getString("material"), Material.FISHING_ROD),
                        e.getString("item-model", ""),
                        e.getString("color", "#b8ffde"),
                        e.getBoolean("glint", false),
                        e.getBoolean("allow-bobber", false),
                        e.getBoolean("allow-hook", false),
                        e.getBoolean("allow-bait", true),
                        e.getDouble("wait-reduction", 0.0),
                        e.getDouble("rare-bonus", 0.0),
                        e.getDouble("legendary-bonus", 0.0),
                        e.getDouble("quality-bonus", 0.0),
                        e.getDouble("size-bonus", 0.0)
                ));
            }
        }

        Map<String, BobberDef> bobbers = new LinkedHashMap<>();
        ConfigurationSection bobSec = cfg.getConfigurationSection("bobbers");
        if (bobSec != null) {
            for (String key : bobSec.getKeys(false)) {
                ConfigurationSection e = bobSec.getConfigurationSection(key);
                if (e == null) continue;
                String id = norm(key);
                bobbers.put(id, new BobberDef(
                        id,
                        e.getString("name", id),
                        e.getString("description", ""),
                        Math.max(0.0, e.getDouble("price", 80.0)),
                        parseMaterial(e.getString("material"), Material.OAK_BUTTON),
                        e.getString("item-model", ""),
                        e.getString("color", "#ffd166"),
                        e.getBoolean("glint", false),
                        e.getDouble("wait-reduction", 0.0),
                        e.getDouble("rare-bonus", 0.0),
                        e.getDouble("legendary-bonus", 0.0),
                        e.getDouble("quality-bonus", 0.0),
                        e.getDouble("size-bonus", 0.0),
                        parseParticle(e.getString("particle"), Particle.SPLASH)
                ));
            }
        }

        Map<String, HookDef> hooks = new LinkedHashMap<>();
        ConfigurationSection hookSec = cfg.getConfigurationSection("hooks");
        if (hookSec != null) {
            for (String key : hookSec.getKeys(false)) {
                ConfigurationSection e = hookSec.getConfigurationSection(key);
                if (e == null) continue;
                String id = norm(key);
                hooks.put(id, new HookDef(
                        id,
                        e.getString("name", id),
                        e.getString("description", ""),
                        Math.max(0.0, e.getDouble("price", 120.0)),
                        parseMaterial(e.getString("material"), Material.TRIPWIRE_HOOK),
                        e.getString("item-model", ""),
                        e.getString("color", "#d8e3dc"),
                        e.getBoolean("glint", false),
                        e.getDouble("wait-reduction", 0.0),
                        e.getDouble("rare-bonus", 0.0),
                        e.getDouble("legendary-bonus", 0.0),
                        e.getDouble("quality-bonus", 0.0),
                        e.getDouble("size-bonus", 0.0)
                ));
            }
        }

        Map<String, BaitDef> baits = new LinkedHashMap<>();
        ConfigurationSection baitSec = cfg.getConfigurationSection("baits");
        if (baitSec != null) {
            for (String key : baitSec.getKeys(false)) {
                ConfigurationSection e = baitSec.getConfigurationSection(key);
                if (e == null) continue;
                String id = norm(key);
                baits.put(id, new BaitDef(
                        id,
                        e.getString("name", id),
                        e.getString("description", ""),
                        Math.max(0.0, e.getDouble("price", 10.0)),
                        parseMaterial(e.getString("material"), Material.SLIME_BALL),
                        e.getString("item-model", ""),
                        e.getString("color", "#b8ffde"),
                        e.getBoolean("glint", false),
                        e.getDouble("wait-reduction", 0.0),
                        e.getDouble("rare-bonus", 0.0),
                        e.getDouble("legendary-bonus", 0.0),
                        e.getDouble("quality-bonus", 0.0),
                        e.getDouble("size-bonus", 0.0),
                        e.getBoolean("ignore-weather", false)
                ));
            }
        }

        return new FishingGearConfig(rods, bobbers, hooks, baits);
    }

    public TackleStats computeStats(RodDef rod, BobberDef bobber, HookDef hook, BaitDef bait) {
        if (rod == null) {
            return TackleStats.EMPTY;
        }
        double wait = rod.waitReduction();
        double rare = rod.rareBonus();
        double leg = rod.legendaryBonus();
        double qual = rod.qualityBonus();
        double size = rod.sizeBonus();
        boolean ignoreWeather = false;
        Particle particle = Particle.SPLASH;

        if (bobber != null && rod.allowBobber()) {
            wait += bobber.waitReduction();
            rare += bobber.rareBonus();
            leg += bobber.legendaryBonus();
            qual += bobber.qualityBonus();
            size += bobber.sizeBonus();
            if (bobber.particle() != null) {
                particle = bobber.particle();
            }
        }
        if (hook != null && rod.allowHook()) {
            wait += hook.waitReduction();
            rare += hook.rareBonus();
            leg += hook.legendaryBonus();
            qual += hook.qualityBonus();
            size += hook.sizeBonus();
        }
        if (bait != null && rod.allowBait()) {
            wait += bait.waitReduction();
            rare += bait.rareBonus();
            leg += bait.legendaryBonus();
            qual += bait.qualityBonus();
            size += bait.sizeBonus();
            ignoreWeather = bait.ignoreWeather();
        }
        return new TackleStats(wait, rare, leg, qual, size, ignoreWeather, particle);
    }

    public RodDef rod(String id) {
        return id == null ? null : rods.get(norm(id));
    }

    public BobberDef bobber(String id) {
        return id == null ? null : bobbers.get(norm(id));
    }

    public HookDef hook(String id) {
        return id == null ? null : hooks.get(norm(id));
    }

    public BaitDef bait(String id) {
        return id == null ? null : baits.get(norm(id));
    }

    public Collection<RodDef> allRods() {
        return rods.values();
    }

    public Collection<BobberDef> allBobbers() {
        return bobbers.values();
    }

    public Collection<HookDef> allHooks() {
        return hooks.values();
    }

    public Collection<BaitDef> allBaits() {
        return baits.values();
    }

    private static String norm(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static Material parseMaterial(String raw, Material fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        Material m = Material.matchMaterial(raw.trim());
        return m != null ? m : fallback;
    }

    private static Particle parseParticle(String raw, Particle fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Particle.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
