package com.mlc.mlc.mlcmain.items.itemfunc.superhopper;

import com.mlc.mlc.mlcmain.items.itemfunc.superhopper.SuperHopperData.BlockPos;
import com.mlc.mlc.mlcmain.items.itemfunc.superhopper.SuperHopperData.Entry;
import com.mlc.mlc.mlcmain.items.itemfunc.superhopper.SuperHopperData.FilterMode;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 超级漏斗配置界面（潜行 + 右键打开）。
 */
public final class SuperHopperMenu implements Listener {

    private static final int SIZE = 54;
    private static final int SLOT_ENABLED = 10;
    private static final int SLOT_FILTER_MODE = 11;
    private static final int SLOT_VOID_OVERFLOW = 12;
    private static final int SLOT_IGNORE_DROP = 13;
    private static final int SLOT_OFFSET_X = 14;
    private static final int SLOT_OFFSET_Y = 15;
    private static final int SLOT_OFFSET_Z = 16;
    private static final int SLOT_SHULKER_PACK = 20;
    private static final int SLOT_FILTER_INFO = 22;
    private static final int SLOT_EXTRACT_BUFFER = 24;
    private static final int SLOT_SWEEP = 45;
    private static final int SLOT_SUMMARY = 49;
    private static final int SLOT_CLEAR_FILTER = 53;

