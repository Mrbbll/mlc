package com.mlc.mlc.mlcmain.mail;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;

import static com.mlc.mlc.Mlc.instance;

public final class MailService {
    private static MailRepository db;
    private static MailRepository bulk;
    private static ExecutorService broadcasts;

    private MailService() {}

    public static void init() throws IOException {
        var dir = instance.getDataFolder().toPath();
        Files.createDirectories(dir);
        db = new MailRepository(dir.resolve("mail.db"));
        try {
            MailMigration.run(dir.resolve("mail"), db, instance.getLogger());
            int pending = db.pending();
            if (pending > 0) instance.getLogger().warning("有 " + pending + " 份附件领取中断，请核查 mail.db 中的 pending 记录");
            bulk = new MailRepository(dir.resolve("mail.db"));
            broadcasts = Executors.newSingleThreadExecutor();
        } catch (IOException | RuntimeException e) {
            shutdown();
            throw e;
        }
    }

    public static void shutdown() {
        if (broadcasts != null) broadcasts.close();
        for (MailRepository repository : new MailRepository[]{bulk, db}) {
            if (repository == null) continue;
            try {
                repository.close();
            } catch (IOException e) {
                instance.getLogger().log(Level.SEVERE, "关闭邮箱失败", e);
            }
        }
    }

    public static int sendItems(UUID playerId, List<ItemStack> items, @Nullable Component onlineNotice)
            throws IOException {
        return deliver(playerId, items, "系统", "物品邮件", "", onlineNotice);
    }

    public static int send(UUID owner, ItemStack item) throws IOException {
        return sendItems(owner, List.of(item), null);
    }

    public static int sendSystem(UUID owner, String title, String body, List<ItemStack> items) throws IOException {
        return deliver(owner, items, "系统", title, body, Component.text("收到系统邮件 · " + title));
    }

    public static int deliver(UUID owner, List<ItemStack> items, String sender, String title, String body,
                              @Nullable Component notice) throws IOException {
        List<byte[]> payload = encode(items);
        if (payload.isEmpty()) return 0;
        db.send(Set.of(owner), payload, sender, title, body);
        if (notice != null) {
            try {
                Player online = Bukkit.getPlayer(owner);
                if (online != null) {
                    online.sendMessage(notice);
                    online.playSound(online.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.3f);
                }
            } catch (RuntimeException e) {
                instance.getLogger().log(Level.WARNING, "邮件已投递，但通知失败 " + owner, e);
            }
        }
        return payload.size();
    }

    private static Set<UUID> recipients() {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("请在主线程群发");
        Set<UUID> ids = new HashSet<>();
        for (var player : Bukkit.getOfflinePlayers()) ids.add(player.getUniqueId());
        for (var player : Bukkit.getOnlinePlayers()) ids.add(player.getUniqueId());
        return ids;
    }

    private static List<byte[]> reward(ItemStack item) {
        List<byte[]> payload = encode(List.of(item));
        if (payload.isEmpty()) throw new IllegalArgumentException("群发物品为空");
        return payload;
    }

    public static int sendToAll(ItemStack item) throws IOException {
        Set<UUID> ids = recipients();
        db.send(ids, reward(item), "系统", "全服邮件", "");
        return ids.size();
    }

    public static CompletableFuture<Integer> sendToAllAsync(ItemStack item) {
        Set<UUID> ids = recipients();
        List<byte[]> payload = reward(item);
        return CompletableFuture.supplyAsync(() -> {
            try {
                bulk.send(ids, payload, "系统", "全服邮件", "");
                return ids.size();
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, broadcasts);
    }

    static List<byte[]> encode(List<ItemStack> items) {
        return normalizeStacks(items).stream().map(ItemStack::serializeAsBytes).toList();
    }

    public static List<ItemStack> normalizeStacks(List<ItemStack> items) {
        List<ItemStack> result = new ArrayList<>();
        if (items == null) return result;
        for (ItemStack raw : items) {
            if (raw == null || raw.isEmpty() || raw.getAmount() <= 0) continue;
            int max = Math.max(1, raw.getMaxStackSize());
            int remaining = raw.getAmount();
            while (remaining > 0) {
                ItemStack copy = raw.clone();
                copy.setAmount(Math.min(max, remaining));
                result.add(copy);
                remaining -= Math.min(max, remaining);
            }
        }
        return result;
    }

    public static int getUnreadCount(UUID owner) throws IOException {
        return db.unread(owner);
    }

    public record Attachment(long id, ItemStack item, String sender, String title, String body, long created) {}

    public static List<Attachment> page(UUID owner, int offset, int size) throws IOException {
        List<Attachment> result = new ArrayList<>();
        for (var row : db.page(owner, offset, size)) {
            result.add(new Attachment(row.id(), ItemStack.deserializeBytes(row.item()), row.sender(),
                    row.title(), row.body(), row.created()));
        }
        return result;
    }

    public static boolean claim(Player player, long id) throws IOException {
        return collect(player, id) == 1;
    }

    public static int claimAll(Player player) throws IOException {
        return collect(player, null);
    }

    private static int collect(Player player, Long id) throws IOException {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("请在主线程领取");
        UUID owner = player.getUniqueId();
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = Arrays.stream(inventory.getStorageContents())
                .map(stack -> stack == null ? null : stack.clone()).toArray(ItemStack[]::new);
        List<Long> selected = new ArrayList<>();
        if (id != null) {
            byte[] data = db.find(owner, id);
            if (data != null && fit(contents, ItemStack.deserializeBytes(data), inventory.getMaxStackSize()))
                selected.add(id);
        } else {
            for (int offset = 0; ; offset += 90) {
                var rows = db.page(owner, offset, 90);
                for (var row : rows) {
                    if (fit(contents, ItemStack.deserializeBytes(row.item()), inventory.getMaxStackSize()))
                        selected.add(row.id());
                }
                if (rows.size() < 90) break;
            }
        }
        if (selected.isEmpty()) return 0;
        db.transition(owner, selected, false);
        try {
            inventory.setStorageContents(contents);
            db.transition(owner, selected, true);
        } catch (RuntimeException | IOException e) {
            throw new IOException("领取中断，请核查 pending 邮件 " + owner + " " + selected, e);
        }
        return selected.size();
    }

    // 先检查完整一组能否放入，再修改背包副本，避免部分领取。
    static boolean fit(ItemStack[] contents, ItemStack item, int inventoryLimit) {
        int max = Math.min(item.getMaxStackSize(), inventoryLimit);
        int left = item.getAmount();
        int empty = -1;
        List<Integer> merges = new ArrayList<>();
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack stack = contents[i];
            if (stack == null || stack.isEmpty()) {
                if (empty < 0) empty = i;
            } else if (stack.getAmount() < max && stack.isSimilar(item)) {
                merges.add(i);
                left -= Math.min(left, max - stack.getAmount());
            }
        }
        if (left > 0 && (empty < 0 || left > max)) return false;
        int remaining = item.getAmount();
        for (int index : merges) {
            ItemStack stack = contents[index];
            int add = Math.min(remaining, max - stack.getAmount());
            stack.setAmount(stack.getAmount() + add);
            remaining -= add;
        }
        if (remaining > 0) {
            item.setAmount(remaining);
            contents[empty] = item;
        }
        return true;
    }
}
