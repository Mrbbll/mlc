package com.mlc.mlc.mlcmain.mail;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.logging.*;

final class MailMigration {
    static void run(Path dir, MailRepository db, Logger logger) throws IOException {
        if (!Files.exists(dir)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.yml")) {
            for (Path file : files) {
                try {
                    String name = file.getFileName().toString();
                    UUID owner = UUID.fromString(name.substring(0, name.length() - 4));
                    if (db.imported(owner)) continue;
                    YamlConfiguration yaml = new YamlConfiguration();
                    yaml.load(file.toFile());
                    ConfigurationSection section = yaml.getConfigurationSection("item");
                    if (section == null && yaml.contains("item")) throw new IOException("item 格式错误");
                    List<ItemStack> items = new ArrayList<>();
                    if (section != null) {
                        for (String key : section.getKeys(false)) {
                            Object raw = section.get(key);
                            ItemStack stack = switch (raw) {
                                case ItemStack item -> item;
                                case ConfigurationSection data -> ItemStack.deserialize(data.getValues(false));
                                default -> throw new IOException("无法读取附件 " + key);
                            };
                            if (stack.isEmpty() || stack.getAmount() <= 0)
                                throw new IOException("无效附件 " + key);
                            items.add(stack);
                        }
                    }
                    db.migrate(owner, MailService.encode(items));
                } catch (Exception e) {
                    logger.log(Level.SEVERE, "旧邮箱迁移失败，保留原文件，下次启动重试 " + file, e);
                }
            }
        }
    }
}
