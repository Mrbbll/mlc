package com.mlc.mlc.mlcmain.mlcworld.farm.quest;

import com.mlc.mlc.mlcmain.mlcworld.MlcCalendar;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDefinition;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropRegistry;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishDefinition;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishRegistry;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 每日季节委托板服务（按游戏日期确定性刷新 3 份当季作物/渔获订单，独立 SQLite 持久化）。
 */
public final class FarmQuestService {
    private static final String[] CROP_REQUESTERS = {"镇长阿林", "杂货铺小桃", "糕点师苏糖", "花艺师清露", "餐馆掌柜老周"};
    private static final String[] FISH_REQUESTERS = {"老渔夫海叔", "海鲜大厨阿川", "港口守望者阿帆", "药草师白露"};
    private static final String[] CROP_FLAVORS = {
            "听说你农场今年长势喜人，能匀我几份新鲜收成吗？",
            "店里正在筹备本季限定料理，急需这批当季好料！",
            "街坊们都在夸你种的品质最好，帮个忙送点过来吧～"
    };
    private static final String[] FISH_FLAVORS = {
            "今天水色极佳，想收几条刚钓上来的时令鲜鱼。",
            "我正在整理本季鱼群图谱，能帮忙钓几条带过来吗？",
            "晚宴还差一道招牌鲜鱼汤，重金求购当季活鱼！"
    };

    private static FarmQuestService instance;

    private final JavaPlugin plugin;
    private final MlcWorldService worldService;
    private final FarmQuestDatabase database;
    private final Map<String, Set<Integer>> completedCache = new ConcurrentHashMap<>();
    private final Map<UUID, FarmQuestDatabase.PlayerQuestStats> statsCache = new ConcurrentHashMap<>();
    private FarmQuestMenu menuListener;

    private FarmQuestService(JavaPlugin plugin, MlcWorldService worldService) {
        this.plugin = plugin;
        this.worldService = worldService;
        this.database = new FarmQuestDatabase(
                new File(plugin.getDataFolder(), "farm/quest_data.db"),
                plugin.getLogger());
    }

    public static FarmQuestService init(JavaPlugin plugin, MlcWorldService worldService) {
        shutdown();
        FarmQuestService service = new FarmQuestService(plugin, worldService);
        service.start();
        instance = service;
        return service;
    }

    public static FarmQuestService instance() {
        return instance;
    }

    public static void shutdown() {
        FarmQuestService service = instance;
        if (service != null) {
            service.stop();
            instance = null;
        }
    }

