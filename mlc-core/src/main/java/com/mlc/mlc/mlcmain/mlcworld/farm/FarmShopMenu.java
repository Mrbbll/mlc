package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDefinition;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropItemFactory;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmFertilizer;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmStructure;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmDecoration;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmSprinklerTier;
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
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code /farm shop} 时令种子商店（仅出售当前季节可种植的种子与基础农具）。
 * <p>
 * 仅通过 Vault {@link Economy} 扣费，不耦合主服经济实现，便于后续独立拆分。
 */
public final class FarmShopMenu implements Listener {
    private static final int SIZE = 54;
    private static final int SLOT_SEASON = 4;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_UPGRADE = 46;
    private static final int SLOT_HOE = 48;
    private static final int SLOT_BALANCE = 49;
    private static final int SLOT_CAN = 50;
    private static final int SLOT_SELL = 52;
    private static final int SLOT_MYSTERY_BOX = 31;
    private static final double MYSTERY_BOX_PRICE = 120.0;
    private static final int[] FERTILIZER_SLOTS = {28, 29, 30};
    private static final int[] DECORATION_SLOTS = {38, 42};
    private static final int[] SPRINKLER_SLOTS = {32, 33, 34};

    private static final double HOE_PRICE = 50.0;
    private static final double CAN_PRICE = 80.0;

    private static final class Holder implements InventoryHolder {
        private final Season season;
        private final Map<Integer, CropDefinition> seedSlots;
        private Inventory inventory;

        private Holder(Season season, Map<Integer, CropDefinition> seedSlots) {
            this.season = season;
            this.seedSlots = seedSlots;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>时令种子商店目前仅对管理员开放。"));
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            player.sendMessage(line("<#ffb4a8>作物系统尚未初始化。"));
            return;
        }

        Season season = cropService.currentSeason();
        List<CropDefinition> seasonalCrops = cropService.registry().cropsForSeason(season);
        Map<Integer, CropDefinition> seedSlots = new HashMap<>();
        Holder holder = new Holder(season, seedSlots);

