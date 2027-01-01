package com.mlc.mlc.totalassault.reforge;

import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.battle.BattleManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 熔岩锻砧（铁砧正下方为岩浆块）45 格黑盒装备洗练菜单。 */
public final class ReforgeMenu implements Listener {
    private static final int SIZE = 45;
    private static final int INFO_SLOT = 4;
    private static final int SOURCE_SLOT = 11;
    private static final int STONE_SLOT = 13;
    private static final int RESULT_SLOT = 15;
    private static final int LEFT_ARROW_SLOT = 20;
    private static final int REFORGE_BUTTON = 22;
    private static final int RIGHT_ARROW_SLOT = 24;
    private static final int[] LEFT_PAPERS = {28, 29, 30};
    /** 内部预留给未来锁定石的槽位（当前界面以普通背景玻璃隐藏）。 */
    @SuppressWarnings("unused")
    private static final int RESERVED_LOCK_SLOT = 31;
    private static final int[] RIGHT_PAPERS = {32, 33, 34};
    private static final int STATUS_SLOT = 40;
    private static final int CLOSE_SLOT = 44;

    private static final class Holder implements InventoryHolder {
        private final UUID playerId;
        private Inventory inventory;
        private List<ReforgeRoller.Affix> beforeAffixes = List.of();
        private List<ReforgeRoller.Affix> afterAffixes = List.of();
        private boolean hasReforged;
        private boolean closed;

        private Holder(UUID playerId) {
            this.playerId = playerId;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final JavaPlugin plugin;
    private final BattleManager battleManager;

    public ReforgeMenu(JavaPlugin plugin, BattleManager battleManager) {
        this.plugin = plugin;
        this.battleManager = battleManager;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnvilInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || !isAnvil(block.getType())) return;
        if (block.getRelative(BlockFace.DOWN).getType() != Material.MAGMA_BLOCK) return;
        Player player = event.getPlayer();
        if (player.isSneaking()) return;
        event.setCancelled(true);
        if (battleManager != null && battleManager.isBattling(player.getUniqueId())) {
            player.sendMessage(TaText.line("<#ffb4a8>总力战出战期间无法使用熔岩锻砧。"));
            return;
        }
        open(player);
    }

    public void open(Player player) {
        Holder holder = new Holder(player.getUniqueId());
        Inventory inv = Bukkit.createInventory(holder, SIZE, TaText.line("<#ff9f43>熔岩锻砧 · 装备洗练"));
        holder.inventory = inv;
        ItemStack darkPane = icon(Material.BLACK_STAINED_GLASS_PANE, " ");
        ItemStack lavaPane = icon(Material.ORANGE_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, darkPane);
        }
        inv.setItem(10, lavaPane);
        inv.setItem(12, lavaPane);
        inv.setItem(14, lavaPane);
        inv.setItem(16, lavaPane);
        inv.setItem(SOURCE_SLOT, null);
        inv.setItem(STONE_SLOT, null);
        inv.setItem(RESULT_SLOT, null);

        inv.setItem(INFO_SLOT, icon(Material.MAGMA_CREAM, "<#ff9f43>熔岩锻砧 · 装备洗练",
                "<#aab8b0>左侧放入武器或防具，中间放入熔岩洗练石",
                "<#aab8b0>点击锻造按钮即可随机重塑总力战词条",
                "<#71877a>· 洗练词条仅在总力战中生效",
                "<#71877a>· 重复洗练会覆盖旧词条，保留属性核心与附魔",
                "<#71877a>· 潜行右键熔岩铁砧可打开原版铁砧"));
        inv.setItem(LEFT_ARROW_SLOT, icon(Material.GRAY_STAINED_GLASS_PANE, "<#aab8b0>▼ 洗练前词条"));
        inv.setItem(RIGHT_ARROW_SLOT, icon(Material.GRAY_STAINED_GLASS_PANE, "<#aab8b0>▼ 洗练后词条"));
        inv.setItem(CLOSE_SLOT, icon(Material.BARRIER, "<#ffb4a8>关闭"));
        refreshView(holder);
        player.openInventory(inv);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        if (!(event.getWhoClicked() instanceof Player player) || !holder.playerId.equals(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0) return;

        // 玩家背包区域：仅拦截 Shift 点击并手动定向投放，普通整理允许。
        if (rawSlot >= SIZE) {
            if (event.isShiftClick()) {
                event.setCancelled(true);
                handleShiftFromPlayer(player, holder, event.getSlot());
            }
            return;
        }

        // 顶部 GUI 区域统一接管，防止刷物品或拿走装饰物。
        event.setCancelled(true);
        if (rawSlot == CLOSE_SLOT) {
            Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
            return;
        }
        if (rawSlot == REFORGE_BUTTON) {
            performReforge(player, holder);
            return;
        }
        if (rawSlot == SOURCE_SLOT) {
            handleSourceSlotClick(player, holder, event);
            return;
        }
        if (rawSlot == STONE_SLOT) {
            handleStoneSlotClick(player, holder, event);
            return;
        }
        if (rawSlot == RESULT_SLOT) {
            handleResultSlotClick(player, holder, event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder
                && event.getRawSlots().stream().anyMatch(slot -> slot < SIZE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder) || holder.closed) return;
        holder.closed = true;
        if (event.getPlayer() instanceof Player player) {
            returnItems(player, holder.inventory);
        }
    }

    public void shutdown() {
        HandlerList.unregisterAll(this);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder && !holder.closed) {
                holder.closed = true;
                returnItems(player, holder.inventory);
                player.closeInventory();
            }
        }
    }