    private static final int[] FILTER_SLOTS = {
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private final SuperHopperManager manager;

    public SuperHopperMenu(SuperHopperManager manager) {
        this.manager = manager;
    }

    private static final class SuperHopperHolder implements InventoryHolder {
        private final BlockPos pos;
        private Inventory inventory;

        private SuperHopperHolder(BlockPos pos) {
            this.pos = pos;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public void open(Player player, Entry entry) {
        SuperHopperHolder holder = new SuperHopperHolder(entry.pos);
        Inventory inv = Bukkit.createInventory(holder, SIZE,
                miniMessage.deserialize("<#b8ffde>超级漏斗 <#71877a>· 设置"));
        holder.inventory = inv;
        render(inv, entry);
        player.openInventory(inv);
    }

    public void refreshViewers(BlockPos pos) {
        Entry entry = manager.getEntry(pos);
        if (entry == null) {
            closeViewers(pos);
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top.getHolder() instanceof SuperHopperHolder holder && holder.pos.equals(pos)) {
                render(top, entry);
            }
        }
    }

    public void closeViewers(BlockPos pos) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top.getHolder() instanceof SuperHopperHolder holder && holder.pos.equals(pos)) {
                player.closeInventory();
            }
        }
    }

    public void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof SuperHopperHolder) {
                player.closeInventory();
            }
        }
    }

    private void render(Inventory inv, Entry entry) {
        ItemStack frame = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < SIZE; slot++) {
            inv.setItem(slot, frame);
        }

        inv.setItem(SLOT_ENABLED, icon(
                entry.enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                entry.enabled ? "<#7CFF4D>吸收状态：已开启" : "<#aab8b0>吸收状态：已暂停",
                "<#aab8b0>仅控制是否自动吸收范围内的掉落物",
                "<#aab8b0>顶部吸物（同样遵循过滤与溢出销毁）与快速传递仅受红石锁影响",
                entry.enabled ? "<#ffd166>» 点击暂停范围吸收" : "<#b8ffde>» 点击开启范围吸收"
        ));

        Material modeIcon = switch (entry.filterMode) {
            case OFF -> Material.HOPPER;
            case WHITELIST -> Material.COMPARATOR;
            case BLACKLIST_IGNORE -> Material.BARRIER;
            case BLACKLIST_VOID -> Material.LAVA_BUCKET;
        };
        inv.setItem(SLOT_FILTER_MODE, icon(
                modeIcon,
                "<#ffd166>过滤模式：" + entry.filterMode.displayName(),
                "<#d8e3dc>" + entry.filterMode.description(),
                "<#aab8b0>重叠优先级：白名单 > 普通收取 > 粉碎",
                "<#b8ffde>» 点击切换模式"
        ));

        inv.setItem(SLOT_VOID_OVERFLOW, icon(
                entry.voidOverflow ? Material.LAVA_BUCKET : Material.CHEST,
                entry.voidOverflow ? "<#ff8a80>满箱溢出：自动销毁" : "<#b8ffde>满箱溢出：保留在地面",
                "<#aab8b0>当目标容器与漏斗自身均已装满时：",
                entry.voidOverflow
                        ? "<#ffb4a8>· 多余掉落物将被直接粉碎销毁"
                        : "<#d8e3dc>· 停止吸入，等待腾出空位或顺延给其他漏斗",
                entry.voidOverflow
                        ? "<#ffb4a8>· 打包模式下无空盒/无输出/满箱时，输入物品（除潜影盒）也会销毁"
                        : "<#d8e3dc>· 打包模式下无空盒或目标容器已满时保留物品不销毁",
                "<#ffd166>» 点击切换"
        ));

        inv.setItem(SLOT_IGNORE_DROP, icon(
                entry.ignorePlayerDrop ? Material.FEATHER : Material.PLAYER_HEAD,
                entry.ignorePlayerDrop ? "<#b8ffde>玩家手动丢弃：忽略" : "<#ffd166>玩家手动丢弃：照常吸收",
                "<#aab8b0>防止按 Q 丢出的随身装备被范围吸收瞬间吸走（直接丢在漏斗顶部不受影响）",
                "<#ffd166>» 点击切换"
        ));

        int boxSide = entry.radius * 2 + 1;
        inv.setItem(SLOT_OFFSET_X, offsetIcon(Material.COMPASS, "X 轴相对偏移（东西）", entry.offsetX,
                entry.centerX() - entry.radius, entry.centerX() + entry.radius, boxSide));
        inv.setItem(SLOT_OFFSET_Y, offsetIcon(Material.LADDER, "Y 轴相对偏移（上下）", entry.offsetY,
                entry.centerY() - entry.radius, entry.centerY() + entry.radius, boxSide));
        inv.setItem(SLOT_OFFSET_Z, offsetIcon(Material.RECOVERY_COMPASS, "Z 轴相对偏移（南北）", entry.offsetZ,
                entry.centerZ() - entry.radius, entry.centerZ() + entry.radius, boxSide));

        inv.setItem(SLOT_SWEEP, icon(
                Material.BRUSH,
                "<#6ee7ff>立即清扫范围内掉落物",
                "<#aab8b0>手动清理当前收集区内的掉落物（冷却 3 秒）",
                "<#ffd166>» 点击执行"
        ));

        int emptyBoxes = manager.countEmptyShulkerBoxes(entry);
        int bufferedTypes = entry.packBuffer.size();
        int bufferedItems = 0;
        for (int count : entry.packBuffer.values()) {
            bufferedItems += count;
        }
        inv.setItem(SLOT_SHULKER_PACK, icon(
                entry.shulkerPackMode ? Material.PURPLE_SHULKER_BOX : Material.SHULKER_BOX,
                entry.shulkerPackMode ? "<#c77dff>潜影盒打包模式：已开启" : "<#b8ffde>潜影盒打包模式：未开启",
                "<#aab8b0>可随时开启；放入或通过漏斗输送原版空潜影盒即可打包",
                "<#aab8b0>自身 5 格仅保留空潜影盒，可直接接收联动漏斗与上方容器物品",
                "<#aab8b0>标准物品攒满整盒（27 组）瞬时打包并沿漏斗链输出",
                "<#aab8b0>当前空盒余量：" + (emptyBoxes > 0 ? "<#7CFF4D>" + emptyBoxes : "<#ff8a80>0")
                        + " <#aab8b0>· 待打包：<#ffd166>" + bufferedTypes + " <#aab8b0>种 / <#ffd166>" + bufferedItems + " <#aab8b0>个",
                entry.shulkerPackMode ? "<#ffd166>» 点击关闭打包模式" : "<#b8ffde>» 点击开启打包模式"
        ));

        List<String> bufferLore = new ArrayList<>();
        bufferLore.add("<#aab8b0>优先存入指向容器，装不下则放入你的背包");
        if (entry.packBuffer.isEmpty()) {
            bufferLore.add("<#71877a>当前没有待打包余数");
        } else {
            int shown = 0;
            for (var bufEntry : entry.packBuffer.entrySet()) {
                if (shown >= 6) {
                    bufferLore.add("<#71877a>… 以及其余 " + (entry.packBuffer.size() - 6) + " 种物品");
                    break;
                }
                int cap = bufEntry.getKey().getMaxStackSize() * 27;
                bufferLore.add("<#d8e3dc>· " + bufEntry.getKey().name() + ": <#ffd166>" + bufEntry.getValue() + " <#71877a>/ " + cap);
                shown++;
            }
            bufferLore.add("<#ffd166>» 点击提取全部未满盒缓存");
        }
        inv.setItem(SLOT_EXTRACT_BUFFER, icon(
                Material.CHEST_MINECART,
                "<#ffd166>提取未满盒缓存",
                bufferLore.toArray(String[]::new)
        ));

        inv.setItem(SLOT_FILTER_INFO, icon(
                Material.KNOWLEDGE_BOOK,
                "<#b8ffde>过滤列表 <#71877a>(" + entry.filterMaterials.size() + " / " + SuperHopperData.MAX_FILTER_MATERIALS + ")",
                "<#aab8b0>点击下方 <#d8e3dc>自己背包里的物品 <#aab8b0>添加到过滤列表",
                "<#aab8b0>点击下方 <#ffb4a8>已添加的物品 <#aab8b0>将其移除"
        ));

        List<Material> materials = new ArrayList<>(entry.filterMaterials);
        for (int i = 0; i < FILTER_SLOTS.length; i++) {
            int slot = FILTER_SLOTS[i];
            if (i < materials.size()) {
                Material mat = materials.get(i);
                ItemStack item = new ItemStack(mat);
                ItemMeta meta = item.getItemMeta();
                meta.lore(List.of(
                        line("<#71877a>" + mat.name()),
                        line("<#ffb4a8>» 点击移除此过滤物品")
                ));
                item.setItemMeta(meta);
                inv.setItem(slot, item);
            } else {
                inv.setItem(slot, null);
            }
        }

        String packStatus = entry.shulkerPackMode
                ? "<#c77dff>已开启（空盒余量 " + (emptyBoxes > 0 ? "<#7CFF4D>" + emptyBoxes : "<#ff8a80>0") + "<#c77dff>）"
                : "<#aab8b0>未开启";
        inv.setItem(SLOT_SUMMARY, icon(
                Material.ENDER_CHEST,
                "<#b8ffde>漏斗状态总览",
                "<#aab8b0>位置：<#d8e3dc>" + entry.worldName + " (" + entry.pos.x() + ", " + entry.pos.y() + ", " + entry.pos.z() + ")",
                "<#aab8b0>区域尺寸：<#ffd166>" + boxSide + "×" + boxSide + "×" + boxSide
                        + " <#71877a>(偏移 " + formatOffset(entry.offsetX) + ", " + formatOffset(entry.offsetY) + ", " + formatOffset(entry.offsetZ) + ")",
                "<#aab8b0>目标容器：<#d8e3dc>" + manager.describeTargetContainer(entry),
                "<#aab8b0>打包模式：" + packStatus,
                "<#aab8b0>存储顺序：" + (entry.shulkerPackMode
                        ? "<#c77dff>满盒打包入目标容器 <#aab8b0>（自身 5 格仅作空盒仓）"
                        : "<#7CFF4D>优先指向容器 <#aab8b0>→ <#ffd166>满后存入自身"),
                "<#ffd166>» 左键切换尺寸 (3×3 / 5×5 / 9×9) · <#6ee7ff>右键预览边框"
        ));

        inv.setItem(SLOT_CLEAR_FILTER, icon(
                Material.RED_STAINED_GLASS_PANE,
                "<#ff8a80>清空过滤列表",
                "<#aab8b0>移除当前全部过滤材质"
        ));
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof SuperHopperHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        Entry entry = manager.getEntry(holder.pos);
        if (entry == null) {
            player.closeInventory();
            return;
        }

        int rawSlot = event.getRawSlot();
        if (rawSlot < 0) return;

        if (rawSlot >= SIZE) {
            if (event.getClickedInventory() != player.getInventory()) return;
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType().isAir()) return;
            Material mat = clicked.getType();
            if (entry.filterMaterials.contains(mat)) {
                player.sendMessage(line("<#ffd166>该物品材质已在过滤列表中。"));
                return;
            }
            if (entry.filterMaterials.size() >= SuperHopperData.MAX_FILTER_MATERIALS) {
                player.sendMessage(line("<#ff8a80>过滤列表已达上限（最多 " + SuperHopperData.MAX_FILTER_MATERIALS + " 种）。"));
                return;
            }
            entry.filterMaterials.add(mat);
            manager.saveAndUpdate(entry, false);
            return;
        }

        switch (rawSlot) {
            case SLOT_ENABLED -> {
                entry.enabled = !entry.enabled;
                manager.saveAndUpdate(entry, false);
                if (entry.enabled) {
                    manager.sweepNow(entry);
                }
            }
            case SLOT_FILTER_MODE -> {
                entry.filterMode = entry.filterMode.next();
                manager.saveAndUpdate(entry, false);
            }
            case SLOT_VOID_OVERFLOW -> {
                entry.voidOverflow = !entry.voidOverflow;
                manager.saveAndUpdate(entry, false);
            }
            case SLOT_IGNORE_DROP -> {
                entry.ignorePlayerDrop = !entry.ignorePlayerDrop;
                manager.saveAndUpdate(entry, false);
            }
            case SLOT_OFFSET_X -> {
                int next = updateOffsetValue(entry.offsetX, event);
                if (next != entry.offsetX) {
                    entry.offsetX = next;
                    manager.saveAndUpdate(entry, true);
                }
                manager.showRangeBorder(player, entry);
            }
            case SLOT_OFFSET_Y -> {
                int next = updateOffsetValue(entry.offsetY, event);
                if (next != entry.offsetY) {
                    entry.offsetY = next;
                    manager.saveAndUpdate(entry, false);
                }
                manager.showRangeBorder(player, entry);
            }
            case SLOT_OFFSET_Z -> {
                int next = updateOffsetValue(entry.offsetZ, event);
                if (next != entry.offsetZ) {
                    entry.offsetZ = next;
                    manager.saveAndUpdate(entry, true);
                }
                manager.showRangeBorder(player, entry);
            }
            case SLOT_SUMMARY -> {
                if (!event.isRightClick()) {
                    entry.radius = SuperHopperData.nextRadius(entry.radius);
                    manager.saveAndUpdate(entry, true);
                }
                manager.showRangeBorder(player, entry);
            }
            case SLOT_SWEEP -> manager.sweepOnce(player, entry);
            case SLOT_SHULKER_PACK -> manager.toggleShulkerPackMode(player, entry);
            case SLOT_EXTRACT_BUFFER -> manager.extractPackBuffer(player, entry);
            case SLOT_CLEAR_FILTER -> {
                if (!entry.filterMaterials.isEmpty()) {
                    entry.filterMaterials.clear();
                    manager.saveAndUpdate(entry, false);
                }
            }
            default -> {
                for (int slot : FILTER_SLOTS) {
                    if (slot == rawSlot) {
                        ItemStack icon = event.getCurrentItem();
                        if (icon != null && !icon.getType().isAir()) {
                            entry.filterMaterials.remove(icon.getType());
                            manager.saveAndUpdate(entry, false);
                        }
                        return;
                    }
                }
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof SuperHopperHolder) {
            event.setCancelled(true);
        }
    }

    private static int updateOffsetValue(int current, InventoryClickEvent event) {
        ClickType click = event.getClick();
        if (click == ClickType.MIDDLE || click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            return 0;
        }
        int step = event.isShiftClick() ? 4 : 1;
        int delta = event.isRightClick() ? -step : (event.isLeftClick() ? step : 0);
        return SuperHopperManager.adjustOffset(current, delta, SuperHopperData.MAX_OFFSET);
    }

    private static ItemStack offsetIcon(Material material, String title, int offset, int minCoord, int maxCoord, int boxSide) {
        return icon(
                material,
                "<#b8ffde>" + title + "：<#ffd166>" + formatOffset(offset) + " 格",
                "<#aab8b0>当前区域尺寸：<#d8e3dc>" + boxSide + "×" + boxSide + "×" + boxSide,
                "<#aab8b0>当前坐标覆盖：<#d8e3dc>" + minCoord + " ~ " + maxCoord,
                "<#aab8b0>可调范围：<#d8e3dc>-" + SuperHopperData.MAX_OFFSET + " ~ +" + SuperHopperData.MAX_OFFSET + " 格",
                "<#ffd166>» 左键 +1 / 右键 -1（按住 Shift ±4）",
                "<#71877a>» 中键或按 Q 归零"
        );
    }

    private static String formatOffset(int offset) {
        return offset > 0 ? "+" + offset : String.valueOf(offset);
    }

    private static Component line(String text) {
        return miniMessage.deserialize("<!i>" + text);
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line(name));
        if (lore != null && lore.length > 0) {
            List<Component> list = new ArrayList<>(lore.length);
            for (String s : lore) {
                list.add(line(s));
            }
            meta.lore(list);
        }
        item.setItemMeta(meta);
        return item;
    }
}