        String seasonColor = switch (season) {
            case SPRING -> "#b8ffde";
            case SUMMER -> "#ffd166";
            case AUTUMN -> "#f59b2a";
            case WINTER -> "#76baff";
        };
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.SHOP.title(player, SIZE, "时令种子商店 · " + season.displayName() + "季"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        ItemStack seasonBadge = icon(Material.PAPER,
                "<" + seasonColor + "><b>当前季节：" + season.displayName() + "季",
                "<#aab8b0>商店仅出售本季适宜种植的种子",
                "<#aab8b0>本季作物数量：<#ffd166>" + seasonalCrops.size() + " 种",
                "<#71877a>每 30 天自动换季轮换");
        ItemMeta sMeta = seasonBadge.getItemMeta();
        sMeta.setItemModel(org.bukkit.NamespacedKey.fromString(seasonModel(season)));
        seasonBadge.setItemMeta(sMeta);
        inv.setItem(SLOT_SEASON, seasonBadge);

        // 中间 2 行 x 5 列 = 10 个种子槽位（11..15, 20..24），备用槽避开设施与装饰
        int[] preferredSlots = {
                11, 12, 13, 14, 15,
                20, 21, 22, 23, 24,
                10, 16, 19, 25, 39, 40, 41, 9, 17, 18
        };
        int limit = Math.min(seasonalCrops.size(), preferredSlots.length);
        for (int i = 0; i < limit; i++) {
            CropDefinition def = seasonalCrops.get(i);
            int slot = preferredSlots[i];
            seedSlots.put(slot, def);
            inv.setItem(slot, buildSeedShopItem(cropService, def));
        }

        // 第 4 行左侧：3 种肥料（28..30），右侧：3 档自动洒水器（32..34）
        FarmFertilizer[] ferts = FarmFertilizer.values();
        for (int i = 0; i < Math.min(ferts.length, FERTILIZER_SLOTS.length); i++) {
            FarmFertilizer f = ferts[i];
            ItemStack guide = icon(Material.PAPER, "<#ffd166>" + f.displayName() + " · 堆肥配方",
                    "<#d8e3dc>" + f.description(), "<#aab8b0>猪粪 ×1 · 堆肥箱加工 5 分钟",
                    "<#b8ffde>右键堆肥箱的产物切换配方，点击前往工坊");
            guide.editMeta(meta -> meta.setItemModel(org.bukkit.NamespacedKey.fromString(f.itemModel())));
            inv.setItem(FERTILIZER_SLOTS[i], guide);
        }
        FarmSprinklerTier[] sprs = FarmSprinklerTier.values();
        for (int i = 0; i < Math.min(sprs.length, SPRINKLER_SLOTS.length); i++) {
            FarmSprinklerTier s = sprs[i];
            inv.setItem(SPRINKLER_SLOTS[i], buildSupplyShopItem(
                    cropService.itemFactory().createSprinkler(s, 1),
                    s.price(),
                    false
            ));
        }

        for (var kind : FarmStructure.Kind.values()) {
            if (kind.recipe != null) continue;
            inv.setItem(kind.slot, buildSupplyShopItem(cropService.itemFactory().blueprint(kind), kind.price, false));
        }
        for (FarmDecoration type : FarmDecoration.values()) {
            inv.setItem(DECORATION_SLOTS[type.ordinal()], buildSupplyShopItem(
                    cropService.itemFactory().createDecoration(type), type.price(), false));
        }

        inv.setItem(SLOT_MYSTERY_BOX, buildSupplyShopItem(
                cropService.itemFactory().createMysterySeedBox(1),
                MYSTERY_BOX_PRICE,
                false
        ));

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场菜单"));
        ItemStack upgradeIcon = icon(Material.PAPER,
                "<#ffd166><b>农具升级工坊",
                "<#aab8b0>将锄头与水壶升级至铜/金/秘银",
                "<#aab8b0>解锁 1×3 / 3×3 / 3×5 范围耕作与浇水",
                "",
                "<#ffd166>点击打开工坊");
        ItemMeta uMeta = upgradeIcon.getItemMeta();
        uMeta.setItemModel(org.bukkit.NamespacedKey.fromString("mlc:crops/farm_icon_upgrade"));
        upgradeIcon.setItemMeta(uMeta);
        inv.setItem(SLOT_UPGRADE, upgradeIcon);
        inv.setItem(SLOT_HOE, buildToolShopItem(
                cropService.itemFactory().createHoe(),
                "农场铁锄",
                HOE_PRICE,
                "开垦耕地 / 潜行铲除作物或还原泥土"
        ));
        inv.setItem(SLOT_CAN, buildToolShopItem(
                cropService.itemFactory().createWateringCan(CropItemFactory.DEFAULT_CAN_CAPACITY),
                "铁制水壶",
                CAN_PRICE,
                "右键水源装满 / 右键耕地或作物浇水"
        ));
        ItemStack sellIcon = icon(Material.PAPER,
                "<#ffd166><b>出售作物与渔获 · 今日行情",
                "<#aab8b0>打开农场出货箱出售作物与季节鱼",
                "<#ffb4a8>今日滞销 ×0.5 <#71877a>| <#b8ffde>今日热销 ×1.3",
                "<#aab8b0>跨季作物 ×0.8",
                "",
                "<#ffd166>点击前往出售");
        ItemMeta sellMeta = sellIcon.getItemMeta();
        sellMeta.setItemModel(org.bukkit.NamespacedKey.fromString("mlc:crops/shipping_bin_icon"));
        sellIcon.setItemMeta(sellMeta);
        inv.setItem(SLOT_SELL, sellIcon);
        updateBalanceIcon(player, inv);

        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() == null || !event.getClickedInventory().equals(holder.inventory)) {
            return;
        }
        if (!FarmCommand.canOpen(player)) {
            player.closeInventory();
            player.sendMessage(line("<#ffb4a8>时令种子商店目前仅对管理员开放。"));
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            player.closeInventory();
            return;
        }

        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            FarmMenu.open(player);
            return;
        }
        if (slot == SLOT_UPGRADE) {
            FarmToolUpgradeMenu.open(player);
            return;
        }
        if (slot == SLOT_HOE) {
            purchase(player, holder.inventory, HOE_PRICE, "农场铁锄",
                    cropService.itemFactory().createHoe(), 1);
            return;
        }
        if (slot == SLOT_CAN) {
            purchase(player, holder.inventory, CAN_PRICE, "铁制水壶",
                    cropService.itemFactory().createWateringCan(CropItemFactory.DEFAULT_CAN_CAPACITY), 1);
            return;
        }
        if (slot == SLOT_SELL) {
            FarmSellMenu.open(player);
            return;
        }
        if (slot == SLOT_MYSTERY_BOX) {
            purchase(player, holder.inventory, MYSTERY_BOX_PRICE, "时令神秘种子礼盒",
                    cropService.itemFactory().createMysterySeedBox(1), 1);
            return;
        }
        for (int i = 0; i < FERTILIZER_SLOTS.length && i < FarmFertilizer.values().length; i++) {
            if (slot == FERTILIZER_SLOTS[i]) {
                Bukkit.getScheduler().runTask(com.mlc.mlc.Mlc.instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder()==holder)
                        com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu.open(player);
                });
                return;
            }
        }
        for (int i = 0; i < SPRINKLER_SLOTS.length && i < FarmSprinklerTier.values().length; i++) {
            if (slot == SPRINKLER_SLOTS[i]) {
                FarmSprinklerTier s = FarmSprinklerTier.values()[i];
                purchase(player, holder.inventory, s.price(), s.displayName(),
                        cropService.itemFactory().createSprinkler(s, 1), 1);
                return;
            }
        }

        for (var kind : FarmStructure.Kind.values()) {
            if (kind.recipe != null) continue;
            if (slot == kind.slot) {
                purchase(player, holder.inventory, kind.price, kind.label + "蓝图", cropService.itemFactory().blueprint(kind), 1);
                return;
            }
        }
        for (FarmDecoration type : FarmDecoration.values()) {
            if (slot == DECORATION_SLOTS[type.ordinal()]) {
                purchase(player, holder.inventory, type.price(), type.displayName(),
                        cropService.itemFactory().createDecoration(type), 1);
                return;
            }
        }

        CropDefinition def = holder.seedSlots.get(slot);
        if (def == null) {
            return;
        }
        // 防止跨季瞬间仍按旧页面买到过期种子
        if (!def.growsIn(cropService.currentSeason())) {
            player.sendMessage(line("<#ffd166>季节已更换，商店已为你刷新。"));
            open(player);
            return;
        }

        int amount = switch (event.getClick()) {
            case RIGHT -> 8;
            case SHIFT_LEFT -> 16;
            case LEFT -> 1;
            default -> 0;
        };
        if (amount <= 0) {
            return;
        }
        double total = def.seedPrice() * amount;
        purchase(player, holder.inventory, total, def.displayName() + "种子",
                cropService.itemFactory().createSeed(def, amount), amount);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    public static void buyBlueprint(Player player, FarmStructure.Kind machine) {
        CropService crops = CropService.instance();
        if (crops == null || (machine.recipe == null && !machine.housing()) || !FarmCommand.canOpen(player)) return;
        purchase(player, null, machine.price, machine.label + "蓝图", crops.itemFactory().blueprint(machine), 1);
    }

    public static void buySupply(Player player, com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmSupply supply, int qty) {
        if (!com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmSupply.SHOP.contains(supply) || !FarmCommand.canOpen(player) || qty < 1 || qty > 8) return;
        purchase(player, null, supply.price * qty, supply.label, supply.item(qty), qty);
    }

    private static void purchase(Player player, Inventory inv, double totalPrice,
                                 String displayName, ItemStack item, int amount) {
        Economy economy = economy();
        if (economy == null) {
            player.sendMessage(line("<#ffb4a8>经济服务不可用，无法购买。"));
            return;
        }
        if (!economy.has(player, totalPrice)) {
            player.sendMessage(line("<#ffb4a8>余额不足，需要 <#ffd166>"
                    + formatPrice(totalPrice) + " <#ffb4a8>水晶币。"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return;
        }
        var result = economy.withdrawPlayer(player, totalPrice);
        if (!result.transactionSuccess()) {
            player.sendMessage(line("<#ffb4a8>扣款失败：" + result.errorMessage));
            return;
        }

        var leftover = player.getInventory().addItem(item);
        leftover.values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.25f);
        player.sendMessage(line("<#b8ffde>购买成功：<#d8e3dc>" + displayName + " ×" + amount
                + " <#aab8b0>（花费 <#ffd166>" + formatPrice(totalPrice) + " <#aab8b0>水晶币）"));
        if (inv != null) updateBalanceIcon(player, inv);
    }

    private static ItemStack buildSeedShopItem(CropService cropService, CropDefinition def) {
        ItemStack item = cropService.itemFactory().createSeed(def, 1);
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = new ArrayList<>();
        if (meta.hasLore() && meta.lore() != null) {
            lore.addAll(meta.lore());
        }
        lore.add(line(" "));
        lore.add(line("<#71877a>种子单价：<#ffd166>" + formatPrice(def.seedPrice()) + " 水晶币"));
        lore.add(line("<#71877a>果实参考价：<#d8e3dc>" + formatPrice(def.basePrice()) + " 水晶币"
                + (def.harvestMax() > 1 ? " ×" + def.harvestMin() + "-" + def.harvestMax() : "")));
        lore.add(line(" "));
        lore.add(line("<#b8ffde>左键 <#d8e3dc>买 1 份  <#b8ffde>右键 <#d8e3dc>买 8 份"));
        lore.add(line("<#b8ffde>Shift+左键 <#d8e3dc>买 16 份"));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack buildSupplyShopItem(ItemStack template, double price, boolean bulkRightClick) {
        ItemMeta meta = template.getItemMeta();
        List<Component> lore = new ArrayList<>();
        if (meta.hasLore() && meta.lore() != null) {
            lore.addAll(meta.lore());
        }
        lore.add(line(" "));
        lore.add(line("<#71877a>价格：<#ffd166>" + formatPrice(price) + " 水晶币"));
        lore.add(line(bulkRightClick
                ? "<#b8ffde>左键买 1 份 <#71877a>| <#ffd166>右键买 8 份"
                : "<#ffd166>左键点击购买"));
        meta.lore(lore);
        template.setItemMeta(meta);
        return template;
    }

    private static ItemStack buildToolShopItem(ItemStack template, String name, double price, String desc) {
        ItemMeta meta = template.getItemMeta();
        meta.lore(List.of(
                line("<#aab8b0>" + desc),
                line(" "),
                line("<#71877a>价格：<#ffd166>" + formatPrice(price) + " 水晶币"),
                line("<#ffd166>点击购买")
        ));
        template.setItemMeta(meta);
        return template;
    }

    private static void updateBalanceIcon(Player player, Inventory inv) {
        Economy economy = economy();
        String balance = economy != null ? formatPrice(economy.getBalance(player)) : "N/A";
        inv.setItem(SLOT_BALANCE, icon(Material.GOLD_INGOT,
                "<#ffd166>当前余额",
                "<#aab8b0>持有 <#ffd166>" + balance + " 水晶币"));
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }

    private static String seasonModel(Season season) {
        return switch (season) {
            case SPRING -> "mlc:crops/season_spring";
            case SUMMER -> "mlc:crops/season_summer";
            case AUTUMN -> "mlc:crops/season_autumn";
            case WINTER -> "mlc:crops/season_winter";
        };
    }

    private static Material seasonIcon(Season season) {
        return switch (season) {
            case SPRING -> Material.CHERRY_SAPLING;
            case SUMMER -> Material.SUNFLOWER;
            case AUTUMN -> Material.PUMPKIN;
            case WINTER -> Material.SNOWBALL;
        };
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
            meta.lore(Arrays.stream(lore).map(FarmShopMenu::line).toList());
        }
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }
}
