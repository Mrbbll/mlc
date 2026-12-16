package com.mlc.mlc.mlcmain.menu;

import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.dialog.ExperienceMode;
import net.kyori.adventure.text.Component;
import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.mlc.mlc.Mlc.*;

public class Mlcmenu {
    private static Inventory menuinv;

    private static final class MenuHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static boolean isMenu(Inventory inventory) {
        return inventory.getHolder() instanceof MenuHolder;
    }

    // 菜单物品槽位
    public static final int SLOT_HEAD = 0;
    public static final int SLOT_LOBBY = 4;
    public static final int SLOT_WEBSITE = 8;
    public static final int SLOT_TPA = 11;
    public static final int SLOT_RTP = 12;
    public static final int SLOT_MONEY = 20;
    public static final int SLOT_SHOP = 21;
    public static final int SLOT_BUYBACK = 22;
    public static final int SLOT_BOT = 29;
    public static final int SLOT_RECIPE = 30;
    public static final int SLOT_CHAT_FORMAT = 31;
    public static final int SLOT_ITEMSHOW = 32;
    public static final int SLOT_TOTAL_ASSAULT = 38;
    public static final int SLOT_FISH_MARKET = 39;
    public static final int SLOT_COSMETICS = 40;
    public static final int SLOT_MAIL = 45;
    public static final int SLOT_ITEMS = 53;

    // 超链接URL
    public static final String WEBSITE_URL = "https://mrbbll.github.io/mlcweb/#/";
    private static final String MENU_TITLE = "<!shadow><font:mlc:menu><white>\uE000\uE001</white></font>";

    public static void open(Player player) {
        boolean technical = ExperienceMode.get(player.getUniqueId()) == ExperienceMode.TECHNICAL;
        MenuHolder holder = new MenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, menuinv.getSize(),
                miniMessage.deserialize(technical ? "<#246451>快捷菜单 · 纯生电" : MENU_TITLE));
        holder.inventory = inventory;
        for (int slot = 0; slot < menuinv.getSize(); slot++) {
            if (technical && !technicalSlot(slot)) continue;
            ItemStack item = menuinv.getItem(slot);
            if (item != null) inventory.setItem(slot, item.clone());
        }


