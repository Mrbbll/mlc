package com.mlc.mlc;

import com.mlc.mlc.mlcmain.anvilcost.Anvilcost;
import com.mlc.mlc.mlcmain.backpack.listener.BackpackDyeListener;
import com.mlc.mlc.mlcmain.backpack.listener.Backpacklistener;
import com.mlc.mlc.mlcmain.chat.commands.Item;
import com.mlc.mlc.mlcmain.chat.listener.Chatlistener;
import com.mlc.mlc.mlcmain.damageindicator.DamageIndicatorService;
import com.mlc.mlc.mlcmain.enchantments.listener.Villanplus;
import com.mlc.mlc.mlcmain.fastxporb.xporb;
import com.mlc.mlc.mlcmain.fish.FishDatabase;
import com.mlc.mlc.mlcmain.fish.FishMarketMenu;
import com.mlc.mlc.mlcmain.fish.FishingEffects;
import com.mlc.mlc.mlcmain.fish.FishingService;
import com.mlc.mlc.mlcmain.fish.listener.FishingListener;
import com.mlc.mlc.mlcmain.items.itemfunc.create.crates.listener.Opencreates;
import com.mlc.mlc.mlcmain.items.itemfunc.magnet.ItemMagnetManager;
import com.mlc.mlc.mlcmain.items.itemfunc.superhopper.SuperHopperManager;
import com.mlc.mlc.mlcmain.dialog.Listener.ServerJoinListener;
import com.mlc.mlc.mlcmain.dialog.Listener.SpawnEggListener;
import com.mlc.mlc.mlcmain.dropmoney.DropmoneyListener;
import com.mlc.mlc.mlcmain.enchantments.listener.EnchantRestricter;
import com.mlc.mlc.mlcmain.enchantments.enchantupgrade.EnchantUpgradeMenu;
import com.mlc.mlc.mlcmain.enchantments.moreenchants.VeinMine;
import com.mlc.mlc.mlcmain.enchantments.moreenchants.NegativeEnchantments;
import com.mlc.mlc.mlcmain.ess.listener.Tplistener;
import com.mlc.mlc.mlcmain.ess.command.*;
import com.mlc.mlc.mlcmain.hook.economy.commands.money;
import com.mlc.mlc.mlcmain.hook.placeholderapi.Mlceco;
import com.mlc.mlc.mlcmain.items.itemmannager.Cratesitems;
import com.mlc.mlc.mlcmain.items.itemmannager.Fesitems;
import com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems;
import com.mlc.mlc.mlcmain.items.recipes.*;
import com.mlc.mlc.mlcmain.Joinlistener.*;

import com.mlc.mlc.mlcmain.lobby.LobbyWorld;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldCommand;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmProtectionListener;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmSellMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmShopMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropListener;
import com.mlc.mlc.mlcmain.mail.command.MailCommand;
import com.mlc.mlc.mlcmain.mail.listener.Maillistener;
import com.mlc.mlc.mlcmain.mail.MailService;
import com.mlc.mlc.mlcmain.menu.Mlcmenu;
import com.mlc.mlc.mlcmain.menu.RecipeMenu;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCommand;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticMenu;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticService;
import com.mlc.mlc.mlcmain.menu.WalletMenu;
import com.mlc.mlc.mlcmain.menu.chatformatmenu;
import com.mlc.mlc.mlcmain.menu.buildershop;
import com.mlc.mlc.mlcmain.menu.BuybackShop;
import com.mlc.mlc.mlcmain.menu.commands.menu;
import com.mlc.mlc.mlcmain.menu.commands.shop;
import com.mlc.mlc.mlcmain.menu.commands.recipe;
import com.mlc.mlc.mlcmain.menu.listener.menuopenlistener;
import com.mlc.mlc.mlcmain.menu.listener.Tpalistener;
import com.mlc.mlc.mlcmain.maxhealth.Deadlistener;
import com.mlc.mlc.mlcmain.maxhealth.Eatlistener;
import com.mlc.mlc.mlcmain.mlcitem.command.mlcitemgui;
import com.mlc.mlc.mlcmain.mlcitem.listener.Guilistener;
import com.mlc.mlc.mlcmain.motd.Motd;
import com.mlc.mlc.mlcmain.mobmove.MobMove;
import com.mlc.mlc.mlcmain.playerhead.PlayerHeadListener;
import com.mlc.mlc.mlcmain.reload.reload;
import com.mlc.mlc.mlcmain.respacksender.packsender;
import com.mlc.mlc.mlcmain.rightclickheavest.Heavestlistener;
import com.mlc.mlc.mlcmain.signin.Listener.JoinMoneyListener;
import com.mlc.mlc.mlcmain.signin.SigninCommand;
import com.mlc.mlc.mlcmain.sit.listener.Unsitlistener;
import com.mlc.mlc.mlcmain.sleep.Sleeplistener;
import org.bukkit.Bukkit;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;

