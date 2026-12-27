package com.mlc.mlc.mlcmain.mlcworld.farm.artisan;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmSellMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDefinition;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishDefinition;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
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
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code /farm craft} 农场手工作坊 GUI：将收获作物与季节鱼加工成高附加值手工产物。
 */
public final class FarmArtisanMenu implements Listener {
    private static final int SIZE = 27;
    private static final int[] MACHINE_SLOTS = {10, 12, 14, 16};
    private static final int SLOT_BACK = 18;
    private static final int SLOT_SELL = 26;

    private static NamespacedKey typeKey;
    private static NamespacedKey valueKey;
    private static NamespacedKey sourceKey;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void initKeys(JavaPlugin plugin) {
        typeKey = new NamespacedKey(plugin, "artisan_type");
        valueKey = new NamespacedKey(plugin, "artisan_value");
        sourceKey = new NamespacedKey(plugin, "artisan_source");
    }

    public static double artisanValue(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || valueKey == null) {
            return -1.0;
        }
        Double val = item.getItemMeta().getPersistentDataContainer().get(valueKey, PersistentDataType.DOUBLE);
        return val != null && val > 0 ? val : -1.0;
    }

    public static String artisanDisplayLabel(ItemStack item) {
        if (item == null || !item.hasItemMeta() || typeKey == null) {
            return "手工产物";
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        FarmArtisanType t = FarmArtisanType.fromId(pdc.get(typeKey, PersistentDataType.STRING));
        String src = pdc.get(sourceKey, PersistentDataType.STRING);
        String base = t != null ? t.productName() : "手工产物";
        return (src != null && !src.isBlank()) ? (src + "·" + base) : base;
    }

    public static ItemStack createArtisanProduct(FarmArtisanType type, String sourceName, double unitValue) {
        ItemStack item = ItemStack.of(Material.PAPER, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line("<" + type.colorHex() + "><b>" + sourceName + "·" + type.productName()));
        NamespacedKey model = NamespacedKey.fromString(type.productModel());
        if (model != null) {
            meta.setItemModel(model);
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (type.glint()) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.lore(List.of(
                line("<#aab8b0>农场手工作坊匠心出品"),
                line(" "),
                line("<#71877a>原料风味：<#d8e3dc>" + sourceName),
                line("<#71877a>出货箱收购价：<#ffd166>" + String.format(Locale.ROOT, "%.1f", unitValue) + " 水晶币"),
                line("<#71877a>可投入 <#b8ffde>/farm sell <#71877a>高价出售")
        ));
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (typeKey != null) {
            pdc.set(typeKey, PersistentDataType.STRING, type.id());
            pdc.set(valueKey, PersistentDataType.DOUBLE, unitValue);
            pdc.set(sourceKey, PersistentDataType.STRING, sourceName);
        }
        item.setItemMeta(meta);
        return item;
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>农场手工作坊目前仅对管理员开放。"));
            return;
        }
        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, SIZE, line("<#ffd166>农场手工作坊 · 农副加工"));
        holder.inventory = inv;
        refresh(player, inv);
        player.openInventory(inv);
    }

    private static void refresh(Player player, Inventory inv) {
        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        FarmArtisanType[] types = FarmArtisanType.values();
        for (int i = 0; i < Math.min(types.length, MACHINE_SLOTS.length); i++) {
            FarmArtisanType t = types[i];
            String req = t.usesFish()
                    ? ("任意季节鱼 ×" + t.inputCount())
                    : ("任意农场收获作物 ×" + t.inputCount());
            inv.setItem(MACHINE_SLOTS[i], icon(Material.PAPER,
                    "<" + t.colorHex() + "><b>" + t.machineName() + " → " + t.productName(),
                    t.machineModel(),
                    "<#aab8b0>" + t.description(),
                    " ",
                    "<#71877a>所需原料：<#ffd166>" + req,
                    "<#71877a>价值倍率：<#b8ffde>×" + String.format(Locale.ROOT, "%.2f", t.valueMultiplier()),
                    " ",
                    "<#b8ffde>左键加工 1 份 <#71877a>| <#ffd166>右键批量加工最多 8 份"));
        }

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场菜单", null));
        inv.setItem(SLOT_SELL, icon(Material.PAPER,
                "<#ffd166><b>前往农场出货箱",
                "mlc:crops/shipping_bin_icon",
                "<#aab8b0>出售刚刚加工好的果酱、果酒、熏鱼与花蜜"));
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
            return;
        }
        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            FarmMenu.open(player);
            return;
        }
        if (slot == SLOT_SELL) {
            FarmSellMenu.open(player);
            return;
        }
        FarmArtisanType[] types = FarmArtisanType.values();
        for (int i = 0; i < Math.min(types.length, MACHINE_SLOTS.length); i++) {
            if (slot == MACHINE_SLOTS[i]) {
                int maxBatches = event.getClick() == ClickType.RIGHT ? 8 : 1;
                processCrafting(player, types[i], maxBatches);
                return;
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static void processCrafting(Player player, FarmArtisanType type, int maxBatches) {
        int crafted = 0;
        for (int b = 0; b < maxBatches; b++) {
            if (!craftOnce(player, type)) {
                break;
            }
            crafted++;
        }
        if (crafted == 0) {
            String need = type.usesFish()
                    ? ("季节鱼 ×" + type.inputCount())
                    : ("同种农场收获作物 ×" + type.inputCount());
            player.sendMessage(line("<#ffb4a8>背包原料不足，需要至少 <#ffd166>" + need + "<#ffb4a8>。"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return;
        }
        Sound sound = switch (type) {
            case BERRY_JAM, WILD_HONEY -> Sound.BLOCK_BREWING_STAND_BREW;
            case ARTISAN_WINE -> Sound.ITEM_BOTTLE_FILL;
            case SMOKED_FISH -> Sound.BLOCK_SMOKER_SMOKE;
        };
        player.playSound(player.getLocation(), sound, 0.85f, 1.15f);
        player.sendMessage(line("<#b8ffde>手工作坊加工完成：获得 <" + type.colorHex() + "><b>"
                + type.productName() + " ×" + crafted + "</b><#aab8b0>（可投入 /farm sell 高价出售）！"));
    }

    private static boolean craftOnce(Player player, FarmArtisanType type) {
        PlayerInventory inv = player.getInventory();
        if (type.usesFish()) {
            SeasonalFishingService fishService = SeasonalFishingService.instance();
            if (fishService == null) {
                return false;
            }
            for (int i = 0; i < 36; i++) {
                ItemStack stack = inv.getItem(i);
                if (stack == null || stack.getType().isAir() || stack.getAmount() < type.inputCount()) {
                    continue;
                }
                String fishId = fishService.itemFactory().fishId(stack);
                if (fishId == null) {
                    continue;
                }
                SeasonalFishDefinition def = fishService.registry().get(fishId);
                if (def == null) {
                    continue;
                }
                double rawUnit = fishService.priceForItem(stack);
                if (rawUnit <= 0) {
                    rawUnit = def.basePrice();
                }
                consume(inv, i, stack, type.inputCount());
                double outVal = type.computeValue(rawUnit * type.inputCount(), def.id());
                giveOrDrop(player, createArtisanProduct(type, def.displayName(), outVal));
                return true;
            }
            return false;
        } else {
            CropService cropService = CropService.instance();
            if (cropService == null) {
                return false;
            }
            for (int i = 0; i < 36; i++) {
                ItemStack stack = inv.getItem(i);
                if (stack == null || stack.getType().isAir() || stack.getAmount() < type.inputCount()) {
                    continue;
                }
                String cropId = cropService.itemFactory().produceCropId(stack);
                if (cropId == null) {
                    continue;
                }
                CropDefinition def = cropService.registry().get(cropId);
                if (def == null) {
                    continue;
                }
                String q = cropService.itemFactory().produceQuality(stack);
                double qMult = switch (q) {
                    case "GOLD" -> 1.5;
                    case "SILVER" -> 1.25;
                    default -> 1.0;
                };
                double rawTotal = def.basePrice() * qMult * type.inputCount();
                consume(inv, i, stack, type.inputCount());
                double outVal = type.computeValue(rawTotal, def.id());
                giveOrDrop(player, createArtisanProduct(type, def.displayName(), outVal));
                return true;
            }
            return false;
        }
    }

    private static void consume(PlayerInventory inv, int slot, ItemStack stack, int amount) {
        int left = stack.getAmount() - amount;
        if (left <= 0) {
            inv.setItem(slot, null);
        } else {
            stack.setAmount(left);
            inv.setItem(slot, stack);
        }
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        var overflow = player.getInventory().addItem(item);
        overflow.values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
    }

    private static ItemStack icon(Material mat, String name, String modelKey, String... loreLines) {
        ItemStack item = ItemStack.of(mat, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line(name));
        if (modelKey != null && !modelKey.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(modelKey);
            if (key != null) {
                meta.setItemModel(key);
            }
        }
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) {
                lore.add(line(s));
            }
            meta.lore(lore);
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }
}
