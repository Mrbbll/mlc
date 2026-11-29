package com.mlc.mlc.mlcmain.mail;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.mlcmain.mail.listener.Maillistener.mailnum;

/** 按玩家 UUID 投递物品到现有邮箱文件，支持离线玩家并避免同毫秒键冲突。 */
public final class MailService {
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private MailService() {}

    /**
     * 将物品列表写入目标玩家邮箱，超出单格堆叠上限的物品会自动拆分。
     *
     * @param playerId     目标玩家 UUID
     * @param items        要发送的物品列表
     * @param onlineNotice 玩家在线时发送的提示消息，可为 null
     * @return 实际写入邮箱的物品格数
     */
    public static synchronized int sendItems(UUID playerId, List<ItemStack> items, @Nullable Component onlineNotice)
            throws IOException {
        Objects.requireNonNull(playerId, "playerId");
        if (items == null || items.isEmpty()) return 0;

        List<ItemStack> normalized = normalizeStacks(items);
        if (normalized.isEmpty()) return 0;

        File mailDir = new File(instance.getDataFolder(), "mail");
        if (!mailDir.exists() && !mailDir.mkdirs()) {
            throw new IOException("无法创建邮箱目录：" + mailDir.getAbsolutePath());
        }

        File file = new File(mailDir, playerId + ".yml");
        if (!file.exists() && !file.createNewFile()) {
            throw new IOException("无法创建玩家邮箱文件：" + file.getAbsolutePath());
        }

        FileConfiguration config = YamlConfiguration.loadConfiguration(file);
        long now = System.currentTimeMillis();
        for (ItemStack stack : normalized) {
            String key = nextKey(config, now);
            config.set("item." + key, stack.serialize());
        }
        config.save(file);

        mailnum.put(playerId, mailnum.getOrDefault(playerId, 0) + normalized.size());

        if (onlineNotice != null) {
            Player online = Bukkit.getPlayer(playerId);
            if (online != null && online.isOnline()) {
                online.sendMessage(onlineNotice);
            }
        }
        return normalized.size();
    }

    /** 将超过最大堆叠数的物品拆成多个合规堆叠。 */
    public static List<ItemStack> normalizeStacks(List<ItemStack> items) {
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack raw : items) {
            if (raw == null || raw.getType().isAir() || raw.getAmount() <= 0) continue;
            int maxStack = Math.max(1, raw.getMaxStackSize());
            int remaining = raw.getAmount();
            while (remaining > 0) {
                int take = Math.min(maxStack, remaining);
                ItemStack copy = raw.clone();
                copy.setAmount(take);
                result.add(copy);
                remaining -= take;
            }
        }
        return result;
    }

    private static String nextKey(FileConfiguration config, long timestamp) {
        while (true) {
            int seq = SEQUENCE.incrementAndGet() & 0xFFFF;
            String key = timestamp + "_" + seq;
            if (!config.contains("item." + key)) {
                return key;
            }
        }
    }
}