import java.io.IOException;
import java.net.URISyntaxException;
import java.security.NoSuchAlgorithmException;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.mlcmain.dialog.Serverjoindialog.initserverjoindialog;
import static com.mlc.mlc.mlcmain.dialog.Serverlinks.setserverLinks;
import static org.bukkit.Bukkit.getServer;

public class Task {
    private static DamageIndicatorService damageIndicator;
    private static FishDatabase fishDatabase;
    private static FishingEffects fishingEffects;
    private static FishingService fishingService;
    private static SuperHopperManager superHopperManager;
    private static ItemMagnetManager itemMagnetManager;

    public static DamageIndicatorService damageIndicator() {
        return damageIndicator;
    }

    public static void reload() {
        if (damageIndicator != null) damageIndicator.reload();
    }

    public static void shutdown() {
        MlcWorldService.shutdown();
        MailService.shutdown();
        if (fishingService != null) {
            fishingService.shutdown();
            fishingService = null;
        }
        if (fishingEffects != null) {
            fishingEffects.shutdown();
            fishingEffects = null;
        }
        if (fishDatabase != null) {
            fishDatabase.shutdown();
            fishDatabase = null;
        }
        if (damageIndicator != null) {
            damageIndicator.shutdown();
            damageIndicator = null;
        }
        if (superHopperManager != null) {
            superHopperManager.shutdown();
            superHopperManager = null;
        }
        if (itemMagnetManager != null) {
            itemMagnetManager.shutdown();
            itemMagnetManager = null;
        }
        CosmeticService.shutdown();
    }