    private void handleShiftFromPlayer(Player player, Holder holder, int playerSlot) {
        ItemStack clicked = player.getInventory().getItem(playerSlot);
        if (clicked == null || clicked.getType().isAir()) return;

        if (ReforgeData.isReforgeStone(clicked, plugin)) {
            ItemStack existing = holder.inventory.getItem(STONE_SLOT);
            if (existing == null || existing.getType().isAir()) {
                holder.inventory.setItem(STONE_SLOT, clicked.clone());
                player.getInventory().setItem(playerSlot, null);
            } else if (existing.isSimilar(clicked)) {
                int space = existing.getMaxStackSize() - existing.getAmount();
                if (space <= 0) return;
                int move = Math.min(space, clicked.getAmount());
                existing.setAmount(existing.getAmount() + move);
                if (clicked.getAmount() <= move) player.getInventory().setItem(playerSlot, null);
                else clicked.setAmount(clicked.getAmount() - move);
            } else {
                return;
            }
            refreshView(holder);
            return;
        }

        if (ReforgeData.categoryOf(clicked) != null && clicked.getAmount() == 1) {
            if (!isEmpty(holder.inventory.getItem(SOURCE_SLOT)) || !isEmpty(holder.inventory.getItem(RESULT_SLOT))) {
                player.sendMessage(TaText.line("<#ffd166>请先取出锻砧中的装备。"));
                return;
            }
            holder.inventory.setItem(SOURCE_SLOT, clicked.clone());
            player.getInventory().setItem(playerSlot, null);
            holder.beforeAffixes = ReforgeData.read(holder.inventory.getItem(SOURCE_SLOT), plugin);
            holder.afterAffixes = List.of();
            holder.hasReforged = false;
            refreshView(holder);
        }
    }

    private void handleSourceSlotClick(Player player, Holder holder, InventoryClickEvent event) {
        ItemStack slotItem = holder.inventory.getItem(SOURCE_SLOT);
        ItemStack cursor = event.getCursor();

        if (event.isShiftClick()) {
            if (!isEmpty(slotItem)) {
                giveOrDrop(player, slotItem);
                holder.inventory.setItem(SOURCE_SLOT, null);
                holder.beforeAffixes = List.of();
                holder.afterAffixes = List.of();
                holder.hasReforged = false;
                refreshView(holder);
            }
            return;
        }

        if (isEmpty(cursor)) {
            if (!isEmpty(slotItem)) {
                player.setItemOnCursor(slotItem);
                holder.inventory.setItem(SOURCE_SLOT, null);
                holder.beforeAffixes = List.of();
                holder.afterAffixes = List.of();
                holder.hasReforged = false;
                refreshView(holder);
            }
            return;
        }

        if (!isEmpty(holder.inventory.getItem(RESULT_SLOT))) {
            player.sendMessage(TaText.line("<#ffd166>请先取走右侧洗练后的装备。"));
            return;
        }
        if (ReforgeData.categoryOf(cursor) == null || cursor.getAmount() != 1) {
            player.sendMessage(TaText.line("<#ffb4a8>此处只能放入单件武器或防具。"));
            return;
        }
        holder.inventory.setItem(SOURCE_SLOT, cursor.clone());
        player.setItemOnCursor(isEmpty(slotItem) ? null : slotItem);
        holder.beforeAffixes = ReforgeData.read(holder.inventory.getItem(SOURCE_SLOT), plugin);
        holder.afterAffixes = List.of();
        holder.hasReforged = false;
        refreshView(holder);
    }

