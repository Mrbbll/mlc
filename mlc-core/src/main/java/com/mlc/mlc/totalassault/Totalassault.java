package com.mlc.mlc.totalassault;

import com.mlc.mlc.totalassault.commands.TaCommand;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.data.TotalAssaultStorage;
import com.mlc.mlc.totalassault.menu.tamenu;
import com.mlc.mlc.totalassault.reforge.ReforgeMenu;
import com.mlc.mlc.totalassault.reward.RewardService;
import com.mlc.mlc.totalassault.shop.TaShopMenu;
import com.mlc.mlc.totalassault.world.Worldmanager;
import com.mlc.mlc.totalassault.battle.BattleManager;
import com.mlc.mlc.totalassault.boss.BossRegistry;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.logging.Level;

public final class Totalassault {
    private static volatile Filereader.ActivityConfig currentActivity;
    private static BossRegistry bosses;
    private static BukkitTask expirationTask;
    private static ChallengeCreator challengeCreator;
    private static BattleManager battleManager;
    private static RewardService rewardService;
    private static TaShopMenu shopMenu;
    private static ReforgeMenu reforgeMenu;

    private Totalassault() {}

    public static Filereader.ActivityConfig currentActivity() {
        return currentActivity;
    }

    public static void init(JavaPlugin plugin) throws IOException, SQLException {
        if (expirationTask != null) throw new IllegalStateException("总力战已初始化");
        Filereader.ActivityConfig activity = Datamanager.readActivityConfig(plugin);
        Datamanager.init(Datamanager.databasePath(plugin));
        try {
            Datamanager.registerActivity(activity.id(), activity.name(), activity.bossId(), activity.start(), activity.difficulties());
            currentActivity = activity;
            Datamanager.recoverAfterRestart(Instant.now());
            cleanupWorldsAfterRestart(plugin);
            bosses = new BossRegistry();
            if (bosses.find(activity.bossId()).isEmpty()) {
                plugin.getLogger().warning("活动 Boss 未注册或尚未实现，无法创建挑战：" + activity.bossId());
            }
            rewardService = new RewardService(plugin, Totalassault::currentActivity);
            shopMenu = new TaShopMenu(plugin, Totalassault::currentActivity);
            int recoveredRewards = rewardService.deliverPending(Instant.now());
            if (recoveredRewards > 0) {
                plugin.getLogger().info("[总力战] 启动时已补发 " + recoveredRewards + " 笔待投递奖励。");
            }
            battleManager = new BattleManager(plugin, Totalassault::currentActivity, bosses, rewardService);
            reforgeMenu = new ReforgeMenu(plugin, battleManager);
            challengeCreator = new ChallengeCreator(plugin, Totalassault::currentActivity, bosses, battleManager);
            tamenu.init(plugin, Totalassault::currentActivity, challengeCreator, battleManager, rewardService, shopMenu);
            // Paper 插件需要通过接口注册命令，不能从插件描述文件中获取命令。
            plugin.registerCommand("ta", "打开总力战菜单", new TaCommand(plugin, rewardService));
            expirationTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
                try {
                    Instant now = Instant.now();
                    battleManager.tick();
                    Datamanager.expireChallenges(now);
                    cleanupFinishedWorlds(plugin);
                    rewardService.tick(now);
                } catch (SQLException e) {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "检查总力战过期状态失败", e);
                }
            }, 20L, 20L);
        } catch (SQLException | RuntimeException e) {
            if (reforgeMenu != null) { reforgeMenu.shutdown(); reforgeMenu = null; }
            if (shopMenu != null) { shopMenu.shutdown(); shopMenu = null; }
            rewardService = null;
            currentActivity = null;
            bosses = null;
            tamenu.shutdown();
            try { Datamanager.shutdown(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    /** 管理员热重载活动（activity.yml）、奖励（rewards.yml）与商店（shop.yml）配置。 */
    public static void reloadAll(JavaPlugin plugin, CommandSender sender) {
        try {
            Filereader.ActivityConfig loaded = Datamanager.readActivityConfig(plugin);
            Datamanager.registerActivity(loaded.id(), loaded.name(), loaded.bossId(), loaded.start(), loaded.difficulties());
            currentActivity = loaded;
            if (bosses != null && bosses.find(loaded.bossId()).isEmpty()) {
                plugin.getLogger().warning("热重载后的活动 Boss 未注册：" + loaded.bossId());
            }
            rewardService.reload();
            shopMenu.reload();
            tamenu.closeOpenMenus();
            shopMenu.shutdown();
            sender.sendMessage(TaText.line("<#b8ffde>已热重载总力战活动（activity.yml）、奖励（rewards.yml）与商店（shop.yml），当前活动：<#ffd166>"
                    + TaText.escape(loaded.name()) + "<#b8ffde>。"));
        } catch (SQLException | RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "热重载总力战配置失败", exception);
            sender.sendMessage(TaText.line("<#ffb4a8>重载失败，请检查 YAML 配置及服务器日志。"));
        }
    }

    /** 重启时清理已结束的挑战、创建中断的临时世界及残留模拟战世界。 */
    private static void cleanupWorldsAfterRestart(JavaPlugin plugin) throws SQLException {
        cleanupFinishedWorlds(plugin);
        Worldmanager.cleanupLeftoverMockWorlds(plugin);
        for (TotalAssaultStorage.WorldPreparation preparation : Datamanager.preparations()) {
            try {
                Datamanager.setPreparationState(preparation.player(), "CLEANING");
                Worldmanager.deleteWorld(preparation.worldName());
                Datamanager.removePreparation(preparation.player());
            } catch (IOException | RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "删除准备世界失败：" + preparation.worldName(), exception);
            }
        }
    }

    /** 清理已经结束且仍等待删除的挑战世界。 */
    private static void cleanupFinishedWorlds(JavaPlugin plugin) throws SQLException {
        for (TotalAssaultStorage.Challenge challenge : Datamanager.challengesNeedingRecovery()) {
            if (!challenge.status().equals("SUCCESS") && !challenge.status().equals("FAILED")) {
                continue;
            }
            try {
                Worldmanager.deleteWorld(challenge.worldName());
                Datamanager.setWorldState(challenge.id(), "DELETED");
            } catch (IOException | RuntimeException exception) {
                // 保留待清理状态，下一次启动时可以继续处理。
                plugin.getLogger().log(Level.SEVERE, "删除挑战世界失败：" + challenge.worldName(), exception);
            }
        }
    }

    public static boolean isInChallenge(Player player) throws SQLException {
        return Datamanager.findActiveChallenge(player.getUniqueId()).isPresent();
    }

    public static boolean isBattling(Player player) throws SQLException {
        return Datamanager.findActiveChallenge(player.getUniqueId())
                .map(challenge -> challenge.status().equals("BATTLING")).orElse(false);
    }

    public static void shutdown() throws SQLException {
        if (battleManager != null) {
            battleManager.shutdown();
            battleManager = null;
        }
        if (challengeCreator != null) {
            challengeCreator.shutdown();
            challengeCreator = null;
        }
        if (expirationTask != null) {
            expirationTask.cancel();
            expirationTask = null;
        }
        if (reforgeMenu != null) {
            reforgeMenu.shutdown();
            reforgeMenu = null;
        }
        if (shopMenu != null) {
            shopMenu.shutdown();
            shopMenu = null;
        }
        rewardService = null;
        currentActivity = null;
        bosses = null;
        tamenu.shutdown();
        Datamanager.shutdown();
    }
}
