package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.MlcDateChangeEvent;
import com.mlc.mlc.mlcmain.mlcworld.MlcSeasonChangeEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * 农场自定义作物与工具交互监听（限制仅在 {@code mlcworld} 生效）。
 */
public final class CropListener implements Listener {

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void checkCast(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.FISHING) return;
        CropService service = CropService.instance();
        if (service != null && !service.canCast(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void chargeCast(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.FISHING) return;
        CropService service = CropService.instance();
        if (service != null) service.finishCast(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        CropService service = CropService.instance();
        if (service == null) {
            return;
        }
        Player player = event.getPlayer();
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY
                && player.isSneaking() && event.getItem() != null
                && event.getItem().getType() == Material.FISHING_ROD) return;
        ItemStack handItem = event.getItem();
        String seedId = service.itemFactory().seedCropId(handItem);
        String toolId = service.itemFactory().toolId(handItem);
        FarmFertilizer fert = service.itemFactory().fertilizer(handItem);
        FarmSprinklerTier sprinkler = service.itemFactory().sprinklerTier(handItem);
        FarmDecoration decoration = service.itemFactory().decoration(handItem);
        String giftBox = service.itemFactory().giftBoxType(handItem);

        boolean hoe = CropItemFactory.TOOL_HOE.equals(toolId);
        if (service.structures.interact(event, hoe)) {
            event.setCancelled(true);
            return;
        }
        Action action = farmAction(event.getAction(), hoe && service.inFarmWorld(player));
        if (action == Action.RIGHT_CLICK_AIR || (action == Action.RIGHT_CLICK_BLOCK
                && event.useInteractedBlock() != org.bukkit.event.Event.Result.DENY)) {
            Block ground = event.getClickedBlock();
            if (service.inFarmWorld(player) && (hoe || ground != null)) {
                Block cell = findSprinkler(service, player, ground, hoe);
                if (cell != null && service.pickupSprinkler(player, cell)) {
                    event.setCancelled(true);
                    return;
                }
            }
            if (service.inFarmWorld(player) && (player.isSneaking() || handItem == null || handItem.getType().isAir())) {
                CropDatabase.Decoration hit = findDecoration(service, player, ground);
                if (hit != null) {
                    event.setCancelled(true);
                    service.interactDecoration(player, hit, handItem);
                    return;
                }
            }
            if (decoration != null && ground != null) {
                event.setCancelled(true);
                if (event.getBlockFace() == org.bukkit.block.BlockFace.UP) {
                    service.placeDecoration(player, ground, decoration, handItem);
                }
                return;
            }
        }

        // 右键开启农场礼盒（支持在农场和大厅任意处开启）
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) && giftBox != null) {
            event.setCancelled(true);
            openGiftBox(player, service, handItem, giftBox);
            return;
        }

        // 任何在非 mlcworld 世界使用农场种子/工具的行为都直接拦截
        if (action == Action.RIGHT_CLICK_BLOCK || action == Action.RIGHT_CLICK_AIR) {
            String farmWorldName = com.mlc.mlc.mlcmain.mlcworld.MlcWorldService.instance() != null
                    ? com.mlc.mlc.mlcmain.mlcworld.MlcWorldService.instance().config().worldName()
                    : "mlcworld";
            if (!player.getWorld().getName().equalsIgnoreCase(farmWorldName)) {
                if (seedId != null) {
                    event.setCancelled(true);
                    player.sendActionBar(Component.text("该种子只能在 mlcworld 农场世界种植。", NamedTextColor.RED));
                } else if (CropItemFactory.TOOL_HOE.equals(toolId) || CropItemFactory.TOOL_WATERING_CAN.equals(toolId)
                        || fert != null || sprinkler != null || decoration != null) {
                    event.setCancelled(true);
                    player.sendActionBar(Component.text("农场工具与设施只能在 mlcworld 农场世界使用。", NamedTextColor.RED));
                }
                return;
            }
        }

