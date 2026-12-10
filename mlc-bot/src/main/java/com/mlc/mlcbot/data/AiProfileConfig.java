package com.mlc.mlcbot.data;

import java.util.Locale;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Per-character configuration overrides loaded from {@code ai-profiles/<name>.yml}.
 * Unset fields remain {@code null} and fall back to global defaults in {@code ai-player.yml}.
 */
public record AiProfileConfig(
        String name,
        String personaStyle,
        String model,
        String endpoint,
        String apiKey,
        String apiKeyEnv,
        Boolean autoEat,
        Boolean collectDrops,
        Boolean selfDefense,
        Boolean stay) {

    public static final AiProfileConfig EMPTY = new AiProfileConfig(
            "", null, null, null, null, null, null, null, null, null);

    public static AiProfileConfig fromYaml(String name, YamlConfiguration yaml) {
        if (yaml == null) return EMPTY;
        String endpoint = trimOrNull(yaml.getString("llm.endpoint"));
        if (endpoint == null) endpoint = trimOrNull(yaml.getString("llm.base-url"));
        return new AiProfileConfig(
                name == null ? "" : name.toLowerCase(Locale.ROOT),
                trimOrNull(yaml.getString("persona.style")),
                trimOrNull(yaml.getString("llm.model")),
                endpoint,
                trimOrNull(yaml.getString("llm.api-key")),
                trimOrNull(yaml.getString("llm.api-key-env")),
                optionalBool(yaml, "modes.auto-eat"),
                optionalBool(yaml, "modes.collect-drops"),
                optionalBool(yaml, "modes.self-defense"),
                optionalBool(yaml, "modes.stay"));
    }

    public String resolvePersona(String fallback) {
        return personaStyle != null ? personaStyle : fallback;
    }

    public String resolveModel(String fallback) {
        return model != null ? model : fallback;
    }

    public String resolveEndpoint(String fallback) {
        return endpoint != null ? endpoint : fallback;
    }

    public String resolveApiKey(String fallback) {
        return apiKey != null ? apiKey : fallback;
    }

    public String resolveApiKeyEnv(String fallback) {
        return apiKeyEnv != null ? apiKeyEnv : fallback;
    }

    public boolean resolveAutoEat(boolean fallback) {
        return autoEat != null ? autoEat : fallback;
    }

    public boolean resolveCollectDrops(boolean fallback) {
        return collectDrops != null ? collectDrops : fallback;
    }

    public boolean resolveSelfDefense(boolean fallback) {
        return selfDefense != null ? selfDefense : fallback;
    }

    public boolean resolveStay(boolean fallback) {
        return stay != null ? stay : fallback;
    }

    private static String trimOrNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Boolean optionalBool(YamlConfiguration yaml, String path) {
        return yaml.contains(path) ? yaml.getBoolean(path) : null;
    }
}
