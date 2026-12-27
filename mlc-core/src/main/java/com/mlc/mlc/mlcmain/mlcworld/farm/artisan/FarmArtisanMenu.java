package com.mlc.mlc.mlcmain.mlcworld.farm.artisan;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmSellMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmSupply;
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmShopMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmStructure.Kind;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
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
    private static final int SIZE = 54;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_SELL = 53;

    private static NamespacedKey typeKey;
    private static NamespacedKey valueKey;
    private static NamespacedKey sourceKey;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private Kind offer;
        private java.util.UUID viewer;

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
        if ("flour".equals(pdc.get(typeKey, PersistentDataType.STRING))) return "黄金面粉";
        String special = pdc.get(typeKey,PersistentDataType.STRING);
        if ("berry_jam".equals(special) || "qumi_fish".equals(special) || "ranch".equals(special))
            return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(item.getItemMeta().itemName() == null ? Component.text("农场出品") : item.getItemMeta().itemName());
        FarmArtisanType t = FarmArtisanType.fromId(pdc.get(typeKey, PersistentDataType.STRING));
        String src = pdc.get(sourceKey, PersistentDataType.STRING);
        String base = t != null ? t.productName() : "手工产物";
        return (src != null && !src.isBlank()) ? (src + "·" + base) : base;
    }

    public static ItemStack special(String id, String label, String model, double value) {
        ItemStack item=ItemStack.of(Material.PAPER);
        item.editMeta(meta -> {
            meta.itemName(line("<#ffd166>"+label));
            meta.setItemModel(NamespacedKey.fromString("mlc:crops/"+model));
            meta.getPersistentDataContainer().set(typeKey,PersistentDataType.STRING,id);
            meta.getPersistentDataContainer().set(valueKey,PersistentDataType.DOUBLE,value);
            meta.lore(List.of(line("<#aab8b0>可投入出货箱 · <#ffd166>"+value+COIN)));
        });
        return item;
    }

    public static ItemStack flour(double value) {
        ItemStack item = ItemStack.of(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line("<#ffd166>黄金面粉"));
        meta.setItemModel(NamespacedKey.fromString("mlc:crops/mill_flour"));
        meta.lore(List.of(line("<#aab8b0>风车石磨出品 · 可放入出货箱出售")));
        meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, "flour");
        meta.getPersistentDataContainer().set(valueKey, PersistentDataType.DOUBLE, value);
        item.setItemMeta(meta);
        return item;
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
                line("<#71877a>出货箱收购价：<#ffd166>" + String.format(Locale.ROOT, "%.1f", unitValue) + " <sprite:items:\"mlc:item/crystal_coin\">"),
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
        holder.viewer = player.getUniqueId();
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.VISIT.title(player, SIZE, "工坊与养殖"));
        holder.inventory = inv;
        refresh(player, inv);
        player.openInventory(inv);
    }

    private static final Kind[] OFFERS = {Kind.PRESERVES,Kind.KEG,Kind.SMOKER,Kind.APIARY,Kind.RACK,Kind.COMPOSTER,
            Kind.CHICKEN_COOP,Kind.DUCK_COOP,Kind.GOOSE_COOP,Kind.PIG_PEN};
    private static final int[] OFFER_SLOTS = {10,11,12,13,14,15,37,38,39,40};
    private static final int[] SUPPLY_SLOTS = {19,20,21,28,29,30,31,32};
    private static final String COIN = " <sprite:items:\"mlc:item/crystal_coin\">";

    private static void refresh(Player player, Inventory inv) {
        for (int i=0;i<OFFERS.length;i++) {
            Kind k=OFFERS[i];
            String help=k.housing() ? k.help : k.recipe.description();
            inv.setItem(OFFER_SLOTS[i],icon(Material.PAPER,"<#ffd166>"+k.label+"蓝图",k.icon(),
                    "<#d8e3dc>"+help,
                    k.housing() ? "<#aab8b0>有动物时不可拆除" : k==Kind.APIARY ? "<#b8ffde>3 株银星 · 6 株金星"
                            : "<#b8ffde>每份 "+k.productionSeconds()/60+" 分钟 · 离线继续",
                    "<#aab8b0>"+k.size()+" · <#ffd166>"+k.price+COIN,"<#b8ffde>左键查看购买确认"));
        }
        for (var supply:FarmSupply.SHOP) {
            inv.setItem(SUPPLY_SLOTS[supply.ordinal()],icon(Material.PAPER,"<#ffd166>"+supply.label,supply.model(),
                    "<#d8e3dc>"+supply.help, "<#ffd166>"+supply.price+COIN,
                    supply.animal() ? "<#b8ffde>左键购买 1 只" : "<#b8ffde>左键买 1 份 · 右键买 8 份"));
        }
        inv.setItem(34,icon(Material.PAPER,"<#ffd166>养殖说明","mlc:crops/farm_icon_codex",
                "<#d8e3dc>手持动物右键地面或对应圈舍，每地皮最多 24 只",
                "<#d8e3dc>饲料右键投喂，每个农场日消耗 1 份",
                "<#b8ffde>空手右键领取，潜行空手收回动物"));
        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场菜单", "mlc:crops/farm_icon_prev"));
        inv.setItem(SLOT_SELL, icon(Material.PAPER,"<#ffd166>前往出货箱","mlc:crops/shipping_bin_icon"));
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
        boolean right = event.getClick()==ClickType.RIGHT;
        if (!player.getUniqueId().equals(holder.viewer) || (!right && event.getClick()!=ClickType.LEFT)) return;
        int slot = event.getRawSlot();
        Bukkit.getScheduler().runTask(Mlc.instance, () -> {
            if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != holder
                    || !FarmCommand.canOpen(player)) return;
            if (holder.offer == null) {
                for (var supply : FarmSupply.SHOP) if (slot==SUPPLY_SLOTS[supply.ordinal()]) {
                    if (!right || !supply.animal()) FarmShopMenu.buySupply(player,supply,right ? 8 : 1);
                    return;
                }
            }
            if (right) return;
            if (holder.offer != null) {
                if (slot == 11) open(player);
                if (slot == 15) {
                    player.closeInventory();
                    FarmShopMenu.buyBlueprint(player, holder.offer);
                }
                return;
            }
            if (slot == SLOT_BACK) FarmMenu.open(player);
            else if (slot == SLOT_SELL) FarmSellMenu.open(player);
            else for (int i = 0; i < OFFER_SLOTS.length; i++) {
                if (slot == OFFER_SLOTS[i]) {
                    confirm(player, OFFERS[i]);
                    return;
                }
            }
        });
    }

    private static void confirm(Player player, Kind machine) {
        Holder holder = new Holder();
        holder.offer = machine;
        holder.viewer = player.getUniqueId();
        Inventory inv = Bukkit.createInventory(holder, 27, FarmMenuSkin.STRUCTURE.title(player, 27, "购买机器蓝图"));
        holder.inventory = inv;
        inv.setItem(11, icon(Material.ARROW, "<#b8ffde>取消并返回工坊", null));
        inv.setItem(13, icon(Material.PAPER, "<#ffd166>" + machine.label + "蓝图", machine.icon(),
                "<#d8e3dc>尺寸 " + machine.size(), "<#aab8b0>持蓝图右键地基中心建造"));
        inv.setItem(15, icon(Material.PAPER, "<#ffd166>确认购买 · " + machine.price + " <sprite:items:\"mlc:item/crystal_coin\">",
                "mlc:crops/farm_icon_purse", "<#aab8b0>购买一张" + machine.label + "蓝图"));
        player.openInventory(inv);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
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
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }
}
