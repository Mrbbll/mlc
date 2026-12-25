package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.Season;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 农场作物收购行情服务：
 * <ul>
 *   <li>先抽取 {@value #OVERSUPPLIED_COUNT} 个滞销作物（×0.5）：按昨日全服销量降序取前 3 个，不足则从当季随机补齐。</li>
 *   <li>再从当季剩余作物（剔除滞销）中抽取 {@value #HOT_COUNT} 个热销作物（×1.3），互不重叠。</li>
 *   <li>跨季节（非当季）作物售价下降为 ×0.8（若同时滞销则叠乘为 ×0.4）。</li>
 *   <li>品质倍率：普通 ×1.0 / 银星 ×1.25 / 金星 ×1.5。</li>
 * </ul>
 */
public final class CropMarketService {
    public static final double OVERSUPPLIED_MULTIPLIER = 0.5;
    public static final double HOT_MULTIPLIER = 1.3;
    public static final double OFF_SEASON_MULTIPLIER = 0.8;
    public static final int OVERSUPPLIED_COUNT = 3;
    public static final int HOT_COUNT = 2;

    private final CropDatabase database;
    private final CropRegistry registry;

    public CropMarketService(CropDatabase database, CropRegistry registry) {
        this.database = database;
        this.registry = registry;
    }

    public record MarketSnapshot(
            long epochDay,
            Season season,
            Set<String> oversuppliedCropIds,
            Set<String> hotCropIds
    ) {
    }

    public synchronized MarketSnapshot currentMarket(long today, Season currentSeason) {
        String persisted = database.getOversuppliedCrop(today);
        Set<String> oversupplied = parsePersistedIds(persisted, registry);

        if (oversupplied.isEmpty()) {
            Map<String, Integer> yesterdaySales = database.salesForDay(today - 1);
            oversupplied = pickOversupplied(today, currentSeason, yesterdaySales, registry);
            if (!oversupplied.isEmpty()) {
                database.setOversuppliedCrop(today, String.join(",", oversupplied));
            }
        }

        Set<String> hotIds = pickHotCrops(today, currentSeason, oversupplied, registry);
        return new MarketSnapshot(today, currentSeason, oversupplied, hotIds);
    }

    public void recordSale(long today, String cropId, int quantity) {
        database.recordSale(today, cropId, quantity);
    }

    public double unitPrice(CropDefinition def, String quality, MarketSnapshot market) {
        return calculateUnitPrice(def, quality, market.season(), market.oversuppliedCropIds(), market.hotCropIds());
    }

    public static double calculateUnitPrice(CropDefinition def, String quality, Season currentSeason,
                                              Set<String> oversuppliedCropIds, Set<String> hotCropIds) {
        double qualityMult = qualityMultiplier(quality);
        double seasonMult = def.growsIn(currentSeason) ? 1.0 : OFF_SEASON_MULTIPLIER;
        double marketMult;
        if (oversuppliedCropIds != null && oversuppliedCropIds.contains(def.id())) {
            marketMult = OVERSUPPLIED_MULTIPLIER;
        } else if (hotCropIds != null && hotCropIds.contains(def.id())) {
            marketMult = HOT_MULTIPLIER;
        } else {
            marketMult = 1.0;
        }
        return Math.round(def.basePrice() * qualityMult * seasonMult * marketMult * 100.0) / 100.0;
    }

    public static double qualityMultiplier(String quality) {
        if (quality == null) {
            return 1.0;
        }
        return switch (quality) {
            case "GOLD" -> 1.5;
            case "SILVER" -> 1.25;
            default -> 1.0;
        };
    }

    static Set<String> pickOversupplied(long today, Season season,
                                        Map<String, Integer> yesterdaySales, CropRegistry registry) {
        Random rng = new Random(today * 31337L + 97L);
        Set<String> selected = new LinkedHashSet<>();

        List<Map.Entry<String, Integer>> validSales = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : yesterdaySales.entrySet()) {
            int qty = entry.getValue() == null ? 0 : entry.getValue();
            if (qty > 0 && registry.get(entry.getKey()) != null) {
                validSales.add(entry);
            }
        }
        if (!validSales.isEmpty()) {
            // 先按当天种子打乱再按销量降序稳定排序，使同销量并列时每天随机但可复现。
            validSales.sort(Comparator.comparing(Map.Entry::getKey));
            Collections.shuffle(validSales, rng);
            validSales.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            for (Map.Entry<String, Integer> entry : validSales) {
                if (selected.size() >= OVERSUPPLIED_COUNT) {
                    break;
                }
                selected.add(entry.getKey());
            }
        }

        if (selected.size() < OVERSUPPLIED_COUNT) {
            List<CropDefinition> seasonal = new ArrayList<>();
            for (CropDefinition def : registry.cropsForSeason(season)) {
                if (!selected.contains(def.id())) {
                    seasonal.add(def);
                }
            }
            if (seasonal.isEmpty()) {
                for (CropDefinition def : registry.all()) {
                    if (!selected.contains(def.id())) {
                        seasonal.add(def);
                    }
                }
            }
            Collections.shuffle(seasonal, rng);
            for (CropDefinition def : seasonal) {
                if (selected.size() >= OVERSUPPLIED_COUNT) {
                    break;
                }
                selected.add(def.id());
            }
        }
        return Collections.unmodifiableSet(selected);
    }

    static Set<String> pickHotCrops(long today, Season season, Set<String> excludeIds, CropRegistry registry) {
        List<CropDefinition> pool = new ArrayList<>();
        for (CropDefinition def : registry.cropsForSeason(season)) {
            if (excludeIds == null || !excludeIds.contains(def.id())) {
                pool.add(def);
            }
        }
        if (pool.isEmpty()) {
            return Set.of();
        }
        Collections.shuffle(pool, new Random(today * 7919L + 131L));
        Set<String> result = new LinkedHashSet<>();
        for (int i = 0; i < Math.min(HOT_COUNT, pool.size()); i++) {
            result.add(pool.get(i).id());
        }
        return Collections.unmodifiableSet(result);
    }

    private static Set<String> parsePersistedIds(String raw, CropRegistry registry) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && registry.get(trimmed) != null) {
                ids.add(trimmed);
                if (ids.size() >= OVERSUPPLIED_COUNT) {
                    break;
                }
            }
        }
        return ids.size() == OVERSUPPLIED_COUNT ? Collections.unmodifiableSet(ids) : Set.of();
    }
}