        if (technical) {
            inventory.setItem(SLOT_HEAD, createSkullItem("<!i><#b8ffde>" + player.getName(),
                    player.getUniqueId().toString(), "mlc:icon/player_head",
                    "<!i><#ffd166>纯生电 · 精简菜单", "<!i><#aab8b0>重新登录可切换体验"));
        } else inventory.setItem(SLOT_HEAD,createSkullItem(
                "<!i><#b8ffde>" + player.getName(),
                player.getUniqueId().toString(),
                "mlc:icon/player_head",
                "<!i><!shadow><white><sprite:items:\"mlc:item/crystal_coin\"> "+Moneyfilemanager.getPlayerMoney(player.getUniqueId())
        ));
        player.openInventory(inventory);
    }

    private static boolean technicalSlot(int slot) {
        return switch (slot) {
            case SLOT_HEAD, SLOT_LOBBY, SLOT_WEBSITE, SLOT_TPA, SLOT_RTP, SLOT_MAIL,
                    SLOT_ITEMSHOW, SLOT_RECIPE, SLOT_BOT -> true;
            default -> false;
        };
    }

    public static void initmenuinv() {
        menuinv = Bukkit.createInventory(null, 9 * 6,
                miniMessage.deserialize(MENU_TITLE));

        // 清空所有槽位
        for (int i = 0; i < 9 * 6; i++) {
            menuinv.setItem(i, ItemStack.of(Material.AIR));
        }


        // 功能物品
        menuinv.setItem(SLOT_RTP, createMenuItem(
                Material.COMPASS,
                "<!i><#ffaa00>随机传送 ",
                null,
                "<!i><#aaaaaa>随机传送到世界某处",
                "<!i><#ffff55>» 点击执行 <#ffffff>/rtp"));

        menuinv.setItem(SLOT_TPA, createMenuItem(
                Material.ENDER_PEARL,
                "<!i><#ffaa00>传送请求 ",
                null,
                "<!i><#aaaaaa>向其他玩家发送传送请求",
                "<!i><#ffff55>» 点击执行 <#ffffff>/tpa"));


        menuinv.setItem(SLOT_MONEY, createMenuItem(
                Material.GOLD_INGOT,
                "<!i><#ffaa00>钱包",
                "mlc:crystal_gem",
                "<!i><#aaaaaa>存入或取出水晶币",
                "<!i><#ffff55>» 点击打开钱包"));

        menuinv.setItem(SLOT_MAIL, createMenuItem(
                Material.BOOK,
                "<!i><#ffaa00>邮箱 ",
                null,
                "<!i><#aaaaaa>打开你的邮箱",
                "<!i><#ffff55>» 点击执行 <#ffffff>/mail"));

        menuinv.setItem(SLOT_WEBSITE, createMenuItem(
                Material.MAP,
                "<!i><#ffaa00>网页地图 & 在线文档",
                null,
                "<!i><#aaaaaa>打开 MLC 官网（含网页地图、在线文档等）",
                "<!i><#ffff55>» 点击在聊天栏打开超链接"));

        menuinv.setItem(SLOT_ITEMSHOW, createMenuItem(
                Material.NAME_TAG,
                "<!i><#ffaa00>展示物品",
                null,
                "<!i><#aaaaaa>在聊天中展示手中的物品",
                "<!i><#ffff55>» 点击执行 <#ffffff>/item"));

        menuinv.setItem(SLOT_LOBBY,createMenuItem(
                Material.BEACON,
                "<!i><#ffaa00>返回大厅",
                null,
                "<!i><#ffff55>» 点击返回大厅传送中枢"
        ));

        menuinv.setItem(SLOT_RECIPE, createMenuItem(
                Material.CRAFTING_TABLE,
                "<!i><#ffaa00>配方查询",
                null,
                "<!i><#aaaaaa>查询物品的配方和用途",
                "<!i><#ffff55>» 点击打开配方查询器"));

        menuinv.setItem(SLOT_SHOP,createMenuItem(
                Material.ECHO_SHARD,
                "<!i><#ffaa00>建材商店",
                "mlc:crystal_coin",
                "<!i><#ffff55>» 点击打开建材商店"
        ));
        menuinv.setItem(SLOT_BUYBACK, createMenuItem(
                Material.HOPPER, "<!i><#ffaa00>收购商店", null,
                "<!i><#aaaaaa>出售物品，超过每日额度后按低价收购",
                "<!i><#ffff55>» 点击打开收购商店"));
        menuinv.setItem(SLOT_ITEMS,createMenuItem(
                Material.ECHO_SHARD,
                "<!i><#ffaa00>特殊物品",
                "mlc:balloon",
                "<!i><#ffff55>» 点击打开特殊物品配方表"
        ));

        menuinv.setItem(SLOT_CHAT_FORMAT, createMenuItem(
                Material.AMETHYST_SHARD,
                "<!i><#d8b9ff>聊天特效",
                null,
                "<!i><#aaaaaa>设置名字和聊天正文的动态特效",
                "<!i><#b8ffde>» 点击打开特效选择"));

        menuinv.setItem(SLOT_TOTAL_ASSAULT, createMenuItem(
                Material.DIAMOND_SWORD,
                "<!i><#ffaa00>总力战",
                null,
                "<!i><#aaaaaa>挑战 Boss 并查看成绩",
                "<!i><#ffff55>» 点击打开总力战"));

        menuinv.setItem(SLOT_BOT, createMenuItem(Material.PLAYER_HEAD, "<!i><#b8ffde>假人管理", null,
                "<!i><#aab8b0>在脚下生成挂机假人，查看或移除已有假人。",
                "<!i><#ffd166>» 点击打开"));

        menuinv.setItem(SLOT_FISH_MARKET, createMenuItem(
                Material.TROPICAL_FISH,
                "<!i><#6ee7ff>渔市中心",
                null,
                "<!i><#aaaaaa>出售鱼获、查看钓鱼图鉴与全服纪录、购买鱼饵",
                "<!i><#ffff55>» 点击打开渔市中心"));

        menuinv.setItem(SLOT_COSMETICS, createMenuItem(
                Material.ARMOR_STAND,
                "<!i><#ff9ef5>时装中心",
                null,
                "<!i><#aaaaaa>穿戴与定制背饰、光环和脚步特效",
                "<!i><#ffff55>» 点击打开时装中心"));
    }

    /**
     * 创建菜单物品
     * @param material 物品材质
     * @param name 显示名称
     * @param lore 物品描述
     * @return 创建好的 ItemStack
     */
    public static ItemStack createMenuItem(Material material, String name, String model_space ,String... lore) {
        ItemStack item = ItemStack.of(material);
        ItemMeta meta = item.getItemMeta();
        if(model_space!=null){
            meta.setItemModel(NamespacedKey.fromString(model_space));
        }
        // 使用 MiniMessage RGB 颜色标签转换为 Adventure Component
        meta.displayName(formatMiniMessage(name));

        if (lore != null && lore.length > 0) {
            List<Component> loreList = new ArrayList<>();
            for (String line : lore) {
                if (!line.isEmpty()) {
                    loreList.add(formatMiniMessage(line));
                }
            }
            meta.lore(loreList);
        }

        item.setItemMeta(meta);
        return item;
    }

    /**
     * 将 MiniMessage 格式的字符串转换为 Adventure Component，支持 <#RRGGBB> 颜色标签
     */
    private static Component formatMiniMessage(String text) {
        return miniMessage.deserialize(text);
    }

    /**
     * 创建自定义头颅物品
     * @param name 显示名称 (MiniMessage 格式，支持 <#RRGGBB> 颜色标签)
     * @param uuid 材质哈希 (http://textures.minecraft.net/texture/ 后面的部分)
     * @param modelSpace 自定义物品模型命名空间 (可为null)
     * @param lore 物品描述
     * @return 创建好的头颅 ItemStack
     */
    public static ItemStack createSkullItem(String name, String uuid, String modelSpace, String... lore) {
        ItemStack head = ItemStack.of(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        // 设置自定义皮肤材质
        if (uuid != null && !uuid.isEmpty()) {
            OfflinePlayer offlinePlayer = instance.getServer().getOfflinePlayer(UUID.fromString(uuid));
            meta.setOwningPlayer(offlinePlayer);
        }

        // 设置自定义物品模型
        if (modelSpace != null) {
            meta.setItemModel(NamespacedKey.fromString(modelSpace));
        }

        meta.displayName(formatMiniMessage(name));

        if (lore != null && lore.length > 0) {
            List<Component> loreList = new ArrayList<>();
            for (String line : lore) {
                if (!line.isEmpty()) {
                    loreList.add(formatMiniMessage(line));
                }
            }
            meta.lore(loreList);
        }
        head.setItemMeta(meta);
        return head;
    }


}

