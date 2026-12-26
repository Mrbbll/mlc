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
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * 农场自定义作物与工具交互监听（限制仅在 {@code mlcworld} 生效）。
 */
public final class CropListener implements Listener {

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
        ItemStack handItem = event.getItem();
        String seedId = service.itemFactory().seedCropId(handItem);
        String toolId = service.itemFactory().toolId(handItem);

        // 任何在非 mlcworld 世界使用农场种子/工具的行为都直接拦截
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK || event.getAction() == Action.RIGHT_CLICK_AIR) {
            String farmWorldName = com.mlc.mlc.mlcmain.mlcworld.MlcWorldService.instance() != null
                    ? com.mlc.mlc.mlcmain.mlcworld.MlcWorldService.instance().config().worldName()
                    : "mlcworld";
            if (!player.getWorld().getName().equalsIgnoreCase(farmWorldName)) {
                if (seedId != null) {
                    event.setCancelled(true);
                    player.sendActionBar(Component.text("该种子只能在 mlcworld 农场世界种植。", NamedTextColor.RED));
                } else if (CropItemFactory.TOOL_HOE.equals(toolId) || CropItemFactory.TOOL_WATERING_CAN.equals(toolId)) {
                    event.setCancelled(true);
                    player.sendActionBar(Component.text("农场工具只能在 mlcworld 农场世界使用。", NamedTextColor.RED));
                }
                return;
            }
        }

        // 水壶对着水源补水（兼容第一人称与俯视自由光标模式：检测视线水源、点击面相邻水、以及池底方块上方水）
        if ((event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && CropItemFactory.TOOL_WATERING_CAN.equals(toolId)
                && isWaterRefillTarget(player, event.getClickedBlock(), event.getBlockFace())) {
            int cap = service.itemFactory().canCapacity(handItem);
            service.itemFactory().setWaterLevel(handItem, cap);
            player.playSound(player.getLocation(), Sound.ITEM_BUCKET_FILL, 0.7f, 1.2f);
            player.sendActionBar(Component.text("水壶已装满（" + cap + "/" + cap + "）。", NamedTextColor.AQUA));
            event.setCancelled(true);
            return;
        }

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }

        // 玩家可能点到了作物上方的空气或下方的耕地；统一以耕地坐标查找作物实例
        Block farmlandBlock = clicked.getType() == Material.FARMLAND ? clicked : null;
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
            if (player.isSneaking() && farmlandBlock != null) {
                if (service.untill(player, farmlandBlock)) {
                    event.setCancelled(true);
                }
            } else if (service.till(player, clicked, handItem)) {
                event.setCancelled(true);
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

    private boolean isWaterSource(Block block) {
        return block != null && (block.getType() == Material.WATER || block.getType() == Material.WATER_CAULDRON);
    }
}
