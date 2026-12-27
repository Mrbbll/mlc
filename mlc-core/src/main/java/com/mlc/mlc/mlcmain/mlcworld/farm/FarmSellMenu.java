package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDefinition;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropMarketService;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishDefinition;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code /farm sell} 作物出售与今日行情菜单。
 * <p>
 * 仅通过 Vault {@link Economy} 打款；关闭界面时自动退回未售出的物品。
 */
public final class FarmSellMenu implements Listener {
    private static final int SIZE = 54;
    private static final int SLOT_MARKET = 4;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_SELL_BOX = 48;
    private static final int SLOT_BALANCE = 49;
    private static final int SLOT_SELL_ALL = 50;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>作物出售功能目前仅对管理员开放。"));
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            player.sendMessage(line("<#ffb4a8>作物系统尚未初始化。"));
            return;
        }

        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.SELL.title(player, SIZE, "出货箱 · 今日行情"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            if (!isStorage(i)) {
                inv.setItem(i, border);
            }
        }

        updateMarketBoard(cropService, inv);
        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回种子商店"));
        inv.setItem(SLOT_SELL_BOX, icon(Material.EMERALD,
                "<#b8ffde><b>出售容器内作物/渔获",
                "<#aab8b0>将收获的作物或季节鱼放入中间格子后点击",
                "<#aab8b0>其他物品会自动保留在容器中",
                "<#71877a>关闭界面时未售出物品自动退回背包"));
        inv.setItem(SLOT_SELL_ALL, icon(Material.HOPPER,
                "<#ffd166><b>一键出售全部作物/渔获",
                "<#aab8b0>同时扫描容器与背包中的所有农场作物与季节鱼",
                "<#aab8b0>按今日行情与品质倍率即时结算"));
        updateBalanceIcon(player, inv);

        player.openInventory(inv);
    }

    public static void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder) {
                returnUnsold(player, holder.inventory);
                player.closeInventory();
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        if (event.getClick() == ClickType.NUMBER_KEY
                && event.getRawSlot() >= 0 && event.getRawSlot() < SIZE && !isStorage(event.getRawSlot())) {
            event.setCancelled(true);
            return;
        }
        if (event.getRawSlot() >= SIZE) {
            return; // 允许玩家操作自己的背包并 Shift 放入容器
        }
        if (isStorage(event.getRawSlot())) {
            return; // 允许自由存取中间容器槽位
        }

        event.setCancelled(true);
        if (!FarmCommand.canOpen(player)) {
            returnUnsold(player, holder.inventory);
            player.closeInventory();
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            returnUnsold(player, holder.inventory);
            player.closeInventory();
            return;
        }

        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            returnUnsold(player, holder.inventory);
            FarmShopMenu.open(player);
        } else if (slot == SLOT_SELL_BOX) {
            sellItems(player, cropService, holder.inventory, false);
        } else if (slot == SLOT_SELL_ALL) {
            sellItems(player, cropService, holder.inventory, true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) {
            return;
        }
        for (int slot : event.getRawSlots()) {
            if (slot < SIZE && !isStorage(slot)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Holder holder
                && event.getPlayer() instanceof Player player) {
            returnUnsold(player, holder.inventory);
        }
    }

    private static void sellItems(Player player, CropService cropService, Inventory box, boolean includePlayerInv) {
        Economy economy = economy();
        if (economy == null) {
            player.sendMessage(line("<#ffb4a8>经济服务不可用，无法出售作物。"));
            return;
        }

        CropMarketService marketService = cropService.market();
        CropMarketService.MarketSnapshot market = marketService.currentMarket(
                cropService.currentElapsedDay(), cropService.currentSeason());

        double totalEarned = 0.0;
        int totalCount = 0;
        Map<String, Integer> soldByCrop = new LinkedHashMap<>();
        Map<String, Integer> soldByFish = new LinkedHashMap<>();
        Map<String, Integer> soldByArtisan = new LinkedHashMap<>();
        SeasonalFishingService fishingService = SeasonalFishingService.instance();

        List<SlotRef> refs = new ArrayList<>();
        for (int i = 0; i < SIZE; i++) {
            if (isStorage(i)) {
                refs.add(new SlotRef(box, i));
            }
        }
        if (includePlayerInv) {
            Inventory pInv = player.getInventory();
            for (int i = 0; i < 36; i++) {
                refs.add(new SlotRef(pInv, i));
            }
        }

        for (SlotRef ref : refs) {
            ItemStack stack = ref.inventory.getItem(ref.slot);
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            String cropId = cropService.itemFactory().produceCropId(stack);
            if (cropId != null) {
                CropDefinition def = cropService.registry().get(cropId);
                if (def == null) {
                    continue;
                }
                String quality = cropService.itemFactory().produceQuality(stack);
                double unit = marketService.unitPrice(def, quality, market);
                int amount = stack.getAmount();

                totalEarned += unit * amount;
                totalCount += amount;
                soldByCrop.merge(cropId, amount, Integer::sum);
                ref.inventory.setItem(ref.slot, null);
                continue;
            }
            if (fishingService != null) {
                double fishUnit = fishingService.priceForItem(stack);
                if (fishUnit > 0.0) {
                    String fishId = fishingService.itemFactory().fishId(stack);
                    int amount = stack.getAmount();
                    totalEarned += fishUnit * amount;
                    totalCount += amount;
                    soldByFish.merge(fishId, amount, Integer::sum);
                    ref.inventory.setItem(ref.slot, null);
                    continue;
                }
            }
            double artisanUnit = FarmArtisanMenu.artisanValue(stack);
            if (artisanUnit > 0.0) {
                String label = FarmArtisanMenu.artisanDisplayLabel(stack);
                int amount = stack.getAmount();
                totalEarned += artisanUnit * amount;
                totalCount += amount;
                soldByArtisan.merge(label, amount, Integer::sum);
                ref.inventory.setItem(ref.slot, null);
            }
        }

        if (totalCount == 0) {
            player.sendMessage(line("<#ffd166>没有找到可出售的农场作物或季节鱼。"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return;
        }

        totalEarned = Math.round(totalEarned * 100.0) / 100.0;
        var deposit = economy.depositPlayer(player, totalEarned);
        if (!deposit.transactionSuccess()) {
            player.sendMessage(line("<#ffb4a8>入账失败：" + deposit.errorMessage));
            return;
        }

        long today = market.epochDay();
        for (Map.Entry<String, Integer> entry : soldByCrop.entrySet()) {
            marketService.recordSale(today, entry.getKey(), entry.getValue());
        }

        List<String> summary = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : soldByCrop.entrySet()) {
            CropDefinition def = cropService.registry().get(entry.getKey());
            String name = def != null ? def.displayName() : entry.getKey();
            summary.add(name + " ×" + entry.getValue());
        }
        if (fishingService != null) {
            for (Map.Entry<String, Integer> entry : soldByFish.entrySet()) {
                SeasonalFishDefinition def = fishingService.registry().get(entry.getKey());
                String name = def != null ? def.displayName() : entry.getKey();
                summary.add(name + " ×" + entry.getValue());
            }
        }
        for (Map.Entry<String, Integer> entry : soldByArtisan.entrySet()) {
            summary.add(entry.getKey() + " ×" + entry.getValue());
        }

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.15f);
        player.sendMessage(line("<#b8ffde>已出售 " + String.join("、", summary)
                + " <#aab8b0>（共 <#ffd166>+" + formatPrice(totalEarned) + " <#aab8b0>水晶币）"));
        updateMarketBoard(cropService, box);
        updateBalanceIcon(player, box);
    }

    private static void returnUnsold(Player player, Inventory box) {
        for (int i = 0; i < SIZE; i++) {
            if (!isStorage(i)) {
                continue;
            }
            ItemStack item = box.getItem(i);
            if (item == null || item.getType().isAir()) {
                continue;
            }
            box.setItem(i, null);
            var leftover = player.getInventory().addItem(item);
            leftover.values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
        }
    }

    private static void updateMarketBoard(CropService cropService, Inventory inv) {
        CropMarketService.MarketSnapshot market = cropService.market().currentMarket(
                cropService.currentElapsedDay(), cropService.currentSeason());
        List<String> lore = new ArrayList<>();
        lore.add("<#aab8b0>当前季节：<#ffd166>" + market.season().displayName() + "季");
        lore.add(" ");

        if (!market.oversuppliedCropIds().isEmpty()) {
            List<String> overNames = new ArrayList<>();
            for (String id : market.oversuppliedCropIds()) {
                CropDefinition def = cropService.registry().get(id);
                if (def != null) {
                    overNames.add(def.displayName());
                }
            }
            if (!overNames.isEmpty()) {
                lore.add("<#ffb4a8>▼ 今日滞销（×0.5）：<b>" + String.join("、", overNames));
            }
        }

        if (!market.hotCropIds().isEmpty()) {
            List<String> hotNames = new ArrayList<>();
            for (String id : market.hotCropIds()) {
                CropDefinition def = cropService.registry().get(id);
                if (def != null) {
                    hotNames.add(def.displayName());
                }
            }
            if (!hotNames.isEmpty()) {
                lore.add("<#b8ffde>▲ 今日热销（×1.3）：<b>" + String.join("、", hotNames));
            }
        }

        lore.add(" ");
        lore.add("<#aab8b0>跨季作物收购价：<#ffd166>×0.8");
        lore.add("<#71877a>品质倍率：普通 ×1.0 / 银星 ×1.25 / 金星 ×1.5");
        inv.setItem(SLOT_MARKET, icon(Material.MAP, "<#ffd166><b>今日作物行情", lore.toArray(String[]::new)));
    }

    private static void updateBalanceIcon(Player player, Inventory inv) {
        Economy economy = economy();
        String balance = economy != null ? formatPrice(economy.getBalance(player)) : "N/A";
        inv.setItem(SLOT_BALANCE, icon(Material.GOLD_INGOT,
                "<#ffd166>当前余额",
                "<#aab8b0>持有 <#ffd166>" + balance + " 水晶币"));
    }

    private static boolean isStorage(int slot) {
        return slot >= 9 && slot < 45 && slot % 9 != 0 && slot % 9 != 8;
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }

    private static String formatPrice(double value) {
        if (Math.abs(value - Math.rint(value)) < 1e-6) {
            return String.valueOf((long) Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static Component line(String text) {
        return miniMessage.deserialize("<!i>" + text);
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name));
        if (lore.length > 0) {
            meta.lore(Arrays.stream(lore).map(FarmSellMenu::line).toList());
        }
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }

    private record SlotRef(Inventory inventory, int slot) {
    }
}