    private void handleStoneSlotClick(Player player, Holder holder, InventoryClickEvent event) {
        ItemStack slotItem = holder.inventory.getItem(STONE_SLOT);
        ItemStack cursor = event.getCursor();

        if (event.isShiftClick()) {
            if (!isEmpty(slotItem)) {
                giveOrDrop(player, slotItem);
                holder.inventory.setItem(STONE_SLOT, null);
                refreshView(holder);
            }
            return;
        }

        if (isEmpty(cursor)) {
            if (!isEmpty(slotItem)) {
                if (event.isRightClick() && slotItem.getAmount() > 1) {
                    int take = (slotItem.getAmount() + 1) / 2;
                    ItemStack half = slotItem.clone();
                    half.setAmount(take);
                    slotItem.setAmount(slotItem.getAmount() - take);
                    player.setItemOnCursor(half);
                } else {
                    player.setItemOnCursor(slotItem);
                    holder.inventory.setItem(STONE_SLOT, null);
                }
                refreshView(holder);
            }
            return;
        }

        if (!ReforgeData.isReforgeStone(cursor, plugin)) {
            player.sendMessage(TaText.line("<#ffb4a8>此处只能放入熔岩洗练石。"));
            return;
        }
        if (isEmpty(slotItem)) {
            if (event.isRightClick()) {
                ItemStack one = cursor.clone();
                one.setAmount(1);
                holder.inventory.setItem(STONE_SLOT, one);
                if (cursor.getAmount() <= 1) player.setItemOnCursor(null);
                else {
                    cursor.setAmount(cursor.getAmount() - 1);
                    player.setItemOnCursor(cursor);
                }
            } else {
                holder.inventory.setItem(STONE_SLOT, cursor.clone());
                player.setItemOnCursor(null);
            }
        } else if (slotItem.isSimilar(cursor)) {
            int space = slotItem.getMaxStackSize() - slotItem.getAmount();
            if (space <= 0) return;
            int add = event.isRightClick() ? 1 : Math.min(space, cursor.getAmount());
            slotItem.setAmount(slotItem.getAmount() + add);
            if (cursor.getAmount() <= add) player.setItemOnCursor(null);
            else {
                cursor.setAmount(cursor.getAmount() - add);
                player.setItemOnCursor(cursor);
            }
        } else {
            holder.inventory.setItem(STONE_SLOT, cursor.clone());
            player.setItemOnCursor(slotItem);
        }
        refreshView(holder);
    }

    private void handleResultSlotClick(Player player, Holder holder, InventoryClickEvent event) {
        ItemStack resultItem = holder.inventory.getItem(RESULT_SLOT);
        if (isEmpty(resultItem)) return;
        if (event.isShiftClick()) {
            giveOrDrop(player, resultItem);
            holder.inventory.setItem(RESULT_SLOT, null);
            holder.beforeAffixes = List.of();
            holder.afterAffixes = List.of();
            holder.hasReforged = false;
            refreshView(holder);
            return;
        }
        if (!isEmpty(event.getCursor())) return;
        player.setItemOnCursor(resultItem);
        holder.inventory.setItem(RESULT_SLOT, null);
        holder.beforeAffixes = List.of();
        holder.afterAffixes = List.of();
        holder.hasReforged = false;
        refreshView(holder);
    }

    private void performReforge(Player player, Holder holder) {
        ItemStack source = holder.inventory.getItem(SOURCE_SLOT);
        ItemStack result = holder.inventory.getItem(RESULT_SLOT);
        ItemStack equipment = !isEmpty(source) ? source : result;
        if (isEmpty(equipment)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            player.sendMessage(TaText.line("<#ffb4a8>请先在左侧放入要洗练的武器或防具。"));
            return;
        }
        ReforgeStat.Category category = ReforgeData.categoryOf(equipment);
        if (category == null || equipment.getAmount() != 1) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            player.sendMessage(TaText.line("<#ffb4a8>该物品无法进行总力战洗练。"));
            return;
        }
        ItemStack stone = holder.inventory.getItem(STONE_SLOT);
        if (isEmpty(stone) || !ReforgeData.isReforgeStone(stone, plugin)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            player.sendMessage(TaText.line("<#ffb4a8>请在中间放入熔岩洗练石。"));
            return;
        }

        List<ReforgeRoller.Affix> previous = ReforgeData.read(equipment, plugin);
        if (stone.getAmount() <= 1) {
            holder.inventory.setItem(STONE_SLOT, null);
        } else {
            stone.setAmount(stone.getAmount() - 1);
            holder.inventory.setItem(STONE_SLOT, stone);
        }

        List<ReforgeRoller.Affix> rolled = ReforgeRoller.roll(category);
        ItemStack reforged = equipment.clone();
        ReforgeData.write(reforged, rolled, plugin);
        holder.inventory.setItem(SOURCE_SLOT, null);
        holder.inventory.setItem(RESULT_SLOT, reforged);
        holder.beforeAffixes = previous;
        holder.afterAffixes = rolled;
        holder.hasReforged = true;

