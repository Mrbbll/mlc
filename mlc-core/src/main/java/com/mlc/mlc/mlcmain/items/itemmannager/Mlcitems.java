package com.mlc.mlc.mlcmain.items.itemmannager;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DamageResistant;
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import com.mlc.mlc.mlcmain.fish.FishBait;
import com.mlc.mlc.mlcmain.fish.FishItemFactory;
import com.mlc.mlc.mlcmain.fish.FishTreasureConfig;
import com.mlc.mlc.mlcmain.items.itemfunc.magnet.ItemMagnetManager;
import com.mlc.mlc.totalassault.reforge.ReforgeData;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.FoodComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.Mlc.miniMessage;
import static io.papermc.paper.registry.keys.AttributeKeys.ARMOR;

public class Mlcitems {
    public static ItemStack backpack;
    public static ItemStack healfood;
    public static ItemStack elytraitem;
    public static ItemStack money_nugget;
    public static ItemStack money_ingot;
    public static ItemStack money_stack;
    public static ItemStack money_stack_x1;
    public static ItemStack money_stack_x2;
    public static ItemStack money_stack_x3;
    public static ItemStack money_stack_x4;
    public static ItemStack money_stack_x5;
    public static ItemStack money_gem;
    public static ItemStack money_coin;
    public static ItemStack crate;
    public static ItemStack balloon;
    public static ItemStack enchantUpgradeRune;
    public static ItemStack enchantProtectionRune;
    public static ItemStack enchantRepairRune;
    public static ItemStack enchantStabilityRune;
    public static ItemStack brokenEnchantmentItem;
    public static ItemStack redCore;
    public static ItemStack yellowCore;
    public static ItemStack blueCore;
    public static ItemStack purpleCore;
    public static ItemStack superHopper;
    public static ItemStack itemMagnet;
    public static ItemStack goldenFeast;
    public static ItemStack fishBaitSwift;
    public static ItemStack fishBaitRare;
    public static ItemStack fishBaitWeather;
    public static ItemStack fishBaitTreasure;
    public static ItemStack fishBaitHeatproof;
    public static ItemStack netheriteFishingRod;
    public static ItemStack netheriteShield;
    public static ItemStack taReforgeStone;
    public static ItemStack fishTreasureChest;
    public static Map<Integer,ItemStack> itemsmap;

