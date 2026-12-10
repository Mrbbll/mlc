package com.mlc.mlcbot.data;

import org.bukkit.NamespacedKey;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Keeps the original structure PDC key, including across server restarts. */
public final class PdcCampSpawnRepository implements CampSpawnRepository {
    private final NamespacedKey key;

    public PdcCampSpawnRepository(JavaPlugin plugin) {
        key = new NamespacedKey(plugin, "wild_camp_bot_spawned");
    }

    @Override public boolean hasSpawned(GeneratedStructure structure) {
        return structure.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @Override public void markSpawned(GeneratedStructure structure) {
        structure.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
    }
}
