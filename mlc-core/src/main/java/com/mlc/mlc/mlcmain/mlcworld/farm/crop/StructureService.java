package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmStructure.Kind;

final class StructureService implements Listener {
    private final JavaPlugin plugin;
    private final FarmService farms;
    private final CropService crops;
    private final CropItemFactory items;
    private final StructureStore store;
    private final FarmStamina stamina;
    private final BukkitTask ticker;
    private final Map<FarmStructure,StructureDisplay> live = new HashMap<>();
    private final Map<UUID,StructureDisplay> ghosts = new HashMap<>();
    private final Map<UUID,Integer> turns = new HashMap<>();
    private long tick;
    final Workshop workshop;
    private final Ranch ranch;
    private boolean settled;

    StructureService(JavaPlugin plugin, FarmService farms, CropService crops, FarmStamina stamina) {
        this.plugin = plugin;
        this.farms = farms;
        this.crops = crops;
        this.stamina = stamina;
        items = crops.itemFactory();
        store = crops.database().structures;
        workshop = new Workshop(crops, farms);
        ranch = new Ranch(farms,crops);
        plugin.getServer().getPluginManager().registerEvents(ranch,plugin);
        plugin.getServer().getPluginManager().registerEvents(this,plugin);
        ticker = Bukkit.getScheduler().runTaskTimer(plugin,this::update,1,4);
    }

