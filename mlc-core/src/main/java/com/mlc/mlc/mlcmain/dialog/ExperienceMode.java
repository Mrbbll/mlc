package com.mlc.mlc.mlcmain.dialog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public enum ExperienceMode {
    TECHNICAL, PLUGIN;

    private static final Set<UUID> technical = ConcurrentHashMap.newKeySet();

    public static ExperienceMode get(UUID player) {
        return technical.contains(player) ? TECHNICAL : PLUGIN;
    }

    public static boolean allowsPersonalEffects(UUID player) {
        return get(player) == PLUGIN;
    }

    // 仅为非默认选项保存 UUID 标记，配置阶段即可读取，无需 Player 实例。
    public static void load(Path directory) throws IOException {
        Files.createDirectories(directory);
        try (var files = Files.newDirectoryStream(directory, "*.technical")) {
            technical.clear();
            for (Path path : files) {
                String name = path.getFileName().toString();
                if (Files.isRegularFile(path) && name.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.technical")) {
                    technical.add(UUID.fromString(name.substring(0, 36)));
                }
            }
        }
    }

    public void save(Path directory, UUID player) throws IOException {
        if (get(player) == this) return;
        Path marker = directory.resolve(player + ".technical");
        if (this == TECHNICAL) {
            Files.createFile(marker);
            technical.add(player);
        } else {
            Files.deleteIfExists(marker);
            technical.remove(player);
        }
    }
}