        // 水壶对着水源补水（兼容第一人称与俯视自由光标模式：检测视线水源、点击面相邻水、以及池底方块上方水）
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)
                && CropItemFactory.TOOL_WATERING_CAN.equals(toolId)
                && isWaterRefillTarget(player, event.getClickedBlock(), event.getBlockFace())) {
            CropService.refillCan(player, service.itemFactory(), handItem);
            event.setCancelled(true);
            return;
        }

        if (action == Action.RIGHT_CLICK_AIR) {
            Block rayFarmland = findCropFarmlandAlongSight(player, service);
            if (rayFarmland != null) {
                CropInstance rayCrop = service.database().get(rayFarmland.getX(), rayFarmland.getY(), rayFarmland.getZ());
                if (rayCrop != null) {
                    event.setCancelled(true);
                    if (player.isSneaking() && CropItemFactory.TOOL_HOE.equals(toolId)) {
                        service.uproot(player, rayFarmland, rayCrop);
                    } else if (CropItemFactory.TOOL_WATERING_CAN.equals(toolId)) {
                        service.water(player, rayFarmland, handItem);
                    } else {
                        service.interactCrop(player, rayFarmland, rayCrop);
                    }
                }
            }
            return;
        }

        if (action != Action.RIGHT_CLICK_BLOCK
                || event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }

        // 放置自动洒水器
        if (sprinkler != null) {
            if (service.placeSprinkler(player, clicked, handItem)) {
                event.setCancelled(true);
            }
            return;
        }

        // 玩家可能点到了作物上方的空气或下方的耕地；统一以耕地坐标查找作物实例
        Block farmlandBlock = clicked.getType() == Material.FARMLAND ? clicked : null;
        if (fert != null && farmlandBlock != null) {
            if (service.applyFertilizer(player, farmlandBlock, handItem)) {
                event.setCancelled(true);
            }
            return;
        }
        CropInstance crop = farmlandBlock != null
                ? service.database().get(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ())
                : null;

        if (crop != null) {
            event.setCancelled(true);
            if (player.isSneaking() && CropItemFactory.TOOL_HOE.equals(toolId)) {
                service.uproot(player, farmlandBlock, crop);
            } else if (CropItemFactory.TOOL_WATERING_CAN.equals(toolId)) {
                service.water(player, farmlandBlock, handItem);
            } else {
                service.interactCrop(player, farmlandBlock, crop);
            }
            return;
        }

        if (CropItemFactory.TOOL_HOE.equals(toolId)) {
            if (player.isSneaking() || farmlandBlock != null) {
                // Holding use may send another click after farmland has already become dirt.
                // Consume it before either the vanilla hoe or the area tool can till again.
                event.setCancelled(true);
                if (player.isSneaking() && farmlandBlock != null) service.untill(player, farmlandBlock);
            } else {
                // Do not let vanilla till a single block when the stamina check fails.
                event.setCancelled(true);
                service.till(player, clicked, handItem);
            }
            return;
        }

        if (CropItemFactory.TOOL_WATERING_CAN.equals(toolId) && farmlandBlock != null) {
            service.water(player, farmlandBlock, handItem);
            event.setCancelled(true);
            return;
        }

        if (seedId != null && farmlandBlock != null) {
            service.plant(player, farmlandBlock, handItem);
            event.setCancelled(true);
        }
    }

    static Action farmAction(Action action, boolean farmHoe) {
        if (!farmHoe) return action;
        return switch (action) {
            case LEFT_CLICK_AIR -> Action.RIGHT_CLICK_AIR;
            case LEFT_CLICK_BLOCK -> Action.RIGHT_CLICK_BLOCK;
            default -> action;
        };
    }

    private Block findSprinkler(CropService service, Player player, Block ground, boolean hoe) {
        if (ground != null && ground.getY() + 1 < ground.getWorld().getMaxHeight()) {
            Block above = ground.getRelative(org.bukkit.block.BlockFace.UP);
            if (service.sprinklerAt(above)) return above;
        }
        if (!hoe) return null;
        var ray = new org.bukkit.util.BlockIterator(player, 5);
        while (ray.hasNext()) {
            Block cell = ray.next();
            if (!cell.isPassable()) break;
            if (service.sprinklerAt(cell)) return cell;
        }
        return null;
    }

    @EventHandler
    public void onChunkLoad(org.bukkit.event.world.ChunkLoadEvent event) {
        CropService service = CropService.instance();
        if (service != null) service.onChunkLoad(event.getChunk());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        CropService service = CropService.instance();
        com.mlc.mlc.mlcmain.mlcworld.farm.FarmService farm = com.mlc.mlc.mlcmain.mlcworld.farm.FarmService.instance();
        if (service != null && farm != null && farm.isFarmWorld(event.getPlayer().getWorld())) {
            service.syncAllTo(event.getPlayer());
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        CropService service = CropService.instance();
        if (service != null) {
            service.forgetViewer(event.getPlayer());
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        CropService service = CropService.instance();
        com.mlc.mlc.mlcmain.mlcworld.farm.FarmService farm = com.mlc.mlc.mlcmain.mlcworld.farm.FarmService.instance();
        if (service == null || farm == null) {
            return;
        }
        Player player = event.getPlayer();
        boolean fromFarm = farm.isFarmWorld(event.getFrom());
        boolean toFarm = farm.isFarmWorld(player.getWorld());
        if (toFarm) {
            service.syncAllTo(player);
        } else if (fromFarm) {
            service.clearFor(player);
        }
    }

    @EventHandler
    public void onDateChange(MlcDateChangeEvent event) {
        CropService service = CropService.instance();
        if (service != null) {
            service.processDailyGrowth(event.current().elapsedDays(), event.current().season());
        }
    }

    @EventHandler
    public void onSeasonChange(MlcSeasonChangeEvent event) {
        CropService service = CropService.instance();
        if (service == null) {
            return;
        }
        int dormant = 0;
        for (CropInstance crop : service.database().all()) {
            CropDefinition def = service.registry().get(crop.cropId());
            if (def != null && !def.growsIn(event.current().season())) {
                dormant++;
            }
        }
        if (dormant > 0) {
            org.bukkit.Bukkit.getLogger().info("[mlcworld-crop] 季节已切换为 "
                    + event.current().season().displayName() + "，当前有 " + dormant + " 株反季作物进入休眠状态。");
        }
    }

    private CropDatabase.Decoration findDecoration(CropService service, Player player, Block ground) {
        if (ground != null && ground.getY() + 1 < ground.getWorld().getMaxHeight()) {
            var direct = service.decorationAt(ground.getRelative(org.bukkit.block.BlockFace.UP));
            if (direct != null) return direct;
        }
        var ray = new org.bukkit.util.BlockIterator(player, 5);
        while (ray.hasNext()) {
            Block cell = ray.next();
            var hit = service.decorationAt(cell);
            if (hit != null) return hit;
            if (!cell.isPassable()) break;
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(org.bukkit.event.block.BlockPlaceEvent event) {
        CropService service = CropService.instance();
        if (service == null) return;
        if (service.occupied(event.getBlockPlaced()) ||
                (event instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi
                        && multi.getReplacedBlockStates().stream().anyMatch(state -> service.structureAt(state.getBlock())))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(org.bukkit.event.block.BlockBreakEvent event) {
        CropService service = CropService.instance();
        Block base = event.getBlock();
        if (service == null || base.getY() + 1 >= base.getWorld().getMaxHeight()) return;
        Block above = base.getRelative(org.bukkit.block.BlockFace.UP);
        if (service.occupied(above)) {
            event.setCancelled(true);
            event.getPlayer().sendActionBar(Component.text(service.structureAt(above) ? "请先回收建筑。" : service.sprinklerAt(above)
                    ? "请先用农场锄头潜行左键或右键收回洒水器。" : "请先空手右键收回装饰。", NamedTextColor.YELLOW));
        }
    }

    private boolean isWaterRefillTarget(Player player, Block clicked, org.bukkit.block.BlockFace face) {
        Block eyeTarget = player.getTargetBlockExact(6, org.bukkit.FluidCollisionMode.ALWAYS);
        if (isWaterSource(eyeTarget)) {
            return true;
        }
        if (clicked != null) {
            if (isWaterSource(clicked)) {
                return true;
            }
            if (face != null && isWaterSource(clicked.getRelative(face))) {
                return true;
            }
            // 俯视模式下 CursorAim 使用 Fluid.NONE，点击常落在水底泥沙方块上，故检查其正上方是否为水
            if (isWaterSource(clicked.getRelative(org.bukkit.block.BlockFace.UP))) {
                return true;
            }
        }
        return false;
    }

    private Block findCropFarmlandAlongSight(Player player, CropService service) {
        org.bukkit.Location eye = player.getEyeLocation();
        org.bukkit.util.Vector dir = eye.getDirection().normalize();
        org.bukkit.World world = player.getWorld();
        int lastX = Integer.MIN_VALUE;
        int lastY = Integer.MIN_VALUE;
        int lastZ = Integer.MIN_VALUE;
        for (double dist = 0.5; dist <= 5.0; dist += 0.25) {
            org.bukkit.Location sample = eye.clone().add(dir.clone().multiply(dist));
            int bx = sample.getBlockX();
            int by = sample.getBlockY();
            int bz = sample.getBlockZ();
            if (bx == lastX && by == lastY && bz == lastZ) {
                continue;
            }
            lastX = bx;
            lastY = by;
            lastZ = bz;
            Block cur = world.getBlockAt(bx, by, bz);
            if (!cur.isPassable()) {
                // 视线被实心方块阻挡（如地面/围栏）
                return cur.getType() == Material.FARMLAND
                        && service.database().get(bx, by, bz) != null ? cur : null;
            }
            // 检查正下方 1 格或 2 格的耕地（兼容 1 格与 2 格高作物）
            for (int dy = 1; dy <= 2; dy++) {
                if (service.database().get(bx, by - dy, bz) != null) {
                    Block below = world.getBlockAt(bx, by - dy, bz);
                    if (below.getType() == Material.FARMLAND) {
                        return below;
                    }
                }
            }
        }
        return null;
    }

    private void openGiftBox(Player player, CropService service, ItemStack boxItem, String giftType) {
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) {
            boxItem.setAmount(boxItem.getAmount() - 1);
        }
        java.util.concurrent.ThreadLocalRandom rng = java.util.concurrent.ThreadLocalRandom.current();
        if (CropItemFactory.GIFT_GOLDEN.equals(giftType)) {
            int bonusCoins = 200 + rng.nextInt(251);
            var rsp = org.bukkit.Bukkit.getServicesManager().getRegistration(net.milkbowl.vault.economy.Economy.class);
            if (rsp != null && rsp.getProvider() != null) {
                rsp.getProvider().depositPlayer(player, bonusCoins);
            }
            int feedQty = 2 + rng.nextInt(3);
            giveItem(player, FarmSupply.FEED.item(feedQty));

            String baitInfo = "";
            var fishService = com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService.instance();
            if (fishService != null) {
                var baits = new java.util.ArrayList<>(fishService.gearConfig().allBaits());
                if (!baits.isEmpty()) {
                    var pickedBait = baits.get(rng.nextInt(baits.size()));
                    int baitQty = 2 + rng.nextInt(3);
                    giveItem(player, fishService.gearItemFactory().createBait(pickedBait, baitQty));
                    baitInfo = "、" + pickedBait.displayName() + " ×" + baitQty;
                }
            }
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.85f, 1.25f);
            player.getWorld().spawnParticle(org.bukkit.Particle.END_ROD, player.getLocation().add(0, 1.2, 0), 20, 0.4, 0.4, 0.4, 0.05);
            player.sendMessage(Component.text("[黄金礼盒] 开启获得：+" + bonusCoins + " 水晶币、"
                    + FarmSupply.FEED.label + " ×" + feedQty + baitInfo + "！", NamedTextColor.GOLD));
        } else if (CropItemFactory.GIFT_MYSTERY_SEED.equals(giftType)) {
            var crops = service.registry().cropsForSeason(service.currentSeason());
            if (!crops.isEmpty()) {
                var picked = crops.get(rng.nextInt(crops.size()));
                int qty = 6 + rng.nextInt(5);
                giveItem(player, service.itemFactory().createSeed(picked, qty));
                String extra = "";
                if (rng.nextDouble() < 0.35) {
                    giveItem(player, FarmSupply.FEED.item(2));
                    extra = " + 养殖饲料 ×2";
                }
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.3f);
                player.getWorld().spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1.1, 0), 16, 0.4, 0.3, 0.4, 0.03);
                player.sendMessage(Component.text("[神秘种子礼盒] 开出了 " + picked.displayName() + "种子 ×" + qty + extra + "！", NamedTextColor.GREEN));
            }
        }
    }

    private static void giveItem(Player player, ItemStack item) {
        var overflow = player.getInventory().addItem(item);
        overflow.values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
    }

    private boolean isWaterSource(Block block) {
        return block != null && (block.getType() == Material.WATER || block.getType() == Material.WATER_CAULDRON);
    }
}