    void close() {
        ticker.cancel();
        ranch.close();
        HandlerList.unregisterAll(this);
        live.values().forEach(StructureDisplay::remove);
        ghosts.values().forEach(StructureDisplay::remove);
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Panel) p.closeInventory();
    }

    private boolean nearby(World world,FarmStructure s) {
        if (!world.getName().equals(s.world()) || !world.isChunkLoaded(s.x()>>4,s.z()>>4)) return false;
        for (Player p : world.getPlayers()) {
            Location loc = p.getLocation();
            if (Math.abs(loc.getX()-s.x())<80 && Math.abs(loc.getZ()-s.z())<80) return true;
        }
        return false;
    }

    private void update() {
        tick += 4;
        World world = farms.farmWorld();
        live.entrySet().removeIf(entry -> {
            if (farms.isEnabled() && world != null && entry.getValue().valid() && nearby(world,entry.getKey())) return false;
            entry.getValue().remove();
            return true;
        });
        if (world == null || !farms.isEnabled()) {
            ghosts.values().forEach(StructureDisplay::remove);
            ghosts.clear();
            return;
        }
        ranch.tick(world,tick);
        if (!settled) {
            workshop.daily(crops.currentElapsedDay());
            settled = true;
        }
        for (FarmStructure s : store.all()) {
            if (!live.containsKey(s) && nearby(world,s))
                live.put(s,new StructureDisplay(plugin,items,world,s,null));
        }
        for (var display : live.values()) display.animate(tick);
        for (Player p : world.getPlayers()) {
            if (tick % 20 == 0 && p.getOpenInventory().getTopInventory().getHolder() instanceof Panel panel
                    && panel.production()) {
                if (!valid(p,panel)) p.closeInventory();
                else if (panel.structure.kind()!=Kind.APIARY || tick%100==0) workshop.render(panel.inv,panel.structure,panel.selected);
            }
            Kind k = items.blueprintType(p.getInventory().getItemInMainHand());
            Block ground = k == null ? null : p.getTargetBlockExact(5);
            if (ground == null || p.isDead() || p.getGameMode()==GameMode.SPECTATOR) {
                clearGhost(p);
                continue;
            }
            FarmStructure s = plan(p,ground,k,0);
            var ghost = ghosts.get(p.getUniqueId());
            if (ghost == null || !ghost.building.equals(s) || !ghost.valid()) {
                clearGhost(p);
                ghost = new StructureDisplay(plugin,items,world,s,p);
                ghosts.put(p.getUniqueId(),ghost);
            }
            String problem = invalid(p,s);
            Color color = problem == null ? Color.LIME : Color.RED;
            ghost.tint(color);
            var dust = new Particle.DustOptions(color,1f);
            int r = k.radius;
            for (int i=-r;i<=r;i++) for (int sign : new int[]{-1,1}) {
                p.spawnParticle(Particle.DUST,s.x()+.5+i,s.y()+.08,s.z()+.5+sign*r,1,0,0,0,0,dust);
                if (Math.abs(i)<r) p.spawnParticle(Particle.DUST,s.x()+.5+sign*r,s.y()+.08,s.z()+.5+i,1,0,0,0,0,dust);
            }
            if (tick%20==0) notify(p,problem == null ? k.label+" · 右键建造 · 潜行右键旋转" : problem,problem==null);
        }
    }

    private void clearGhost(Player p) {
        var old = ghosts.remove(p.getUniqueId());
        if (old!=null) old.remove();
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        clearGhost(e.getPlayer());
        turns.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler public void change(PlayerChangedWorldEvent e) { clearGhost(e.getPlayer()); }

    private FarmStructure plan(Player p, Block base, Kind kind,long now) {
        return new FarmStructure(base.getWorld().getName(),base.getX(),base.getY()+1,base.getZ(),kind,
                turns.getOrDefault(p.getUniqueId(),0),p.getUniqueId(),now);
    }

    private boolean member(Player p,FarmStructure s) {
        if (!farms.isEnabled() || !farms.isFarmWorld(p.getWorld()) || !s.world().equals(p.getWorld().getName())
                || p.getGameMode()==GameMode.SPECTATOR) return false;
        var plot = farms.plotAt(s.x(),s.z());
        if (!farms.isMember(plot,p.getUniqueId())) return false;
        var area = farms.boundsOf(plot);
        int r = s.kind().radius;
        return area.contains(s.x()-r,s.z()-r) && area.contains(s.x()+r,s.z()+r);
    }

    private String invalid(Player player,FarmStructure s) {
        if (!member(player,s)) return "建筑必须完整位于自己或受信任的地皮内";
        World w = player.getWorld();
        int r = s.kind().radius;
        if (s.y()+s.kind().height>w.getMaxHeight()) return "上方超出高度限制";
        var db = crops.database();
        for (int x=s.x()-r;x<=s.x()+r;x++) for (int z=s.z()-r;z<=s.z()+r;z++) {
            if (!w.isChunkLoaded(x>>4,z>>4)) return "请靠近建筑地基";
            Block base = w.getBlockAt(x,s.y()-1,z);
            if (!base.getBlockData().isFaceSturdy(BlockFace.UP,BlockSupport.FULL)
                    || base.getType()==Material.FARMLAND || base.getState() instanceof org.bukkit.block.TileState
                    || crops.occupied(base)) return "需要平整、完整的 "+(2*r+1)+"×"+(2*r+1)+" 地基";
            for (int y=s.y();y<s.y()+s.kind().height;y++) {
                Block cell=w.getBlockAt(x,y,z);
                if (!cell.getType().isAir() || crops.occupied(cell) || db.get(x,y-1,z)!=null)
                    return "此处有方块、作物或其他设施";
            }
        }
        if (ranch.occupied(s)) return "地基上有动物，请先移走";
        for (Player other : w.getPlayers())
            if (other.getGameMode()!=GameMode.SPECTATOR && s.bounds().overlaps(other.getBoundingBox()))
                return "请先离开建筑占地范围";
        return null;
    }

    private static void notify(Player p,String text,boolean ok) {
        p.sendActionBar(Component.text(text,ok ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
    }

    private FarmStructure at(Block b) {
        return store.at(b.getWorld().getName(),b.getX(),b.getY(),b.getZ());
    }

    private FarmStructure target(Player p,Block clicked) {
        if (store.all().isEmpty()) return null;
        Location eye=p.getEyeLocation();
        var dir=eye.getDirection().multiply(.125);
        for(int i=0;i<40;i++) {
            eye.add(dir);
            if (!eye.getBlock().isPassable()) break;
            FarmStructure s=at(eye.getBlock());
            if (s!=null && s.hits(eye.toVector())) return s;
        }
        return clicked == null ? null : store.at(clicked.getWorld().getName(),
                clicked.getX(),clicked.getY()+1,clicked.getZ());
    }

    boolean interact(PlayerInteractEvent event,boolean hoe) {
        Player p=event.getPlayer();
        if (!farms.isEnabled() || !farms.isFarmWorld(p.getWorld())) return false;
        boolean right=event.getAction()==Action.RIGHT_CLICK_BLOCK || event.getAction()==Action.RIGHT_CLICK_AIR;
        boolean left=event.getAction()==Action.LEFT_CLICK_BLOCK || event.getAction()==Action.LEFT_CLICK_AIR;
        if (!right && !(left && hoe)) return false;
        ItemStack hand=p.getInventory().getItemInMainHand();
        Kind k=items.blueprintType(hand);
        Block base=event.getClickedBlock();
        if (base!=null && event.useInteractedBlock()==Event.Result.DENY) return false;
        if (base!=null && base.getLocation().add(.5,.5,.5).distanceSquared(p.getEyeLocation())>42) return false;
        if (k!=null && right) {
            if (p.isSneaking()) {
                turns.compute(p.getUniqueId(),(id,old)->old==null ? 1 : (old+1)%4);
                clearGhost(p);
                notify(p,"已旋转 90°",true);
            } else if (base==null || event.getBlockFace()!=BlockFace.UP) {
                notify(p,"请对准地基中心的上表面",false);
            } else {
                FarmStructure s=plan(p,base,k,System.currentTimeMillis());
                String reason=invalid(p,s);
                if (reason!=null) notify(p,reason,false);
                else if (!store.add(s, crops.currentElapsedDay())) notify(p,"建造失败，蓝图已保留",false);
                else {
                    if (p.getGameMode()!=GameMode.CREATIVE) hand.setAmount(hand.getAmount()-1);
                    clearGhost(p);
                    notify(p,k.label+"已建成 · "+k.help,true);
                }
            }
            return true;
        }
        FarmStructure s=target(p,base);
        if (right && (s==null || s.kind().housing()) && ranch.place(p,base,event.getBlockFace(),s,hand)) return true;
        if (s==null) return false;
        if (!member(p,s)) { notify(p,"仅农场成员可操作建筑",false); return true; }
        if (hoe && p.isSneaking()) open(p,s,true);
        else if (right && !hoe) {
            if (s.kind().housing()) return ranch.housed(p,s);
            if (s.kind()!=Kind.WELL && !FarmCommand.canOpen(p)) notify(p,"暂时没有工坊权限",false);
            else if (s.kind()!=Kind.WELL || hand.getType().isAir()) open(p,s,false);
            else use(p,s,hand,p.getInventory().getHeldItemSlot());
        } else notify(p,"持锄头潜行点击可回收"+s.kind().label,false);
        return true;
    }

    private void useInventory(Player p, FarmStructure s) {
        for (int slot=0;slot<36;slot++) {
            ItemStack item=p.getInventory().getItem(slot);
            if (CropItemFactory.TOOL_WATERING_CAN.equals(items.toolId(item)) && items.getWaterLevel(item)<items.canCapacity(item)) {
                use(p,s,item,slot);
                return;
            }
        }
        notify(p,"背包没有待补水的农场水壶",false);
    }

    private void use(Player p,FarmStructure s,ItemStack hand,int slot) {
        if (s.kind()==Kind.WELL && CropItemFactory.TOOL_WATERING_CAN.equals(items.toolId(hand))) {
            if (slot==p.getInventory().getHeldItemSlot()) CropService.refillCan(p,items,hand);
            else {
                items.setWaterLevel(hand,items.canCapacity(hand));
                p.getInventory().setItem(slot,hand);
                p.playSound(p.getLocation(),Sound.ITEM_BUCKET_FILL,.7f,1.2f);
                notify(p,"已补满背包中的水壶",true);
            }
            if (live.containsKey(s)) live.get(s).lift(tick);
            return;
        }
        notify(p,s.kind().help,false);
    }

    private static void give(Player p,ItemStack item) {
        p.getInventory().addItem(item).values().forEach(rest->p.getWorld().dropItemNaturally(p.getLocation(),rest));
    }

    private final class Panel implements InventoryHolder {
        final FarmStructure structure;
        final UUID viewer;
        final Inventory inv;
        final boolean remove;
        FarmFertilizer selected = FarmFertilizer.QUALITY;
        Panel(Player p,FarmStructure s,boolean remove) {
            this.structure=s;
            this.viewer=p.getUniqueId();
            this.remove=remove;
            inv=Bukkit.createInventory(this,27,FarmMenuSkin.STRUCTURE.title(p,27,s.kind().label+(remove?" · 确认回收":" · 设施")));
        }
        boolean production() { return !remove && structure.kind()!=Kind.WELL; }
        @Override public @NotNull Inventory getInventory() { return inv; }
    }

    private ItemStack button(String id,String text) {
        ItemStack stack=items.createDisplayModelItem("mlc:crops/"+id);
        stack.editMeta(meta->meta.itemName(Component.text(text,NamedTextColor.GOLD)));
        return stack;
    }

    private void open(Player p,FarmStructure s,boolean remove) {
        Panel panel=new Panel(p,s,remove);
        panel.inv.setItem(11,button("farm_icon_close","关闭"));
        ItemStack machine = items.createDisplayModelItem(s.kind().icon());
        machine.editMeta(meta -> meta.itemName(Component.text(s.kind().label + " · " + s.kind().size(), NamedTextColor.GOLD)));
        panel.inv.setItem(13, machine);
        if (panel.production()) workshop.render(panel.inv,s,panel.selected);
        else panel.inv.setItem(15,button(remove?"farm_icon_done":"watering_can",
                remove?"确认拆除，返还蓝图":"补满背包中的一把水壶"));
        p.openInventory(panel.inv);
    }

    private boolean valid(Player p, Panel pane) {
        FarmStructure s = pane.structure;
        return p.isOnline() && p.getUniqueId().equals(pane.viewer)
                && p.getOpenInventory().getTopInventory().getHolder()==pane
                && member(p,s) && s.equals(store.at(s.world(),s.x(),s.y(),s.z()))
                && (!pane.production() || FarmCommand.canOpen(p))
                && p.getLocation().distanceSquared(new Location(p.getWorld(),s.x()+.5,s.y(),s.z()+.5))
                <= (pane.production() ? 49 : 100);
    }

    private void enqueue(Player p, Panel pane, int slot, ItemStack source, boolean batch) {
        ItemStack expected = source == null ? null : source.clone();
        Bukkit.getScheduler().runTask(plugin,()->{
            if (!valid(p,pane)) return;
            ItemStack current = slot < 0 ? p.getItemOnCursor() : p.getInventory().getItem(slot);
            if (slot == -2 ? !current.getType().isAir() : !Objects.equals(expected,current)) return;
            workshop.submit(p,pane.structure,slot,batch,pane.selected);
            workshop.render(pane.inv,pane.structure,pane.selected);
        });
    }

    @EventHandler(ignoreCancelled=true) public void drag(InventoryDragEvent e) {
        if (!(e.getInventory().getHolder() instanceof Panel pane)) return;
        e.setCancelled(true);
        if (pane.production() && e.getRawSlots().equals(Set.of(13)) && e.getWhoClicked() instanceof Player p)
            enqueue(p,pane,-1,e.getOldCursor(),true);
    }

    @EventHandler(ignoreCancelled=true) public void click(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Panel pane)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.getUniqueId().equals(pane.viewer)) return;
        int raw = e.getRawSlot();
        boolean normal = e.getClick()==ClickType.LEFT || e.getClick()==ClickType.RIGHT;
        if (pane.production() && raw >= pane.inv.getSize() && e.getClickedInventory() instanceof PlayerInventory) {
            if ((e.getClick()==ClickType.SHIFT_LEFT || e.getClick()==ClickType.SHIFT_RIGHT) && e.getSlot()>=0 && e.getSlot()<36)
                enqueue(p,pane,e.getSlot(),e.getCurrentItem(),true);
            else if (normal) e.setCancelled(false);
            return;
        }
        if (pane.production() && raw==13 && normal) {
            enqueue(p,pane,p.getItemOnCursor().getType().isAir() ? -2 : -1,p.getItemOnCursor(),e.isRightClick());
            return;
        }
        boolean cycle = pane.production() && pane.structure.kind()==Kind.COMPOSTER
                && raw==15 && e.getClick()==ClickType.RIGHT;
        if (!cycle && (e.getClick()!=ClickType.LEFT || (raw!=11 && raw!=15))) return;
        Bukkit.getScheduler().runTask(plugin,()->{
            if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder()!=pane) return;
            FarmStructure s=pane.structure;
            if (raw==11 || !valid(p,pane)) {
                p.closeInventory();
                return;
            }
            if (pane.production()) {
                if (cycle) {
                    var recipes = FarmFertilizer.values();
                    pane.selected = recipes[(pane.selected.ordinal()+1)%recipes.length];
                } else workshop.claim(p,s);
                workshop.render(pane.inv,s,pane.selected);
                return;
            }
            p.closeInventory();
            if (!pane.remove) { useInventory(p,s); return; }
            if (s.kind().housing() && crops.database().livestock.resident(s)!=null) {
                notify(p,"请先潜行空手右键收回动物",false);
                return;
            }
            if (!store.queue(s).orders().isEmpty()) {
                notify(p,"请等加工完成并领完所有成品后再回收",false);
                return;
            }
            if (!CropItemFactory.TOOL_HOE.equals(items.toolId(p.getInventory().getItemInMainHand()))) return;
            int cost=farms.config().stamina().till();
            if (!stamina.canWork(p,cost) || !store.remove(s)) return;
            var display=live.remove(s);
            if (display!=null) display.remove();
            give(p,items.blueprint(s.kind()));
            stamina.finish(p,cost,Component.text("已回收"+s.kind().label,NamedTextColor.GREEN));
        });
    }

    @EventHandler(ignoreCancelled=true) public void move(PlayerMoveEvent e) {
        Player p=e.getPlayer();
        if (store.all().isEmpty() || !farms.isEnabled() || !farms.isFarmWorld(p.getWorld()) || p.getGameMode()==GameMode.SPECTATOR
                || !e.hasChangedPosition()) return;
        Location to=e.getTo();
        BoundingBox dest=p.getBoundingBox().clone().shift(to.toVector().subtract(p.getLocation().toVector()));
        BoundingBox previous=dest.clone().shift(e.getFrom().toVector().subtract(to.toVector()));
        for (int x=dest.getMin().getBlockX();x<=dest.getMax().getBlockX();x++)
            for (int z=dest.getMin().getBlockZ();z<=dest.getMax().getBlockZ();z++) {
                for (int y=to.getBlockY();y<=dest.getMax().getBlockY();y++) {
                    var s=store.at(p.getWorld().getName(),x,y,z);
                    if (s!=null && s.solid().overlaps(dest) && !s.solid().overlaps(previous)) {
                        e.setCancelled(true);
                        return;
                    }
                }
            }
    }

    private boolean protectedCell(Block b) {
        return !store.all().isEmpty() && (at(b)!=null || store.at(b.getWorld().getName(),b.getX(),b.getY()+1,b.getZ())!=null);
    }

    @EventHandler(ignoreCancelled=true) public void growTree(org.bukkit.event.world.StructureGrowEvent e) {
        if (e.getBlocks().stream().anyMatch(state -> protectedCell(state.getBlock()))) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void fall(org.bukkit.event.entity.EntityChangeBlockEvent e) {
        if (protectedCell(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void burn(BlockBurnEvent e) {
        if (protectedCell(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void flow(BlockFromToEvent e) {
        if (protectedCell(e.getToBlock())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void bucket(PlayerBucketEmptyEvent e) {
        if (protectedCell(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void grow(BlockGrowEvent e) {
        if (protectedCell(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void extend(BlockPistonExtendEvent e) {
        if (protectedCell(e.getBlock().getRelative(e.getDirection())) || e.getBlocks().stream()
                .anyMatch(b->protectedCell(b)||protectedCell(b.getRelative(e.getDirection())))) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void retract(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b->protectedCell(b)||protectedCell(b.getRelative(e.getDirection()))
                || protectedCell(b.getRelative(e.getDirection().getOppositeFace())))) e.setCancelled(true);
    }
}