    private void start() {
        try {
            database.init();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "[mlcworld-quest] 初始化委托板数据库失败", e);
        }
        this.menuListener = new FarmQuestMenu();
        plugin.getServer().getPluginManager().registerEvents(this.menuListener, plugin);
        plugin.getLogger().info("[mlcworld-quest] 每日季节委托板已就绪。");
    }

    private void stop() {
        FarmQuestMenu.closeAll();
        if (menuListener != null) {
            HandlerList.unregisterAll(menuListener);
            menuListener = null;
        }
        completedCache.clear();
        statsCache.clear();
        database.shutdown();
    }

    public long currentEpochDay() {
        MlcCalendar.CalendarSnapshot snap = worldService.currentCalendar();
        return snap != null ? snap.elapsedDays() : 0L;
    }

    public Season currentSeason() {
        MlcCalendar.CalendarSnapshot snap = worldService.currentCalendar();
        return snap != null ? snap.season() : Season.SPRING;
    }

    public List<FarmQuest> todayQuests() {
        CropService cropService = CropService.instance();
        SeasonalFishingService fishService = SeasonalFishingService.instance();
        return generateDailyQuests(
                currentEpochDay(),
                currentSeason(),
                cropService != null ? cropService.registry() : null,
                fishService != null ? fishService.registry() : null
        );
    }

    /**
     * 确定性生成指定日期与季节的 3 份每日委托（2 份当季作物 + 1 份当季渔获）。
     */
    public static List<FarmQuest> generateDailyQuests(long epochDay, Season season,
                                                      CropRegistry cropRegistry,
                                                      SeasonalFishRegistry fishRegistry) {
        List<FarmQuest> quests = new ArrayList<>(3);
        Random rng = new Random(epochDay * 31_337L + (season != null ? season.ordinal() * 997L : 0L) + 0x5A17L);

        if (cropRegistry != null) {
            List<CropDefinition> crops = new ArrayList<>(cropRegistry.cropsForSeason(season));
            if (crops.isEmpty()) {
                crops.addAll(cropRegistry.all());
            }
            Collections.shuffle(crops, rng);
            int cropOrders = Math.min(2, crops.size());
            for (int i = 0; i < cropOrders; i++) {
                CropDefinition def = crops.get(i);
                int qty = (i == 0) ? (4 + rng.nextInt(5)) : (8 + rng.nextInt(7));
                double bonusMult = (i == 0) ? 1.65 : 1.75;
                double reward = Math.round(def.basePrice() * qty * bonusMult);
                String requester = CROP_REQUESTERS[rng.nextInt(CROP_REQUESTERS.length)];
                String flavor = CROP_FLAVORS[rng.nextInt(CROP_FLAVORS.length)];
                quests.add(new FarmQuest(
                        i,
                        FarmQuest.QuestKind.CROP,
                        def.id(),
                        def.displayName(),
                        def.produceModel(),
                        def.colorHex(),
                        qty,
                        reward,
                        requester,
                        flavor
                ));
            }
        }

        if (fishRegistry != null) {
            List<SeasonalFishDefinition> candidates = new ArrayList<>();
            for (SeasonalFishDefinition f : fishRegistry.bySeason(season)) {
                if (f.rarity() != SeasonalFishDefinition.Rarity.LEGENDARY) {
                    candidates.add(f);
                }
            }
            if (candidates.isEmpty()) {
                candidates.addAll(fishRegistry.bySeason(season));
            }
            Collections.shuffle(candidates, rng);
            if (!candidates.isEmpty()) {
                SeasonalFishDefinition def = candidates.get(0);
                int qty = def.rarity() == SeasonalFishDefinition.Rarity.RARE
                        ? 1
                        : (1 + rng.nextInt(3));
                double reward = Math.round(def.basePrice() * qty * 1.85);
                String requester = FISH_REQUESTERS[rng.nextInt(FISH_REQUESTERS.length)];
                String flavor = FISH_FLAVORS[rng.nextInt(FISH_FLAVORS.length)];
                quests.add(new FarmQuest(
                        quests.size(),
                        FarmQuest.QuestKind.FISH,
                        def.id(),
                        def.displayName(),
                        def.itemModel(),
                        def.colorHex(),
                        qty,
                        reward,
                        requester,
                        flavor
                ));
            }
        }

        return Collections.unmodifiableList(quests);
    }

    public Set<Integer> completedToday(UUID playerUuid) {
        long day = currentEpochDay();
        String key = day + ":" + playerUuid;
        return completedCache.computeIfAbsent(key, k -> {
            Set<Integer> set = ConcurrentHashMap.newKeySet(4);
            try {
                set.addAll(database.loadCompletedSlots(day, playerUuid));
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-quest] 读取今日委托记录失败", e);
            }
            return set;
        });
    }

    public FarmQuestDatabase.PlayerQuestStats playerStats(UUID playerUuid) {
        return statsCache.computeIfAbsent(playerUuid, uuid -> {
            try {
                return database.loadStats(uuid);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-quest] 读取玩家委托统计失败", e);
                return FarmQuestDatabase.PlayerQuestStats.EMPTY;
            }
        });
    }

    public int countPlayerHolding(Player player, FarmQuest quest) {
        PlayerInventory inv = player.getInventory();
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (matchesQuestItem(stack, quest)) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    public boolean submit(Player player, FarmQuest quest) {
        long day = currentEpochDay();
        Set<Integer> done = completedToday(player.getUniqueId());
        if (done.contains(quest.slotIndex())) {
            player.sendMessage(miniMessage.deserialize("<!i><#ffd166>你今天已经完成这份委托了！"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return false;
        }

        int have = countPlayerHolding(player, quest);
        if (have < quest.requiredAmount()) {
            player.sendMessage(miniMessage.deserialize(
                    "<!i><#ffb4a8>物品不足！需要 <#ffd166>" + quest.targetName() + " ×" + quest.requiredAmount()
                            + "<#ffb4a8>（当前持有 " + have + "）。"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return false;
        }

        Economy eco = economy();
        if (eco == null) {
            player.sendMessage(miniMessage.deserialize("<!i><#ffb4a8>经济服务不可用，暂时无法领取委托赏金。"));
            return false;
        }

        // 先扣除目标物品
        int remaining = quest.requiredAmount();
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < 36 && remaining > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!matchesQuestItem(stack, quest)) {
                continue;
            }
            int take = Math.min(remaining, stack.getAmount());
            int left = stack.getAmount() - take;
            if (left <= 0) {
                inv.setItem(i, null);
            } else {
                stack.setAmount(left);
                inv.setItem(i, stack);
            }
            remaining -= take;
        }

        var deposit = eco.depositPlayer(player, quest.rewardMoney());
        if (!deposit.transactionSuccess()) {
            player.sendMessage(miniMessage.deserialize("<!i><#ffb4a8>发放赏金失败：" + deposit.errorMessage));
            return false;
        }

        done.add(quest.slotIndex());
        FarmQuestDatabase.PlayerQuestStats prev = playerStats(player.getUniqueId());
        statsCache.put(player.getUniqueId(), new FarmQuestDatabase.PlayerQuestStats(
                prev.totalCompleted() + 1,
                prev.totalEarned() + quest.rewardMoney()
        ));
        database.recordCompletionAsync(day, quest.slotIndex(), player.getUniqueId(),
                quest.rewardMoney(), System.currentTimeMillis());

        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
        player.sendMessage(miniMessage.deserialize(
                "<!i><#b8ffde><b>[委托完成]</b> <#d8e3dc>已交付 <" + quest.colorHex() + ">" + quest.targetName()
                        + " ×" + quest.requiredAmount() + " <#d8e3dc>给 " + quest.requesterName()
                        + "，获得赏金 <#ffd166>+" + String.format(Locale.ROOT, "%.0f", quest.rewardMoney()) + " 水晶币！"));

        // 每日全部 3 单全勤额外发放「委托全勤黄金礼盒」
        List<FarmQuest> today = todayQuests();
        if (!today.isEmpty() && done.size() >= today.size()) {
            CropService cropService = CropService.instance();
            if (cropService != null) {
                ItemStack gift = cropService.itemFactory().createGoldenGiftBox(1);
                var overflow = player.getInventory().addItem(gift);
                overflow.values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
                player.sendMessage(miniMessage.deserialize(
                        "<!i><#ffd166>★ [今日全勤奖励] 你已完成今日全部季节委托，额外获得 <b>委托全勤黄金礼盒 ×1</b>（右键开启）！"));
            }
        }
        return true;
    }

    private boolean matchesQuestItem(ItemStack stack, FarmQuest quest) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        if (quest.kind() == FarmQuest.QuestKind.CROP) {
            CropService cropService = CropService.instance();
            if (cropService == null) {
                return false;
            }
            String id = cropService.itemFactory().produceCropId(stack);
            return quest.targetId().equalsIgnoreCase(id);
        } else {
            SeasonalFishingService fishService = SeasonalFishingService.instance();
            if (fishService == null) {
                return false;
            }
            String id = fishService.itemFactory().fishId(stack);
            return quest.targetId().equalsIgnoreCase(id);
        }
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }
}