    public static void task() throws URISyntaxException, NoSuchAlgorithmException, IOException {
        Motd.setmotd();

        //设置服务器链接
        setserverLinks();
        //设置服务器加入显示的对话框
        initserverjoindialog();
        //设置材质包
        packsender.init();


        damageIndicator = new DamageIndicatorService(instance);
        getServer().getPluginManager().registerEvents(damageIndicator, instance);
        try {
            fishDatabase = new FishDatabase();
        } catch (java.sql.SQLException e) {
            throw new RuntimeException("初始化钓鱼数据库失败", e);
        }
        fishingEffects = new FishingEffects(instance);
        fishingService = new FishingService(instance, fishingEffects, fishDatabase);
        getServer().getPluginManager().registerEvents(new FishingListener(fishingEffects, fishingService), instance);
        getServer().getPluginManager().registerEvents(new FishMarketMenu(fishDatabase), instance);
        Bukkit.getPluginManager().registerEvents(new MobMove(instance), instance);
        Bukkit.getPluginManager().registerEvents(new Backpacklistener(),instance);
        Bukkit.getPluginManager().registerEvents(new BackpackDyeListener(), instance);
        Bukkit.getPluginManager().registerEvents(new com.mlc.mlc.mlcmain.items.itemfunc.balloon.Balloon(), instance);
        com.mlc.mlc.mlcmain.items.itemfunc.balloon.Balloon.refreshOnlinePlayers();
        Bukkit.getPluginManager().registerEvents(new Heavestlistener(),instance);
        Bukkit.getPluginManager().registerEvents(new Guilistener(), instance);
        Bukkit.getPluginManager().registerEvents(new Unsitlistener(), instance);
        Bukkit.getPluginManager().registerEvents(new Joinlistener(), instance);
        Bukkit.getPluginManager().registerEvents(new Tplistener(), instance);
        Bukkit.getPluginManager().registerEvents(new Deadlistener(), instance);
        Bukkit.getPluginManager().registerEvents(new PlayerHeadListener(), instance);
        Bukkit.getPluginManager().registerEvents(new Eatlistener(), instance);
        Bukkit.getPluginManager().registerEvents(new EnchantUpgradeMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new com.mlc.mlc.combat.AttributeCoreAnvilListener(), instance);
        Bukkit.getPluginManager().registerEvents(new Sleeplistener(), instance);
        Bukkit.getPluginManager().registerEvents(new FarmProtectionListener(), instance);
        Bukkit.getPluginManager().registerEvents(new FarmMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new FarmShopMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new FarmSellMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new com.mlc.mlc.mlcmain.mlcworld.farm.FarmToolUpgradeMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new com.mlc.mlc.mlcmain.mlcworld.farm.FarmStatsMenu(), instance);
        com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu.initKeys(instance);
        Bukkit.getPluginManager().registerEvents(new com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new CropListener(), instance);
        MailService.init();
        Bukkit.getPluginManager().registerEvents(new Maillistener(), instance);
        Bukkit.getPluginManager().registerEvents(new ServerJoinListener(instance), instance);
        Bukkit.getPluginManager().registerEvents(new SpawnEggListener(), instance);
        Bukkit.getPluginManager().registerEvents(new DropmoneyListener(), instance);
        Bukkit.getPluginManager().registerEvents(new JoinMoneyListener(), instance);
        Bukkit.getPluginManager().registerEvents(new Opencreates(), instance);
        Bukkit.getPluginManager().registerEvents(new menuopenlistener(), instance);
        Bukkit.getPluginManager().registerEvents(new buildershop(), instance);
        Bukkit.getPluginManager().registerEvents(new BuybackShop(), instance);
        Bukkit.getPluginManager().registerEvents(new RecipeMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new WalletMenu(), instance);
        CosmeticService.init();
        Bukkit.getPluginManager().registerEvents(new CosmeticMenu(), instance);
        Bukkit.getPluginManager().registerEvents(new chatformatmenu(), instance);
        Bukkit.getPluginManager().registerEvents(new Tpalistener(), instance);
        Bukkit.getPluginManager().registerEvents(new VeinMine(), instance);
        Bukkit.getPluginManager().registerEvents(new NegativeEnchantments(), instance);
        Bukkit.getPluginManager().registerEvents(new Chatlistener(), instance);
        Bukkit.getPluginManager().registerEvents(new EnchantRestricter(), instance);
        Bukkit.getPluginManager().registerEvents(new Anvilcost(), instance);
        Bukkit.getPluginManager().registerEvents(new Villanplus(), instance);
        Bukkit.getPluginManager().registerEvents(new xporb(), instance);



        // Paper plugins do not register commands declared in YAML.
        instance.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            var commands = event.registrar();
            commands.register("mlcreload", "重载配置",
                    new ExecutorCommand("mlcreload", "重载配置", "", "mlc.op", new reload()));
            commands.register("respack", "上传并分发资源包",
                    new ExecutorCommand("respack", "上传并分发资源包", "/respack", "mlc.op", (sender, command, label, args) -> {
                        if (args.length != 0) return false;
                        packsender.upload(sender);
                        return true;
                    }));
            commands.register("back", "回到上个路径点", new ExecutorCommand("back", "回到上个路径点", new back()));
            commands.register("mail", "打开邮箱、发送邮件或给所有人发送邮件",
                    new ExecutorCommand("mail", "打开邮箱、发送邮件或给所有人发送邮件",
                            "/mail 或 /mail claimall 或 /mail send <玩家名> 或 /mail sendtoall", null, new MailCommand()));
            commands.register("mlcitem", "打开mlc物品菜单",
                    new ExecutorCommand("mlcitem", "打开mlc物品菜单", "", "mlc.op", new mlcitemgui()));
            commands.register("tpa", "请求传送", new ExecutorCommand("tpa", "请求传送", new tpa()));
            commands.register("tpaccept", "同意请求", new ExecutorCommand("tpaccept", "同意请求", new tpaccept()));
            commands.register("tpahere", "请求传送到自己位置", new ExecutorCommand("tpahere", "请求传送到自己位置", new tpahere()));
            //新版本更新了，这个指令没什么用了，但保留写法吧
//            commands.register("sit", "坐下", new ExecutorCommand("sit", "坐下", new Sit()));
            commands.register("money", "操作货币", new ExecutorCommand("money", "操作货币", new money()));
            commands.register("signin", "手动签到",
                    new ExecutorCommand("signin", "手动签到", "/signin", null, new SigninCommand()));
            commands.register("item", "展示物品", new ExecutorCommand("item", "展示物品", new Item()));
            commands.register("rtp", "随机传送", new ExecutorCommand("rtp", "随机传送", new rtp()));
            commands.register("recipe", "打开配方查询器", new ExecutorCommand("recipe", "打开配方查询器", new recipe()));
            commands.register("shop", "打开建筑商店", new ExecutorCommand("shop", "打开建筑商店", new shop()));
            commands.register("menu", "打开MLC功能菜单", new ExecutorCommand("menu", "打开MLC功能菜单", new menu()));
            commands.register("cosmetic", "打开时装中心（背饰/光环/脚步）",
                    new ExecutorCommand("cosmetic", "打开时装中心", "/cosmetic", null, new CosmeticCommand()));
            commands.register("home","回到家",new ExecutorCommand("home","回到家",new home()));
            commands.register("sethome","设置家",new ExecutorCommand("sethome","设置家",new sethome()));
            commands.register("mlcworld", "查看或管理 mlcworld（现实时间/季节/天气）",
                    new ExecutorCommand("mlcworld", "查看或管理 mlcworld",
                            "/mlcworld [info|tp|refresh|reload]", null, new MlcWorldCommand()));
            commands.register("farm", "打开个人地皮农场菜单（暂仅管理员）",
                    new ExecutorCommand("farm", "打开个人地皮农场菜单",
                            "/farm [menu|shop|sell|trust|untrust|members|privacy|info|repaste|give|grow|preview]", "mlc.op", new FarmCommand()));
        });

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Mlceco().register();
            System.out.println("\n\nmlc placeholder registered\n\n");
        }



        Mlcitems.init();
        Cratesitems.init();
        Fesitems.init();
        Mlcmenu.initmenuinv();

        superHopperManager = new SuperHopperManager();
        Bukkit.getPluginManager().registerEvents(superHopperManager, instance);
        Bukkit.getPluginManager().registerEvents(superHopperManager.menu(), instance);
        superHopperManager.init();

        itemMagnetManager = new ItemMagnetManager();
        Bukkit.getPluginManager().registerEvents(itemMagnetManager, instance);
        itemMagnetManager.init();

        //注册物品配方
        Backpack.backpackrecipe();
        Healfood.healfoodrecipe();
        GoldenFeast.goldenFeastRecipe();
        Elytra.elytrarecipe();
        Balloon.ballonrecipe();
        SuperHopper.superHopperRecipe();
        Moneyitemrecipe.money_nugget_to_ingotrecipe();
        Moneyitemrecipe.money_ingot_to_stackrecipe();
        Moneyitemrecipe.money_gemrecipe();
        Moneyitemrecipe.money_coin_to_nuggetrecipe();
        Moneyitemrecipe.money_ingot_to_nuggetrecipe();
        Moneyitemrecipe.money_stack_to_ingotrecipe();
        Moneyitemrecipe.money_nugget_to_coinrecipe();
        Moneyitemrecipe.money_stack_to_money_stack_x1recipe();
        Moneyitemrecipe.money_stack_x1_to_money_stack_x2recipe();
        Moneyitemrecipe.money_stack_x2_to_money_stack_x3recipe();
        Moneyitemrecipe.money_stack_x3_to_money_stack_x4recipe();
        Moneyitemrecipe.money_stack_x4_to_money_stack_x5recipe();
        Moneyitemrecipe.money_stack_x1_to_money_stackrecipe();
        Moneyitemrecipe.money_stack_x2_to_money_stack_x1recipe();
        Moneyitemrecipe.money_stack_x3_to_money_stack_x2recipe();
        Moneyitemrecipe.money_stack_x4_to_money_stack_x3recipe();
        Moneyitemrecipe.money_stack_x5_to_money_stack_x4recipe();
        Crate.crateRecipe();
        villanplus.register();
        NetherFishing.registerRecipes();
        NetheriteShield.registerRecipe();
        Bukkit.updateRecipes();
        //加载世界
        LobbyWorld.init();
        MlcWorldService.init(instance);

    }


}
