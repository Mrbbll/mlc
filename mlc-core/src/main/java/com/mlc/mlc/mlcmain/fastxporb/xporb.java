package com.mlc.mlc.mlcmain.fastxporb;

import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerExpCooldownChangeEvent;

public class xporb implements Listener {
    @EventHandler
    public void onxporbget(PlayerExpCooldownChangeEvent event){
        if(event.getReason() == PlayerExpCooldownChangeEvent.ChangeReason.PICKUP_ORB){
            event.setNewCooldown(0);
        }
    }
}
