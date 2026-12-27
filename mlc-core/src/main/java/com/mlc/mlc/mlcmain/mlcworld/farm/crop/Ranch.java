package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.LivestockStore.Animal;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class Ranch implements Listener {
    private final FarmService farms;
    private final CropService crops;
    private final LivestockStore store;
    private final Map<UUID,View> views=new HashMap<>();
    private final Map<UUID,UUID> targets=new HashMap<>();
    private record View(ItemDisplay model, Interaction target) {}

    Ranch(FarmService farms,CropService crops) {
        this.farms=farms;
        this.crops=crops;
        this.store=crops.database().livestock;
    }

    private void hide(UUID id) {
        View v=views.remove(id);
        if (v==null) return;
        v.model.remove();
        if (v.target!=null) {
            targets.remove(v.target.getUniqueId());
            v.target.remove();
        }
    }
    void close() {
        HandlerList.unregisterAll(this);
        for (UUID id:List.copyOf(views.keySet())) hide(id);
    }

    private void show(World w, Animal a) {
        var at=new Location(w,a.x()+.5,a.y()+(a.housed()?.125:0),a.z()+.5);
        var model=w.spawn(at.clone().add(0,.5,0),ItemDisplay.class,e->{
            e.setPersistent(false);
            e.setInvulnerable(true);
            e.setGravity(false);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setItemStack(crops.itemFactory().createDisplayModelItem(a.type().model()));
            e.setTeleportDuration(8);
        });
        Interaction hit=null;
        if (!a.housed()) {
            hit=w.spawn(at,Interaction.class,e->{
                e.setPersistent(false);
                e.setInteractionHeight(1.05f);
                e.setInteractionWidth(.95f);
                e.setResponsive(true);
            });
            targets.put(hit.getUniqueId(),a.id());
        }
        views.put(a.id(),new View(model,hit));
    }

    boolean occupied(FarmStructure s) {
        for (Animal a:store.all()) {
            if (!s.world().equals(a.world())) continue;
            if (s.bounds().contains(a.x()+.5,a.y()+.5,a.z()+.5)) return true;
            View v=views.get(a.id());
            if (v!=null && s.bounds().contains(v.model.getLocation().toVector())) return true;
        }
        return false;
    }

    private boolean clear(Block b) {
        var floor=b.getRelative(BlockFace.DOWN);
        return b.getType().isAir() && b.getRelative(BlockFace.UP).getType().isAir()
                && floor.getBlockData().isFaceSturdy(BlockFace.UP,BlockSupport.FULL)
                && floor.getType()!=Material.FARMLAND && !(floor.getState() instanceof TileState)
                && !crops.occupied(b) && !crops.occupied(floor);
    }

    void tick(World w,long tick) {
        if (tick%20!=0) return;
        long day=crops.currentElapsedDay();
        var players=w.getPlayers();
        for (var a:store.all()) {
            if (!w.getName().equals(a.world())) continue;
            if (day>a.day()) store.save(a,a.advance(day));
            boolean visible=w.isChunkLoaded(a.x()>>4,a.z()>>4) && players.stream().anyMatch(p->
                    Math.abs(p.getLocation().getX()-a.x())<48 && Math.abs(p.getLocation().getZ()-a.z())<48);
            var v=views.get(a.id());
            if (!visible || (v!=null && (!v.model.isValid() || (v.target!=null && !v.target.isValid())))) {
                hide(a.id());
                continue;
            }
            if (v==null) { show(w,a); continue; }
            if (a.housed() || ThreadLocalRandom.current().nextInt(3)!=0) continue;
            var origin=v.target.getLocation();
            var dir=List.of(BlockFace.EAST,BlockFace.WEST,BlockFace.NORTH,BlockFace.SOUTH).get(ThreadLocalRandom.current().nextInt(4));
            int nx=origin.getBlockX()+dir.getModX(),nz=origin.getBlockZ()+dir.getModZ();
            if (Math.abs(nx-a.x())>5 || Math.abs(nz-a.z())>5 || !w.isChunkLoaded(nx>>4,nz>>4)) continue;
            var plot=farms.plotAt(nx,nz);
            if (plot==null || plot.plotIndex()!=a.plot() || !clear(w.getBlockAt(nx,a.y(),nz))) continue;
            var next=new Location(w,nx+.5,a.y(),nz+.5);
            if (views.values().stream().anyMatch(o->o!=v && o.model.getWorld().equals(w)
                    && o.model.getLocation().distanceSquared(next)<1)) continue;
            next.setDirection(dir.getDirection());
            if (v.target.teleport(next)) v.model.teleport(next.clone().add(0,.5,0));
        }
    }

    private void note(Player p,String msg) { p.sendActionBar(Component.text(msg,NamedTextColor.YELLOW)); }

    boolean place(Player p,Block base,BlockFace face,FarmStructure home,ItemStack hand) {
        var type=FarmSupply.of(hand);
        if (type==null || !type.animal()) return false;
        if (!FarmCommand.canOpen(p) || p.getGameMode()==GameMode.SPECTATOR) return true;
        if (!type.accepts(home==null ? null : home.kind())) {
            note(p,type==FarmSupply.PIG ? "猪必须入住猪圈" : "请右键平地或对应的笼舍");
            return true;
        }
        if (home==null && (base==null || face!=BlockFace.UP || !clear(base.getRelative(BlockFace.UP)))) {
            note(p,"请右键空旷平地"); return true;
        }
        int x=home==null ? base.getX():home.x(), y=home==null ? base.getY()+1:home.y(), z=home==null ? base.getZ():home.z();
        var plot=farms.plotAt(x,z);
        if (!farms.isMember(plot,p.getUniqueId())) {note(p,"仅农场成员可放养");return true;}
        var a=new Animal(UUID.randomUUID(),p.getWorld().getName(),plot.plotIndex(),x,y,z,type,home!=null,
                crops.currentElapsedDay(),0,0);
        if (!store.save(null,a)) {note(p,"位置已占用、达到 24 只上限或存档失败");return true;}
        hand.setAmount(hand.getAmount()-1);
        note(p,"已安置"+type.label+"，手持饲料右键投喂");
        return true;
    }

    boolean housed(Player p,FarmStructure s) {
        var a=store.resident(s);
        if (a==null) note(p,s.kind().help);
        else care(p,a);
        return true;
    }

    @EventHandler public void interact(PlayerInteractEntityEvent e) {
        var id=targets.get(e.getRightClicked().getUniqueId());
        if (id==null) return;
        e.setCancelled(true);
        if (e.getHand()!=EquipmentSlot.HAND) return;
        var a=store.get(id);
        if (a!=null && e.getRightClicked().getLocation().distanceSquared(e.getPlayer().getLocation())<36)
            care(e.getPlayer(),a);
    }

    private void care(Player p,Animal previous) {
        var plot=farms.plotAt(previous.x(),previous.z());
        if (!farms.isEnabled() || !farms.isFarmWorld(p.getWorld()) || !FarmCommand.canOpen(p)
                || p.getGameMode()==GameMode.SPECTATOR || !farms.isMember(plot,p.getUniqueId())
                || plot.plotIndex()!=previous.plot() || !p.getWorld().getName().equals(previous.world())) return;
        Animal a=previous.advance(crops.currentElapsedDay());
        var hand=p.getInventory().getItemInMainHand();
        var food=FarmSupply.of(hand);
        if (food==FarmSupply.FEED && a.feed()<8) {
            int n=Math.min(8-a.feed(),p.isSneaking()?hand.getAmount():1);
            var next=a.withStock(a.feed()+n,a.goods());
            if (!store.save(previous,next)) {note(p,"投喂失败");return;}
            hand.setAmount(hand.getAmount()-n);
            note(p,a.type().label+" · 饲料 "+next.feed()+"/8 · 每日消耗 1 份");
        } else if (hand.getType().isAir() && a.goods()>0) {
            ItemStack item=reward(a);
            if (p.getInventory().firstEmpty()<0) {note(p,"请留出一格背包空间");return;}
            if (!store.save(previous,a.withStock(a.feed(),0))) {note(p,"存档失败");return;}
            p.getInventory().addItem(item);
            note(p,"已收取 "+a.goods()+" 份产物");
        } else if (hand.getType().isAir() && p.isSneaking()) {
            if (p.getInventory().firstEmpty()<0 || !store.save(previous,null)) {note(p,"无法收回，请检查背包");return;}
            hide(a.id());
            p.getInventory().addItem(a.type().item(1));
            if (a.feed()>0) p.getInventory().addItem(FarmSupply.FEED.item(a.feed())).values()
                    .forEach(v->p.getWorld().dropItemNaturally(p.getLocation(),v));
            note(p,"已收回"+a.type().label+"和剩余饲料");
        } else if (a.type()==FarmSupply.DOG) {
            note(p,"狗 · 饲料 "+a.feed()+"/8 · 陪伴动物，无产物 · 潜行空手收回");
        } else note(p,a.type().label+" · 饲料 "+a.feed()+"/8 · 产物 "+a.goods()+"/8 · 潜行空手收回");
    }

    private ItemStack reward(Animal a) {
        if (a.type()==FarmSupply.PIG) return FarmSupply.MANURE.item(a.goods());
        int value=switch(a.type()) {
            case CHICKEN -> 20;
            case DUCK -> 26;
            case GOOSE -> 32;
            default -> throw new IllegalArgumentException("无每日产物");
        };
        ItemStack item=FarmArtisanMenu.special("ranch",a.type().label+"蛋",
                "ranch_"+a.type().name().toLowerCase(Locale.ROOT)+"_egg",value);
        item.setAmount(a.goods());
        return item;
    }
}