    public static void init(){
        itemsmap = new HashMap<>();

        //初始化背包
        backpack = ItemStack.of(Material.SHULKER_BOX);
        ItemMeta itemMeta = backpack.getItemMeta();
        itemMeta.setItemModel(NamespacedKey.fromString("mlc:mlc_backpack"));
        itemMeta.itemName(Component.text("背包"));
        List<Component> lorelist = new ArrayList<>();
        lorelist.add(miniMessage.deserialize("<!i>请不要存储贵重物品，建议存储建筑材料").color(TextColor.color(0x7CFF4D)));
        lorelist.add(miniMessage.deserialize("<!i>可能有丢失风险").color(TextColor.color(0x7CFF4D)));
        itemMeta.lore(lorelist);
        itemMeta.getPersistentDataContainer().set(
                new NamespacedKey(instance, "backpack_id"),
                PersistentDataType.BYTE,
                (byte) 1
        );
        itemMeta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        backpack.setItemMeta(itemMeta);

        //初始化 heal food
        healfood = ItemStack.of(Material.MUSHROOM_STEW);
        ItemMeta itemMeta_1 = healfood.getItemMeta();
        itemMeta_1.setItemModel(NamespacedKey.fromString("mlc:mlc_healfood"));
        itemMeta_1.itemName(Component.text("回复汤"));
        FoodComponent foodComponent = itemMeta_1.getFood();

        foodComponent.setCanAlwaysEat(true);
        foodComponent.setSaturation(10.0f);
        foodComponent.setNutrition(10);

        itemMeta_1.setUseRemainder(ItemStack.of(Material.BOWL));
        itemMeta_1.setFood(foodComponent);
        itemMeta_1.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        healfood.setItemMeta(itemMeta_1);

        //初始化装甲鞘翅
        elytraitem = ItemStack.of(Material.ELYTRA);
        ItemMeta itemMeta_2 = elytraitem.getItemMeta();
        itemMeta_2.itemName(Component.text("装甲鞘翅"));
        itemMeta_2.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        AttributeModifier attributeModifier = new AttributeModifier(new NamespacedKey(instance,"elytra"),6, AttributeModifier.Operation.ADD_NUMBER);
        Attribute attribute = RegistryAccess.registryAccess().getRegistry(RegistryKey.ATTRIBUTE).get(ARMOR);
        assert attribute != null;
        itemMeta_2.addAttributeModifier(attribute,attributeModifier);
        itemMeta_2.setItemModel(NamespacedKey.fromString("mlc:elytra"));
        elytraitem.setItemMeta(itemMeta_2);

        //初始化货币
        money_nugget = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_3 = money_nugget.getItemMeta();
        itemMeta_3.itemName(Component.text("水晶碎片"));
        itemMeta_3.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_3.setItemModel(NamespacedKey.fromString("mlc:crystal_nugget"));
        money_nugget.setItemMeta(itemMeta_3);

        money_ingot = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_4 = money_ingot.getItemMeta();
        itemMeta_4.itemName(Component.text("水晶碎块"));
        itemMeta_4.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_4.setItemModel(NamespacedKey.fromString("mlc:crystal_ingot"));
        money_ingot.setItemMeta(itemMeta_4);

        money_stack = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_5 = money_ingot.getItemMeta();
        itemMeta_5.itemName(Component.text("水晶块"));
        itemMeta_5.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_5.setItemModel(NamespacedKey.fromString("mlc:crystal_stack"));
        money_stack.setItemMeta(itemMeta_5);

        money_stack_x1 = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_6 = money_stack_x1.getItemMeta();
        itemMeta_6.itemName(Component.text("水晶块x1"));
        itemMeta_6.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_6.setItemModel(NamespacedKey.fromString("mlc:crystal_stack_x1"));
        money_stack_x1.setItemMeta(itemMeta_6);

        money_stack_x2 = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_7 = money_stack_x2.getItemMeta();
        itemMeta_7.itemName(Component.text("水晶块x2"));
        itemMeta_7.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_7.setItemModel(NamespacedKey.fromString("mlc:crystal_stack_x2"));
        money_stack_x2.setItemMeta(itemMeta_7);

        money_stack_x3 = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_8 = money_stack_x3.getItemMeta();
        itemMeta_8.itemName(Component.text("水晶块x3"));
        itemMeta_8.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_8.setItemModel(NamespacedKey.fromString("mlc:crystal_stack_x3"));
        money_stack_x3.setItemMeta(itemMeta_8);

        money_stack_x4 = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_9 = money_stack_x4.getItemMeta();
        itemMeta_9.itemName(Component.text("水晶块x4"));
        itemMeta_9.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_9.setItemModel(NamespacedKey.fromString("mlc:crystal_stack_x4"));
        money_stack_x4.setItemMeta(itemMeta_9);

        money_stack_x5 = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_10 = money_stack_x5.getItemMeta();
        itemMeta_10.itemName(Component.text("水晶块x5"));
        itemMeta_10.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_10.setItemModel(NamespacedKey.fromString("mlc:crystal_stack_x5"));
        money_stack_x5.setItemMeta(itemMeta_10);

        money_gem = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_11 = money_gem.getItemMeta();
        itemMeta_11.itemName(Component.text("水晶石"));
        itemMeta_11.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_11.setItemModel(NamespacedKey.fromString("mlc:crystal_gem"));
        money_gem.setItemMeta(itemMeta_11);

        money_coin = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_12 = money_coin.getItemMeta();
        itemMeta_12.itemName(Component.text("水晶币"));
        itemMeta_12.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_12.setItemModel(NamespacedKey.fromString("mlc:crystal_coin"));
        money_coin.setItemMeta(itemMeta_12);

        crate = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_13 = crate.getItemMeta();
        itemMeta_13.itemName(Component.text("抽奖箱子"));
        itemMeta_13.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_13.setItemModel(NamespacedKey.fromString("mlc:crate"));
        itemMeta_13.setMaxStackSize(1);
        List<Component> crateLorelist = new ArrayList<>();
        crateLorelist.add(miniMessage.deserialize("<!i>手上右键打开").color(TextColor.color(0x7CFF4D)));
        itemMeta_13.lore(crateLorelist);
        crate.setItemMeta(itemMeta_13);

        balloon = ItemStack.of(Material.SHULKER_BOX);
        ItemMeta itemMeta_14 = balloon.getItemMeta();
        itemMeta_14.itemName(miniMessage.deserialize("<b><#ffbe19>热气球束"));
        itemMeta_14.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMeta_14.setItemModel(NamespacedKey.fromString("mlc:balloon"));
        itemMeta_14.setMaxStackSize(1);
        List<Component> balloonLorelist = new ArrayList<>();
        balloonLorelist.add(miniMessage.deserialize("<!i><#b3ff6b>右键打开添加燃料"));
        balloonLorelist.add(miniMessage.deserialize("<!i><#b3ff6b>在主手或者副手启用飞行"));
        itemMeta_14.lore(balloonLorelist);
        balloon.setItemMeta(itemMeta_14);

        // 使用青金石作为符文本体，使其可以放入原版附魔台的材料槽。
        enchantUpgradeRune = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_15 = enchantUpgradeRune.getItemMeta();
        itemMeta_15.itemName(miniMessage.deserialize("<#f24227>附魔升级符文"));
        itemMeta_15.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>放入附魔升级界面的符文槽"),
                miniMessage.deserialize("<!i><#aab8b0>尝试提升装备的魔咒等级时消耗")
        ));
        itemMeta_15.setItemModel(NamespacedKey.fromString("mlc:runes/upgraderune"));
        itemMeta_15.getPersistentDataContainer().set(new NamespacedKey(instance, "enchant_upgrade_item"),
                PersistentDataType.STRING, "upgrade_rune");
        enchantUpgradeRune.setItemMeta(itemMeta_15);

        enchantProtectionRune = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta itemMeta_16 = enchantProtectionRune.getItemMeta();
        itemMeta_16.itemName(miniMessage.deserialize("<#13c9f2>附魔保护符文"));
        itemMeta_16.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>放入附魔升级界面的符文槽"),
                miniMessage.deserialize("<!i><#aab8b0>升级失败时消耗，防止装备破损")
        ));
        itemMeta_16.setItemModel(NamespacedKey.fromString("mlc:runes/protectionrune"));
        itemMeta_16.getPersistentDataContainer().set(new NamespacedKey(instance, "enchant_upgrade_item"),
                PersistentDataType.STRING, "protection_rune");
        enchantProtectionRune.setItemMeta(itemMeta_16);

        enchantRepairRune = ItemStack.of(Material.PRISMARINE_CRYSTALS);
        ItemMeta itemMeta_17 = enchantRepairRune.getItemMeta();
        itemMeta_17.itemName(miniMessage.deserialize("<#2ef218>装备修复符文"));
        itemMeta_17.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>在附魔升级界面放入破损装备和此符文"),
                miniMessage.deserialize("<!i><#aab8b0>点击铁砧可消耗符文，提前修复装备")
        ));
        itemMeta_17.setItemModel(NamespacedKey.fromString("mlc:runes/repairrune"));
        itemMeta_17.getPersistentDataContainer().set(new NamespacedKey(instance, "enchant_upgrade_item"),
                PersistentDataType.STRING, "repair_rune");
        enchantRepairRune.setItemMeta(itemMeta_17);

        enchantStabilityRune = ItemStack.of(Material.AMETHYST_SHARD);
        ItemMeta itemMeta_18 = enchantStabilityRune.getItemMeta();
        itemMeta_18.itemName(miniMessage.deserialize("<#e933f2>稳定符文"));
        itemMeta_18.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>放入附魔升级界面的符文槽"),
                miniMessage.deserialize("<!i><#aab8b0>触发负面魔咒时消耗，阻止装备获得该魔咒")
        ));
        itemMeta_18.setItemModel(NamespacedKey.fromString("mlc:runes/stabilityrune"));
        itemMeta_18.getPersistentDataContainer().set(new NamespacedKey(instance, "enchant_upgrade_item"),
                PersistentDataType.STRING, "stability_rune");
        enchantStabilityRune.setItemMeta(itemMeta_18);

        brokenEnchantmentItem = ItemStack.of(Material.PAPER);
        ItemMeta itemMeta_19 = brokenEnchantmentItem.getItemMeta();
        itemMeta_19.itemName(miniMessage.deserialize("<#8a8689>破损装备"));
        itemMeta_19.setItemModel(NamespacedKey.fromString("mlc:runes/brokenitem"));
        itemMeta_19.getPersistentDataContainer().set(new NamespacedKey(instance, "enchant_upgrade_item"),
                PersistentDataType.STRING, "broken_item");
        itemMeta_19.setMaxStackSize(1);
        brokenEnchantmentItem.setItemMeta(itemMeta_19);

        redCore = createAttributeCore("RED", "<#ff595e>赤红核心", "mlc:cores/red_core", "mlc:red", "爆发", "轻装甲");
        yellowCore = createAttributeCore("YELLOW", "<#ffd166>耀金核心", "mlc:cores/yellow_core", "mlc:yellow", "贯穿", "重装甲");
        blueCore = createAttributeCore("BLUE", "<#4cc9f0>蔚蓝核心", "mlc:cores/blue_core", "mlc:blue", "神秘", "特殊装甲");
        purpleCore = createAttributeCore("PURPLE", "<#c77dff>霓紫核心", "mlc:cores/purple_core", "mlc:purple", "振动", "弹力装甲");

        superHopper = ItemStack.of(Material.HOPPER);
        ItemMeta superHopperMeta = superHopper.getItemMeta();
        superHopperMeta.itemName(miniMessage.deserialize("<b><#6ee7ff>超级漏斗"));
        superHopperMeta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        superHopperMeta.setEnchantmentGlintOverride(true);
        superHopperMeta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>自动吸收范围内掉落物，大幅减少地面实体卡顿"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>优先存入指向的容器，容器满后存入漏斗自身"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>支持满盒瞬时打包潜影盒 · 默认开启溢出销毁"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>收集范围：支持切换 <#ffd166>3×3 / 5×5 / 9×9 <#d8e3dc>区域及相对偏移量"),
                miniMessage.deserialize("<!i><#ffd166>» 潜行 + 右键打开过滤、打包与范围配置")
        ));
        superHopperMeta.getPersistentDataContainer().set(
                new NamespacedKey(instance, "super_hopper"),
                PersistentDataType.BYTE,
                (byte) 1
        );
        superHopper.setItemMeta(superHopperMeta);

        itemMagnet = ItemStack.of(Material.COMPASS);
        ItemMeta itemMagnetMeta = itemMagnet.getItemMeta();
        itemMagnetMeta.itemName(miniMessage.deserialize("<b><#6ee7ff>物品磁铁"));
        itemMagnetMeta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        itemMagnetMeta.setMaxStackSize(1);
        ItemMagnetManager.applyState(itemMagnetMeta, false);
        itemMagnet.setItemMeta(itemMagnetMeta);

        goldenFeast = ItemStack.of(Material.GOLDEN_APPLE);
        ItemMeta goldenFeastMeta = goldenFeast.getItemMeta();
        goldenFeastMeta.itemName(miniMessage.deserialize("<b><#ffd166>黄金什锦果"));
        goldenFeastMeta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        FoodComponent goldenFeastFood = goldenFeastMeta.getFood();
        goldenFeastFood.setNutrition(12);
        goldenFeastFood.setSaturation(20.0f);
        goldenFeastFood.setCanAlwaysEat(true);
        goldenFeastMeta.setFood(goldenFeastFood);
        goldenFeastMeta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>由金胡萝卜、闪烁的西瓜片与金苹果融合而成"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>回复 <#ffd166>12 <#d8e3dc>点饥饿值与极高饱和度"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>保留金苹果的全部增益效果，满饥饿时亦可食用")
        ));
        goldenFeastMeta.getPersistentDataContainer().set(
                new NamespacedKey(instance, "golden_feast"),
                PersistentDataType.BYTE,
                (byte) 1
        );
        goldenFeast.setItemMeta(goldenFeastMeta);

        fishBaitSwift = FishBait.SWIFT.createItem(1);
        fishBaitRare = FishBait.RARE.createItem(1);
        fishBaitWeather = FishBait.WEATHER.createItem(1);
        fishBaitTreasure = FishBait.TREASURE.createItem(1);
        fishBaitHeatproof = FishBait.HEATPROOF.createItem(1);
        netheriteFishingRod = FishItemFactory.createNetheriteRod();
        netheriteShield = ItemStack.of(Material.SHIELD);
        ItemMeta shieldMeta = netheriteShield.getItemMeta();
        shieldMeta.itemName(miniMessage.deserialize("<b><#ff7b39>下界合金盾牌"));
        shieldMeta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        shieldMeta.lore(List.of(
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>耐久上限为普通盾牌的两倍"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>掉落后不会被火焰或熔岩烧毁")
        ));
        shieldMeta.getPersistentDataContainer().set(
                new NamespacedKey(instance, "netherite_shield"), PersistentDataType.BYTE, (byte) 1);
        netheriteShield.setItemMeta(shieldMeta);
        netheriteShield.setData(DataComponentTypes.MAX_DAMAGE, 672);
        var fireDamageTypes = RegistryAccess.registryAccess()
                .getRegistry(RegistryKey.DAMAGE_TYPE)
                .getTag(DamageTypeTagKeys.IS_FIRE);
        netheriteShield.setData(DataComponentTypes.DAMAGE_RESISTANT, DamageResistant.damageResistant(fireDamageTypes));
        fishTreasureChest = FishTreasureConfig.createTreasureChest(1);

        itemsmap.put(1,backpack);
        itemsmap.put(2,healfood);
        itemsmap.put(3,elytraitem);
        itemsmap.put(4,money_nugget);
        itemsmap.put(5,money_ingot);
        itemsmap.put(6,money_stack);
        itemsmap.put(7,money_stack_x1);
        itemsmap.put(8,money_stack_x2);
        itemsmap.put(9,money_stack_x3);
        itemsmap.put(10,money_stack_x4);
        itemsmap.put(11,money_stack_x5);
        itemsmap.put(12,money_gem);
        itemsmap.put(13,money_coin);
        itemsmap.put(14,crate);
        itemsmap.put(15,balloon);
        itemsmap.put(16,enchantUpgradeRune);
        itemsmap.put(17,enchantProtectionRune);
        itemsmap.put(18,brokenEnchantmentItem);
        itemsmap.put(19,enchantRepairRune);
        itemsmap.put(20,enchantStabilityRune);
        itemsmap.put(21,redCore);
        itemsmap.put(22,yellowCore);
        itemsmap.put(23,blueCore);
        itemsmap.put(24,purpleCore);
        itemsmap.put(25,superHopper);
        itemsmap.put(26,itemMagnet);
        itemsmap.put(27,goldenFeast);
        itemsmap.put(28,fishBaitSwift);
        itemsmap.put(29,fishBaitRare);
        itemsmap.put(30,fishBaitWeather);
        itemsmap.put(31,fishBaitTreasure);
        itemsmap.put(32,fishTreasureChest);
        itemsmap.put(33,fishBaitHeatproof);
        itemsmap.put(34,netheriteFishingRod);
        itemsmap.put(35,netheriteShield);

        taReforgeStone = createReforgeStone();
        itemsmap.put(36, taReforgeStone);
    }

    private static ItemStack createReforgeStone() {
        ItemStack stone = ItemStack.of(Material.AMETHYST_SHARD);
        ItemMeta meta = stone.getItemMeta();
        meta.itemName(miniMessage.deserialize("<#ff9f43>熔岩洗练石"));
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>在下方放有岩浆块的铁砧（熔岩锻砧）中使用"),
                miniMessage.deserialize("<!i><#aab8b0>为武器或防具重塑总力战词条"),
                miniMessage.deserialize("<!i><#71877a>重复洗练会覆盖旧词条，保留属性核心与附魔")
        ));
        meta.getPersistentDataContainer().set(ReforgeData.stoneKey(instance), PersistentDataType.BYTE, (byte) 1);
        stone.setItemMeta(meta);
        return stone;
    }

    private static ItemStack createAttributeCore(String coreId, String displayName, String modelKey,
                                                 String tooltipStyle, String attackName, String defenseName) {
        ItemStack core = ItemStack.of(Material.ECHO_SHARD);
        ItemMeta meta = core.getItemMeta();
        meta.itemName(miniMessage.deserialize(displayName));
        meta.setTooltipStyle(NamespacedKey.fromString(tooltipStyle));
        meta.setItemModel(NamespacedKey.fromString(modelKey));
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>在铁砧中与装备合成，赋予总力战属性："),
                miniMessage.deserialize("<!i><#aab8b0>· 武器：<#ffffff>" + attackName + "攻击"),
                miniMessage.deserialize("<!i><#aab8b0>· 头盔：<#ffffff>" + defenseName),
                miniMessage.deserialize("<!i><#ffb4a8>刻印后永久锁定，不可覆盖已有属性")
        ));
        meta.getPersistentDataContainer().set(
                new NamespacedKey(instance, "attribute_core"),
                PersistentDataType.STRING,
                coreId
        );
        core.setItemMeta(meta);
        return core;
    }
}
