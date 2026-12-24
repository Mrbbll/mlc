package com.mlc.mlc;

import com.mlc.mlc.combat.EquipmentAttributes;
import com.mlc.mlc.mlcmain.fish.FishSpecies;
import com.mlc.mlc.mlcmain.fish.FishTreasureConfig;
import com.mlc.mlc.mlcmain.hook.economy.MlcEconomy;
import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.hook.xearomap.XaeroMapHook;
import com.mlc.mlc.mlcmain.items.itemfunc.balloon.Balloon;
import com.mlc.mlc.mlcmain.menu.buildershop;
import com.mlc.mlc.mlcmain.menu.BuybackShop;
import com.mlc.mlc.mlcmain.menu.WalletMenu;
import com.mlc.mlc.mlcmain.web.MlcWeb;
import com.mlc.mlc.totalassault.Totalassault;
import com.mlc.network.NetworkModule;
import com.mlc.mlc.mlcmain.dialog.ExperienceMode;

import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.*;


public final class Mlc extends JavaPlugin {

    private ClientHandshake clientHandshake;

    public ClientHandshake clientHandshake() {
        return clientHandshake;
    }

    public static JavaPlugin instance;
    public static FileConfiguration fileConfiguration;
    public static int wordsnum;
    public static List<Material> crops = new ArrayList<>();
    public static NamespacedKey attackType;
    public static NamespacedKey defenseType;
    public static NamespacedKey criticalChance;
    public static NamespacedKey criticalDamage;
    public static NamespacedKey raritytier;
    public static Map<UUID,UUID> Tpamap = new HashMap<>();
    public static Map<UUID,UUID> Tpaheremap = new HashMap<>();
    public static File playerfiledir;
    public static MiniMessage miniMessage;
    private XaeroMapHook xaeroMapHook;

    private MlcWeb web;
    private NetworkModule networkModule;



    @Override
    public void onLoad() {
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().getSettings().checkForUpdates(false);
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        PacketEvents.getAPI().init();
        clientHandshake = new ClientHandshake(this);
        clientHandshake.registerCommands();


        //注册经济系统
        MlcEconomy mlcEconomy = new MlcEconomy(this);
        getServer().getServicesManager().register(Economy.class, mlcEconomy, this, ServicePriority.Normal);

        RegisteredServiceProvider<Economy> rsp = getServer()
                .getServicesManager()
                .getRegistration(Economy.class);

        if (rsp != null && rsp.getProvider() == mlcEconomy) {
            getLogger().info("经济服务注册成功: " + mlcEconomy.getName());
        } else if (rsp != null) {
            getLogger().warning("有其他经济服务已注册: " + rsp.getProvider().getName());
        } else {
            getLogger().warning("经济服务注册失败");
        }

        //初试化文件
        this.saveDefaultConfig();
        saveResource("words.txt", false);
        saveResource("items/fesitems.yml",false);
        saveResource("items/cratesitems.yml",false);


        //初始化静态变量
        instance = this;
        buildershop.initConfig();
        BuybackShop.initConfig();
        FishSpecies.initConfig();
        FishTreasureConfig.initConfig();
        fileConfiguration = instance.getConfig();
        wordsnum = this.getConfig().getInt("words");
        attackType = new NamespacedKey(this, EquipmentAttributes.ATTACK_TYPE_KEY);
        defenseType = new NamespacedKey(this, EquipmentAttributes.DEFENSE_TYPE_KEY);
        criticalChance = new NamespacedKey(this, EquipmentAttributes.CRITICAL_CHANCE_KEY);
        criticalDamage = new NamespacedKey(this, EquipmentAttributes.CRITICAL_DAMAGE_KEY);
        raritytier = new NamespacedKey(this,"raritytier");



        //minimessage初始化
        miniMessage = MiniMessage.miniMessage();

        //加右键收获作物列表
        crops.add(Material.CARROTS);
        crops.add(Material.POTATOES);
        crops.add(Material.BEETROOTS);
        crops.add(Material.WHEAT);

        //初始化player文件夹，因为玩家文件分开保持，只初始化文件夹
        playerfiledir = playerfiledircreater();
        //初始化货币数据库文件
        try {
            new Moneyfilemanager();
            getLogger().info("\n\n货币数据库建立成功\n\n");
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }


        //指令配方注入等
        try {
            Task.task();
            buildershop.reload();
            BuybackShop.reload();
            FishSpecies.reload();
            FishTreasureConfig.reload();
        } catch (URISyntaxException | NoSuchAlgorithmException | IOException e) {
            throw new RuntimeException(e);
        }


        com.mlc.mlcbot.MlcBot.initWithCommands(this);

        com.mlc.mlc.mlcmain.dialogmenu.DialogMenuCommand.init(this);

        // Initialize domain (领地) system
        com.mlc.mlcdomain.Mlcdomain.init(this);

        // Initialize waystone (传送石碑) system
        com.mlc.mlcwaystone.Mlcwaystone.init(this, mlcEconomy);

        // Initialize mlc-styte system
        com.mlc.mlcstyte.MlcStyte.init(this);

        try {
            Totalassault.init(this);
        } catch (IOException | SQLException | RuntimeException e) {
            getLogger().log(java.util.logging.Level.SEVERE, "总力战初始化失败", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        xaeroMapHook = XaeroMapHook.init(this);

        web = MlcWeb.start(this);

        networkModule = new NetworkModule(this, ExperienceMode::participatesInTesting);
        networkModule.start();

        getLogger().info("\n\nmlc核心插件加载成功\n\n");
    }


    @Override
    public void reloadConfig() {
        super.reloadConfig();
        Task.reload();
    }

    @Override
    public void onDisable() {
        if (clientHandshake != null) clientHandshake.shutdown();
        try {
            Totalassault.shutdown();
        } catch (SQLException e) {
            getLogger().log(java.util.logging.Level.SEVERE, "关闭总力战数据库失败", e);
        }
        com.mlc.mlcbot.MlcBot.shutdown();
        Task.shutdown();
        if (web != null) {
            web.close();
            web = null;
        }
        if (xaeroMapHook != null) {
            xaeroMapHook.shutdown();
            xaeroMapHook = null;
        }
        Balloon.shutdown();
        if (networkModule != null) {
            try {
                networkModule.close();
            } catch (RuntimeException e) {
                getLogger().log(java.util.logging.Level.WARNING, "关闭网络优化模块失败", e);
            }
            networkModule = null;
        }
        PacketEvents.getAPI().terminate();
        WalletMenu.closeAll();
        com.mlc.mlc.mlcmain.enchantments.enchantupgrade.EnchantUpgradeMenu.closeAll();
        com.mlc.mlcwaystone.Mlcwaystone.shutdown();
        // Plugin shutdown logic
        Bukkit.resetRecipes();
        getLogger().info("\n\nmlc核心插件卸载成功\n\n");

    }

    public static List<String> readwords(String resourcePath) throws IOException {
        File file = new File(resourcePath,"words.txt");
        FileInputStream fileInputStream = new FileInputStream(file.getPath()) ;
        InputStreamReader inputStreamReader = new InputStreamReader(fileInputStream, StandardCharsets.UTF_8);
        BufferedReader reader = new BufferedReader(inputStreamReader);

        return reader.lines().toList();
    }

    public File playerfiledircreater(){
        File filerdir = new File(instance.getDataFolder(),"players");
        if(!filerdir.exists()){
            filerdir.mkdirs();
        }
        return filerdir;
    }

}
