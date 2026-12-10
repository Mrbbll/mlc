package com.mlc.mlcbot.data;

import org.bukkit.generator.structure.GeneratedStructure;

/** Persistence of the one-spawn-per-camp marker. */
public interface CampSpawnRepository {
    boolean hasSpawned(GeneratedStructure structure);
    void markSpawned(GeneratedStructure structure);
}
