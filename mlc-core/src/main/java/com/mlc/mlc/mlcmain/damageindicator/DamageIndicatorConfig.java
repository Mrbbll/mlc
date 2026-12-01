package com.mlc.mlc.mlcmain.damageindicator;

import com.mlc.mlc.combat.Effectiveness;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.EnumMap;

final class DamageIndicatorConfig {
    private static final String FILE_NAME = "damage-indicator.yml";
    private static final int DEFAULT_MAX_ACTIVE = 64;

    private final JavaPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final EnumMap<Effectiveness, DamageTextTemplate> effectivenessTemplates = new EnumMap<>(Effectiveness.class);
    private FileConfiguration configuration;
    private Component missComponent;
    private DamageTextTemplate plainTemplate;

    DamageIndicatorConfig(JavaPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    void reload() {
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            plugin.saveResource(FILE_NAME, false);
        }
        configuration = YamlConfiguration.loadConfiguration(file);
        missComponent = miniMessage.deserialize(missFormat());
        plainTemplate = DamageTextTemplate.compile(plainFormat(), miniMessage);
        for (Effectiveness effectiveness : Effectiveness.values()) {
            effectivenessTemplates.put(effectiveness, DamageTextTemplate.compile(damageFormat(effectiveness), miniMessage));
        }
    }

    public boolean enabled() {
        return configuration.getBoolean("enabled", true);
    }

    public int maxActiveHolograms() {
        return Math.max(1, configuration.getInt("max-active", DEFAULT_MAX_ACTIVE));
    }

    public double viewDistance() {
        return Math.max(1.0d, configuration.getDouble("view-distance", 32.0d));
    }

    public double heightOffset() {
        return configuration.getDouble("position.height-offset", 0.55d);
    }

    public double horizontalSpread() {
        return Math.max(0.0d, configuration.getDouble("position.horizontal-spread", 0.35d));
    }

    public String damageFormat(Effectiveness effectiveness) {
        return configuration.getString("formats." + effectiveness.name(), effectiveness.defaultFormat());
    }

    /** 非总力战普通伤害的纯数字格式（不带克制前缀）。 */
    public String plainFormat() {
        return configuration.getString("plain-format", "<white><damage></white>");
    }

    public String missFormat() {
        return configuration.getString("miss-format", "<white><bold>MISS</bold>");
    }

    Component missComponent() {
        return missComponent;
    }

    DamageTextTemplate plainTemplate() {
        return plainTemplate;
    }

    DamageTextTemplate damageTemplate(Effectiveness effectiveness) {
        return effectivenessTemplates.getOrDefault(effectiveness, plainTemplate);
    }

    public float spawnScale() {
        return (float) configuration.getDouble("animation.spawn-scale", 0.10d);
    }

    public float popScale() {
        return (float) configuration.getDouble("animation.pop-scale", 1.25d);
    }

    public float settleScale() {
        return (float) configuration.getDouble("animation.settle-scale", 1.00d);
    }

    public float criticalPopScale() {
        return (float) configuration.getDouble("animation.critical-pop-scale", 1.85d);
    }

    public float criticalSettleScale() {
        return (float) configuration.getDouble("animation.critical-settle-scale", 1.35d);
    }

    public float criticalBounceHeight() {
        return (float) Math.max(0.0d, configuration.getDouble("animation.critical-bounce-height", 0.25d));
    }

    public long popDelay() {
        return Math.max(0L, configuration.getLong("animation.pop-delay", 1L));
    }

    public long settleDelay() {
        return Math.max(0L, configuration.getLong("animation.settle-delay", 5L));
    }

    public long shrinkDelay() {
        return Math.max(0L, configuration.getLong("animation.shrink-delay", 16L));
    }

    public long removeDelay() {
        return Math.max(1L, configuration.getLong("animation.remove-delay", 19L));
    }
}