        boolean hasEpic = rolled.stream().anyMatch(a -> a.tier() == ReforgeTier.EPIC);
        boolean hasRare = rolled.stream().anyMatch(a -> a.tier() == ReforgeTier.RARE);
        if (hasEpic) {
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.15f);
            player.sendMessage(TaText.line("<#ff595e><b>[熔岩锻砧]</b> <#ffd166>锻造出高级词条！"));
        } else if (hasRare) {
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7f, 1.25f);
        } else {
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7f, 0.95f);
        }
        refreshView(holder);
    }

    private void refreshView(Holder holder) {
        Inventory inv = holder.inventory;
        ItemStack source = inv.getItem(SOURCE_SLOT);
        ItemStack result = inv.getItem(RESULT_SLOT);
        ItemStack stone = inv.getItem(STONE_SLOT);
        ItemStack activeEquipment = !isEmpty(source) ? source : result;
        boolean hasEquipment = !isEmpty(activeEquipment) && ReforgeData.categoryOf(activeEquipment) != null;
        boolean hasStone = !isEmpty(stone) && ReforgeData.isReforgeStone(stone, plugin);

        renderPapers(inv, LEFT_PAPERS, holder.beforeAffixes, "洗练前词条");
        renderPapers(inv, RIGHT_PAPERS, holder.afterAffixes, "洗练后词条");

        if (hasEquipment && hasStone) {
            List<String> lore = new ArrayList<>();
            lore.add("<#aab8b0>消耗：<#ff9f43>熔岩洗练石 x1");
            lore.add(!isEmpty(result)
                    ? "<#b8ffde>» 点击继续对右侧装备重塑词条"
                    : "<#b8ffde>» 点击开始洗练并生成至右侧");
            lore.add("<#71877a>重复洗练将覆盖旧词条");
            inv.setItem(REFORGE_BUTTON, icon(Material.ANVIL, "<#ffd166><b>开始洗练</b>", lore.toArray(String[]::new)));
        } else {
            List<String> lore = new ArrayList<>();
            if (!hasEquipment) lore.add("<#ffb4a8>· 请在左侧放入武器或防具");
            if (!hasStone) lore.add("<#ffb4a8>· 请在中间放入熔岩洗练石");
            inv.setItem(REFORGE_BUTTON, icon(Material.GRAY_DYE, "<#71877a>等待放入材料", lore.toArray(String[]::new)));
        }

        if (holder.hasReforged && !holder.afterAffixes.isEmpty()) {
            ReforgeTier highest = ReforgeTier.COMMON;
            for (ReforgeRoller.Affix affix : holder.afterAffixes) {
                if (affix.tier().ordinal() > highest.ordinal()) highest = affix.tier();
            }
            List<String> lore = new ArrayList<>();
            for (ReforgeRoller.Affix affix : holder.afterAffixes) {
                lore.add(affix.formatLine());
            }
            lore.add("<#71877a>可直接取走右侧装备，或继续点击洗练");
            Material mat = highest == ReforgeTier.EPIC ? Material.NETHER_STAR : Material.AMETHYST_SHARD;
            inv.setItem(STATUS_SLOT, icon(mat, highest.colorTag() + "本次洗练完成", lore.toArray(String[]::new)));
        } else {
            inv.setItem(STATUS_SLOT, icon(Material.BLACK_STAINED_GLASS_PANE, " "));
        }
    }

    private static void renderPapers(Inventory inv, int[] slots, List<ReforgeRoller.Affix> affixes, String titlePrefix) {
        for (int i = 0; i < slots.length; i++) {
            if (i < affixes.size()) {
                ReforgeRoller.Affix affix = affixes.get(i);
                inv.setItem(slots[i], icon(Material.PAPER,
                        affix.tier().colorTag() + "词条 #" + (i + 1) + " · " + affix.stat().displayName(),
                        affix.formatLine(),
                        "<#71877a>仅在总力战中生效"));
            } else {
                inv.setItem(slots[i], icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE,
                        "<#71877a>" + titlePrefix + " #" + (i + 1),
                        "<#5c6b63>暂无词条"));
            }
        }
    }

    private void returnItems(Player player, Inventory inv) {
        for (int slot : new int[]{SOURCE_SLOT, STONE_SLOT, RESULT_SLOT}) {
            ItemStack item = inv.getItem(slot);
            if (!isEmpty(item)) {
                inv.setItem(slot, null);
                giveOrDrop(player, item);
            }
        }
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
        for (ItemStack left : overflow.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), left);
        }
    }

    private static boolean isAnvil(Material type) {
        return type == Material.ANVIL || type == Material.CHIPPED_ANVIL || type == Material.DAMAGED_ANVIL;
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(TaText.line(name));
        if (lore.length > 0) {
            meta.lore(java.util.Arrays.stream(lore).map(TaText::line).toList());
        }
        item.setItemMeta(meta);
        return item;
    }
}
