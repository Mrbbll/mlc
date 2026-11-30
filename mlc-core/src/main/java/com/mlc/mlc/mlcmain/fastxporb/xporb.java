package com.mlc.mlc.mlcmain.fastxporb;

import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerExpCooldownChangeEvent;

public class xporb implements Listener {
    private static final double CHAIN_ABSORB_RADIUS = 6.0;

    @EventHandler
    public void onxporbget(PlayerExpCooldownChangeEvent event) {
        if (event.getReason() == PlayerExpCooldownChangeEvent.ChangeReason.PICKUP_ORB) {
            event.setNewCooldown(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickupExperience(PlayerPickupExperienceEvent event) {
        ExperienceOrb orb = event.getExperienceOrb();
        if (!orb.isValid() || orb.isDead()) return;

        long total = (long) Math.max(0, orb.getExperience()) * Math.max(1, orb.getCount());
        Player player = event.getPlayer();
        for (ExperienceOrb other : player.getLocation().getNearbyEntitiesByType(ExperienceOrb.class, CHAIN_ABSORB_RADIUS)) {
            if (other == orb || !other.isValid() || other.isDead()) continue;
            int exp = other.getExperience();
            int count = other.getCount();
            if (exp > 0 && count > 0) {
                total = Math.min(total + (long) exp * count, Integer.MAX_VALUE);
            }
            // 清零后再移除，防止同一 tick 内被其他事件重复读取。
            other.setExperience(0);
            other.setCount(0);
            other.remove();
        }

        orb.setExperience((int) Math.min(total, Integer.MAX_VALUE));
        orb.setCount(1);
    }
}
