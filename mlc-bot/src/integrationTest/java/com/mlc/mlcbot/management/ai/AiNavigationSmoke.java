package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.management.bot.BotManager;
import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.navigation.BotNavigator.Cell;
import com.mlc.mlcbot.navigation.BotNavigator.Action;
import java.util.List;
import java.util.Map;
import org.bukkit.*;
import org.bukkit.block.data.type.Ladder;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class AiNavigationSmoke extends JavaPlugin implements org.bukkit.event.Listener {
    BotManager manager; Player bot; AiBody body; BotNavigator navigator; World world;
    long tick; int phase; long phaseTick; boolean failed; int deniedBreaks, deniedPlacements;
    AiBody.TaskResult lastResult;
    AiPlayers comboPlayers; Player comboBot; volatile int comboChats;
    org.bukkit.entity.Entity killerProbe; java.util.UUID defeatedId;
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                world = Bukkit.getWorlds().getFirst();
                world.getChunkAt(0,0).load();
                for (int x = 0; x <= 12; x++) for (int z = 0; z <= 6; z++) {
                    world.getBlockAt(x, 155, z).setType(Material.STONE, false);
                    for (int y = 156; y <= 162; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
                manager = new BotManager(this);
                startPhase();
                Bukkit.getScheduler().runTaskTimer(this, () -> {
                    if (failed) return;
                    try { tick++; var result = body.tick(tick); phaseTick++; if (result != null) { lastResult = result; getLogger().info("NAV_RESULT " + result); } checkPhase(); }
                    catch (Throwable error) { fail(error); }
                }, 1, 1);
            } catch (Throwable error) { fail(error); }
        }, 30);
    }
    void startPhase() throws Exception {
        if (bot != null) manager.removeBot(bot.getUniqueId());
        phaseTick = 0; deniedBreaks = 0; deniedPlacements = 0; lastResult = null;
        for (int x = 0; x <= 10; x++) {
            world.getBlockAt(x,155,2).setType(Material.STONE, false);
            for (int y=156;y<=161;y++) world.getBlockAt(x,y,2).setType(Material.AIR,false);
        }
        world.getNearbyEntities(new Location(world, 2.5, 156, 2.5), 1, 2, 1).stream()
                .filter(entity -> entity instanceof org.bukkit.entity.Item || entity instanceof org.bukkit.entity.ExperienceOrb)
                .forEach(org.bukkit.entity.Entity::remove);
        bot = manager.spawnAi(new Location(world, 2.5, 156, 2.5), "NavProbe" + phase);
        bot.getInventory().addItem(new ItemStack(Material.COBBLESTONE, 32), new ItemStack(Material.IRON_PICKAXE, 1));
        body = new AiBody(new EmbeddedAiPlayer(manager.aiHandle(bot.getUniqueId())), manager);
        var field = AiBody.class.getDeclaredField("navigator"); field.setAccessible(true); navigator = (BotNavigator)field.get(body);
        switch (phase) {
            case 0 -> {
                world.getBlockAt(3,156,2).setType(Material.DIRT, false);
                world.getBlockAt(3,157,2).setType(Material.DIRT, false);
                body.move(new Location(world,6.5,156,2.5), tick);
                Cell obstacle = new Cell(3,156,2), goal = new Cell(6,156,2);
                navigator.followRoute(List.of(obstacle, new Cell(4,156,2), new Cell(5,156,2), goal), goal, tick, Map.of(obstacle,Action.MINE));
            }
            case 1 -> {
                world.getBlockAt(3,155,2).setType(Material.AIR, false);
                body.move(new Location(world,6.5,156,2.5), tick);
                Cell gap = new Cell(3,156,2), goal = new Cell(6,156,2);
                navigator.followRoute(List.of(gap,new Cell(4,156,2),new Cell(5,156,2),goal),goal,tick,Map.of(gap,Action.BRIDGE));
            }
            case 2 -> {
                body.move(new Location(world,2.5,159,2.5), tick);
                Cell one = new Cell(2,157,2), two = new Cell(2,158,2), three = new Cell(2,159,2);
                navigator.followRoute(List.of(one,two,three),three,tick,Map.of(one,Action.PILLAR,two,Action.PILLAR,three,Action.PILLAR));
            }
            case 3 -> {
                for (int x=3;x<=5;x++) world.getBlockAt(x,155,2).setType(Material.AIR,false);
                body.move(new Location(world,6.5,156,2.5), tick);
                Cell goal = new Cell(6,156,2);
                navigator.followRoute(List.of(goal),goal,tick,Map.of(goal,Action.PARKOUR));
            }
            case 4 -> {
                for (int y=156;y<=159;y++) {
                    world.getBlockAt(1,y,2).setType(Material.STONE,false);
                    BlockFace face = BlockFace.EAST;
                    var ladder = (Ladder) Bukkit.createBlockData(Material.LADDER); ladder.setFacing(face);
                    world.getBlockAt(2,y,2).setBlockData(ladder,false);
                }
                body.move(new Location(world,2.5,159,2.5),tick);
                Cell one=new Cell(2,157,2), two=new Cell(2,158,2), three=new Cell(2,159,2);
                navigator.followRoute(List.of(one,two,three),three,tick,Map.of(one,Action.CLIMB,two,Action.CLIMB,three,Action.CLIMB));
            }
            case 5 -> {
                world.getBlockAt(3,156,2).setType(Material.DIRT, false);
                body.move(new Location(world,6.5,156,2.5), tick);
                Cell obstacle = new Cell(3,156,2), goal = new Cell(6,156,2);
                navigator.followRoute(List.of(obstacle,new Cell(4,156,2),goal),goal,tick,Map.of(obstacle,Action.MINE));
            }
            case 6 -> {
                world.getBlockAt(3,155,2).setType(Material.AIR,false);
                body.move(new Location(world,6.5,156,2.5), tick);
                Cell gap = new Cell(3,156,2), goal = new Cell(6,156,2);
                navigator.followRoute(List.of(gap,new Cell(4,156,2),goal),goal,tick,Map.of(gap,Action.BRIDGE));
            }
            case 7 -> {
                for (int x=0;x<=12;x++) for (int y=156;y<=164;y++) {
                    world.getBlockAt(x,y,1).setType(Material.BEDROCK,false);
                    world.getBlockAt(x,y,3).setType(Material.BEDROCK,false);
                }
                for (int y=156;y<=164;y++) {
                    world.getBlockAt(0,y,2).setType(Material.BEDROCK,false);
                    world.getBlockAt(4,y,2).setType(Material.BEDROCK,false);
                }
                world.getBlockAt(4,156,2).setType(Material.DIRT,false);
                world.getBlockAt(4,157,2).setType(Material.DIRT,false);
                body.move(new Location(world,7.5,156,2.5),tick);
            }
            case 8 -> {
                for (int x=0;x<=12;x++) for (int z=0;z<=6;z++) for (int y=156;y<=164;y++) world.getBlockAt(x,y,z).setType(Material.AIR,false);
                for (int x=3;x<=6;x++) for (int z=0;z<=6;z++) world.getBlockAt(x,155,z).setType(Material.AIR,false);
                body.move(new Location(world,8.5,156,2.5),tick);
            }
            case 9 -> {
                world.getBlockAt(3,155,2).setType(Material.AIR,false);
                for (int x=4;x<=7;x++) world.getBlockAt(x,156,2).setType(Material.STONE,false);
                body.move(new Location(world,6.5,157,2.5),tick);
                Cell landing = new Cell(4,157,2), goal = new Cell(6,157,2);
                navigator.followRoute(List.of(landing,new Cell(5,157,2),goal),goal,tick,Map.of(landing,Action.PARKOUR));
            }
            case 10 -> {
                for (int x=3;x<=7;x++) world.getBlockAt(x,155,2).setType(Material.AIR,false);
                for (int x=4;x<=7;x++) world.getBlockAt(x,154,2).setType(Material.STONE,false);
                body.move(new Location(world,6.5,155,2.5),tick);
                Cell landing = new Cell(4,155,2), goal = new Cell(6,155,2);
                navigator.followRoute(List.of(landing,new Cell(5,155,2),goal),goal,tick,Map.of(landing,Action.PARKOUR));
            }
            case 11, 12, 13 -> {
                for (int x=0;x<=10;x++) for (int z=0;z<=6;z++) {
                    world.getBlockAt(x,152,z).setType(Material.STONE,false);
                    for (int y=153;y<=159;y++) world.getBlockAt(x,y,z).setType(Material.AIR,false);
                    if (x<=5) for (int y=153;y<=156;y++) world.getBlockAt(x,y,z).setType(Material.WATER,false);
                    else for (int y=153;y<=155;y++) world.getBlockAt(x,y,z).setType(Material.STONE,false);
                }
                bot.teleport(new Location(world,2.5,153,2.5));
                if (phase == 13) {
                    world.getBlockAt(8,156,2).setType(Material.OAK_LOG,false);
                    body.gather(new AiPerception.BlockSeen("OAK_LOG",8,156,2,6,"EAST",true),true,tick);
                } else body.move(phase == 11 ? new Location(world,5.5,153,2.5) : new Location(world,8.5,156,2.5),tick);
            }
            case 14 -> {
                for (int x=0;x<=10;x++) for (int z=0;z<=6;z++) {
                    world.getBlockAt(x,155,z).setType(Material.STONE,false);
                    for (int y=156;y<=160;y++) world.getBlockAt(x,y,z).setType(Material.AIR,false);
                }
                world.getBlockAt(1,156,1).setType(Material.STONE,false);
                String error = body.buildShelter(tick);
                if (error != null) throw new AssertionError("shelter alternate site rejected: " + error);
            }
            case 15 -> {
                world.getBlockAt(3,156,2).setType(Material.FURNACE,false);
                bot.getInventory().addItem(new ItemStack(Material.IRON_ORE, 2), new ItemStack(Material.COAL, 2));
                String result = AiWorldActions.stepSmelting(new EmbeddedAiPlayer(manager.aiHandle(bot.getUniqueId())),
                        world.getBlockAt(3,156,2), Material.IRON_ORE, Material.COAL, 2, false);
                if (!"SMELTING_IN_PROGRESS".equals(result)) throw new AssertionError("smelting setup: " + result);
            }
            case 16, 17, 18, 19, 24, 25 -> {
                for (int x=0;x<=10;x++) for (int z=0;z<=6;z++) {
                    world.getBlockAt(x,152,z).setType(Material.STONE,false);
                    for (int y=153;y<=156;y++) world.getBlockAt(x,y,z).setType(
                            x == 0 || x == 10 || z == 0 || z == 6 ? Material.BEDROCK : Material.WATER,false);
                    world.getBlockAt(x,157,z).setType(Material.BEDROCK,false);
                    world.getBlockAt(x,158,z).setType(Material.AIR,false);
                }
                if (phase == 16) for (int x=6;x<=7;x++) for (int z=2;z<=3;z++) world.getBlockAt(x,157,z).setType(Material.AIR,false);
                if (phase == 18 || phase == 19 || phase == 25) {
                    world.getBlockAt(2,157,2).setType(Material.DIRT,false);
                    bot.getInventory().addItem(new ItemStack(Material.IRON_SHOVEL, 1));
                }
                if (phase == 24) world.getBlockAt(2,157,2).setType(Material.ICE,false);
                if (phase == 25) world.getBlockAt(3,157,2).setType(Material.LAVA,false);
                bot.teleport(new Location(world,2.5,153,2.5)); bot.setRemainingAir(200);
                body.surface(tick);
            }
            case 20 -> {
                manager.setAiChunkLoading(bot.getUniqueId(), false);
                if (manager.aiHandle(bot.getUniqueId()).moonrise$getChunkLoader() != null)
                    throw new AssertionError("sleep retained the player chunk loader");
                manager.setAiChunkLoading(bot.getUniqueId(), true);
                if (manager.aiHandle(bot.getUniqueId()).moonrise$getChunkLoader() == null)
                    throw new AssertionError("wake failed to restore player chunk loader");
            }
            case 21, 22 -> {
                for (int x=2;x<=5;x++) for (int z=1;z<=4;z++) {
                    world.getBlockAt(x,155,z).setType(Material.STONE,false);
                    for (int y=156;y<=158;y++) world.getBlockAt(x,y,z).setType(Material.AIR,false);
                }
                var leverBlock = world.getBlockAt(3,156,2);
                var lever = (org.bukkit.block.data.type.Switch) Bukkit.createBlockData(Material.LEVER);
                lever.setFace(org.bukkit.block.data.type.Switch.Face.FLOOR);
                leverBlock.setBlockData(lever,false);
                String result = AiWorldActions.interactSwitch(this, bot, leverBlock);
                if (phase == 22) {
                    if (!"INTERACTION_PROTECTED".equals(result) || ((org.bukkit.block.data.Powerable)leverBlock.getBlockData()).isPowered())
                        throw new AssertionError("protected interaction was not rejected");
                } else {
                    if (result != null || !((org.bukkit.block.data.Powerable)leverBlock.getBlockData()).isPowered())
                        throw new AssertionError("lever interaction failed: " + result);
                    var buttonBlock = world.getBlockAt(3,156,3);
                    var button = (org.bukkit.block.data.type.Switch) Bukkit.createBlockData(Material.OAK_BUTTON);
                    button.setFace(org.bukkit.block.data.type.Switch.Face.FLOOR);
                    buttonBlock.setBlockData(button,false);
                    if (AiWorldActions.interactSwitch(this, bot, buttonBlock) != null
                            || !((org.bukkit.block.data.Powerable)buttonBlock.getBlockData()).isPowered())
                        throw new AssertionError("button interaction failed");
                    var gate = world.getBlockAt(4,156,2); gate.setType(Material.OAK_FENCE_GATE,false);
                    if (AiWorldActions.interactSwitch(this, bot, gate) != null
                            || !((org.bukkit.block.data.Openable)gate.getBlockData()).isOpen()) throw new AssertionError("gate interaction failed");
                    var lower = world.getBlockAt(5,156,2); var upper = world.getBlockAt(5,157,2);
                    var door = (org.bukkit.block.data.type.Door) Bukkit.createBlockData(Material.OAK_DOOR);
                    door.setHalf(org.bukkit.block.data.Bisected.Half.BOTTOM); lower.setBlockData(door,false);
                    door.setHalf(org.bukkit.block.data.Bisected.Half.TOP); upper.setBlockData(door,false);
                    if (AiWorldActions.interactSwitch(this, bot, lower) != null
                            || !((org.bukkit.block.data.type.Door)lower.getBlockData()).isOpen()
                            || !((org.bukkit.block.data.type.Door)upper.getBlockData()).isOpen()) throw new AssertionError("door halves did not open");
                }
            }
            case 23 -> {
                AiPersistence state = new AiPersistence(this);
                state.capture(bot, bot.getLocation()); state.modes(bot.getName(), true, false, true, false);
                state.save(); state.close(); bot.getInventory().clear();
                AiPersistence restored = new AiPersistence(this);
                if (!restored.contains(bot.getName()) || restored.mode(bot.getName(), "collect-drops", true))
                    throw new AssertionError("runtime state or mode missing");
                restored.apply(bot.getName().toLowerCase(java.util.Locale.ROOT), bot);
                restored.close();
                if (!bot.getInventory().contains(Material.IRON_PICKAXE)) throw new AssertionError("inventory failed to round-trip");
            }
            case 26 -> {
                for (int x=0;x<=10;x++) for (int z=0;z<=6;z++) {
                    world.getBlockAt(x,155,z).setType(Material.STONE,false);
                    for (int y=156;y<=159;y++) world.getBlockAt(x,y,z).setType(Material.AIR,false);
                }
                var config = new org.bukkit.configuration.file.YamlConfiguration();
                config.set("module.enabled", true); config.set("privacy.send-coordinates", true);
                config.set("lifecycle.sleep-after-seconds", 0);
                config.set("persona.base-think-delay-ms", 0); config.set("persona.typing-speed-ms-per-char", 0);
                com.mlc.mlcbot.data.AiConfigRepository repository = new com.mlc.mlcbot.data.AiConfigRepository() {
                    public org.bukkit.configuration.file.YamlConfiguration loadInitial() { return config; }
                    public org.bukkit.configuration.file.YamlConfiguration reload() { return config; }
                };
                comboPlayers = new AiPlayers(this, manager, new com.mlc.mlcbot.data.AiMemory(getDataFolder().toPath()), repository);
                comboPlayers.removeAll();
                comboBot = comboPlayers.spawn(new Location(world,4.5,156,4.5), "ComboProbe");
                var stateField = AiPlayers.class.getDeclaredField("bots"); stateField.setAccessible(true);
                Object state = ((java.util.Map<?,?>)stateField.get(comboPlayers)).get(comboBot.getUniqueId());
                var method = AiPlayers.class.getDeclaredMethod("complete", state.getClass(), long.class, String.class,
                        java.util.UUID.class, String.class, boolean.class, boolean.class, java.util.List.class, Exception.class);
                method.setAccessible(true);
                var chat = new com.google.gson.JsonObject(); var messages = new com.google.gson.JsonArray();
                messages.add("准备出发"); chat.add("messages",messages);
                var firstMove = new com.google.gson.JsonObject(); firstMove.addProperty("target_type","COORDS"); firstMove.addProperty("identifier","8,156,4");
                var secondMove = new com.google.gson.JsonObject(); secondMove.addProperty("target_type","COORDS"); secondMove.addProperty("identifier","1,156,4");
                method.invoke(comboPlayers, state, 0L, "test", null, null, false, false,
                        java.util.List.of(new AiPlayers.AiIntent("chat_reply",chat),
                                new AiPlayers.AiIntent("move_to_target",firstMove), new AiPlayers.AiIntent("move_to_target",secondMove)), null);
            }
            case 27 -> {
                defeatedId = comboBot.getUniqueId();
                var killer = new com.mlc.mlcbot.nms.BotPlayer(this, new Location(world,1.5,156,4.5),
                        "HumanProbe", com.mlc.mlcbot.nms.BotSkin.DEFAULT, false);
                killer.level().addNewPlayer(killer); killerProbe = killer.getBukkitEntity();
                comboBot.damage(100, killerProbe);
            }
            case 28, 29 -> {
                var block = world.getBlockAt(3,156,2); block.setType(Material.FURNACE,false);
                var furnace = (org.bukkit.block.Furnace) block.getState();
                furnace.getInventory().setSmelting(new ItemStack(Material.IRON_ORE, 3));
                furnace.getInventory().setFuel(new ItemStack(Material.COAL, 4));
                furnace.getInventory().setResult(new ItemStack(Material.IRON_INGOT, 2));
                String inspected = AiWorldActions.inspectFurnace(bot, block);
                if (phase == 29) {
                    if (!"FURNACE_PROTECTED".equals(inspected)) throw new AssertionError("inspection bypassed protection: " + inspected);
                } else {
                    var info = com.google.gson.JsonParser.parseString(inspected.substring(inspected.indexOf('|') + 1)).getAsJsonObject();
                    if (!"IRON_ORE x3".equals(info.get("input").getAsString()) || !"COAL x4".equals(info.get("fuel").getAsString())
                            || !"IRON_INGOT x2".equals(info.get("output").getAsString())) throw new AssertionError("incorrect furnace contents " + info);
                    body.smelt(Material.IRON_ORE, Material.COAL, 1, block.getLocation().add(.5,.5,.5), tick);
                }
            }
            case 30 -> {
                for (int x=0;x<=10;x++) for (int z=0;z<=6;z++) {
                    world.getBlockAt(x,155,z).setType(Material.STONE,false);
                    for (int y=156;y<=160;y++) world.getBlockAt(x,y,z).setType(Material.AIR,false);
                }
                bot.teleport(new Location(world,2.5,156,2.5,0,0));
                world.getBlockAt(2,157,4).setType(Material.STONE,false);
                world.getBlockAt(2,157,5).setType(Material.DIAMOND_BLOCK,false);
                world.getBlockAt(2,157,0).setType(Material.GOLD_BLOCK,false);
                world.getBlockAt(4,157,4).setType(Material.EMERALD_BLOCK,false);
                world.getBlockAt(3,157,4).setType(Material.WATER,false);
                world.getBlockAt(4,157,3).setType(Material.WATER,false);
                long before = System.nanoTime();
                var snapshot = AiPerception.capture(bot, "IDLE", 6);
                long millis = (System.nanoTime()-before)/1_000_000;
                getLogger().info("VISION_SCAN ms=" + millis + " blocks=" + snapshot.blocks().size());
                if (snapshot.blocks().stream().noneMatch(b -> b.material().equals("STONE") && b.x()==2 && b.y()==157 && b.z()==4)) throw new AssertionError("front block missing");
                if (snapshot.blocks().stream().anyMatch(b -> b.material().equals("GOLD_BLOCK") || b.material().equals("DIAMOND_BLOCK"))) throw new AssertionError("behind/occluded block leaked");
                var wet = snapshot.blocks().stream().filter(b -> b.material().equals("EMERALD_BLOCK")).findFirst().orElseThrow(() -> new AssertionError("underwater block missing"));
                if (!wet.underwater()) throw new AssertionError("underwater face not marked");
                body.turn(180,0);
                var turned = AiPerception.capture(bot, "IDLE", 6);
                if (turned.blocks().stream().noneMatch(b -> b.material().equals("GOLD_BLOCK"))) throw new AssertionError("turn did not update view");
                if (turned.blocks().stream().anyMatch(b -> b.material().equals("DIAMOND_BLOCK"))) throw new AssertionError("behind block remained visible");
                world.getBlockAt(2,160,2).setType(Material.STONE,false);
                body.turn(0,-90);
                var upward = AiPerception.capture(bot, "IDLE", 6);
                if (upward.blocks().stream().noneMatch(b -> b.x()==2 && b.y()==160 && b.z()==2)) throw new AssertionError("block above missing");
                if (upward.blocks().stream().anyMatch(b -> b.x()==2 && b.y()==155 && b.z()==2)) throw new AssertionError("block behind vertical gaze leaked");
                body.turn(0,90);
                var json = com.google.gson.JsonParser.parseString(AiPromptAssembler.snapshot(turned,false)).getAsJsonObject();
                if (!json.getAsJsonObject("self").has("yaw_degrees") || !json.getAsJsonObject("self").has("facing")) throw new AssertionError("facing missing");
                before = System.nanoTime(); var large = AiPerception.capture(bot, "IDLE", 24);
                getLogger().info("VISION_SCAN_24 ms=" + (System.nanoTime()-before)/1_000_000 + " blocks=" + large.blocks().size());
                for (int cx=1;cx<=4;cx++) for (int cz=1;cz<=4;cz++) world.getChunkAt(cx,cz).load();
                int terrainY = world.getHighestBlockYAt(40,40);
                Location terrainEye = new Location(world,40.5,terrainY + 2.62,40.5,0,0);
                before = System.nanoTime(); var terrain = AiPerception.visibleSurfaceBlocks(terrainEye,24);
                getLogger().info("VISION_TERRAIN_24 ms=" + (System.nanoTime()-before)/1_000_000 + " blocks=" + terrain.size());
            }
            case 31 -> {
                var active = comboPlayers.list().stream().filter(value -> value.name().equals("ComboProbe")).findFirst().orElseThrow();
                comboBot = manager.aiHandle(active.id()).getBukkitEntity();
                var stateField = AiPlayers.class.getDeclaredField("bots"); stateField.setAccessible(true);
                Object state = ((java.util.Map<?,?>)stateField.get(comboPlayers)).get(comboBot.getUniqueId());
                var generationField = state.getClass().getDeclaredField("generation"); generationField.setAccessible(true);
                long generation = generationField.getLong(state);
                var method = AiPlayers.class.getDeclaredMethod("complete", state.getClass(), long.class, String.class,
                        java.util.UUID.class, String.class, boolean.class, boolean.class, java.util.List.class, Exception.class);
                method.setAccessible(true);
                float before = comboBot.getLocation().getYaw();
                var args = new com.google.gson.JsonObject(); args.addProperty("yaw_delta",90); args.addProperty("pitch_delta",-30);
                method.invoke(comboPlayers, state, generation, "test turn", null, null, false, false,
                        java.util.List.of(new AiPlayers.AiIntent("turn",args)), null);
                float delta = (float) Math.IEEEremainder(comboBot.getLocation().getYaw() - before,360);
                if (Math.abs(delta-90)>0.1 || Math.abs(comboBot.getLocation().getPitch()+30)>0.1)
                    throw new AssertionError("turn tool did not update orientation: " + comboBot.getLocation());
            }
            default -> throw new AssertionError();
        }
        getLogger().info("NAV_SMOKE_START phase=" + phase);
    }
    void checkPhase() throws Exception {
        if (!bot.isValid() || bot.isDead() || bot.getLocation().getY() < 150) throw new AssertionError("bot died or fell phase="+phase+" pos="+bot.getLocation());
        boolean ok = switch (phase) {
            case 0 -> world.getBlockAt(3,156,2).getType().isAir() && world.getBlockAt(3,157,2).getType().isAir() && bot.getLocation().getX()>3.1;
            case 1 -> world.getBlockAt(3,155,2).getType()==Material.COBBLESTONE && bot.getLocation().getX()>3.1;
            case 2 -> world.getBlockAt(2,156,2).getType()==Material.COBBLESTONE && bot.getLocation().getY()>157;
            case 3 -> bot.getLocation().getX()>6.0 && bot.getLocation().getY()>=155.9;
            case 4 -> bot.getLocation().getY()>157;
            case 5 -> phaseTick >= 80 && deniedBreaks == 1 && world.getBlockAt(3,156,2).getType()==Material.DIRT;
            case 6 -> phaseTick >= 80 && deniedPlacements == 1 && world.getBlockAt(3,155,2).getType().isAir()
                    && bot.getInventory().containsAtLeast(new ItemStack(Material.COBBLESTONE),32);
            case 7 -> world.getBlockAt(4,156,2).getType().isAir() && bot.getLocation().getX()>4.2;
            case 8 -> bot.getLocation().getX()>7.0 && bot.getLocation().getY()>=155.9;
            case 9 -> bot.getLocation().getX()>4.1 && bot.getLocation().getY()>=156.95;
            case 10 -> bot.getLocation().getX()>4.1 && bot.getLocation().getY()>=154.9;
            case 11 -> bot.getLocation().getX()>4.1 && bot.getLocation().getY()<155;
            case 12 -> bot.getLocation().getX()>7.1 && bot.getLocation().getY()>=155.5;
            case 13 -> world.getBlockAt(8,156,2).getType().isAir();
            case 14 -> world.getBlockAt(2,156,1).getType()==Material.COBBLESTONE;
            case 15 -> {
                var furnace = (org.bukkit.block.Furnace) world.getBlockAt(3,156,2).getState();
                yield (furnace.getInventory().getSmelting() != null || furnace.getInventory().getResult() != null)
                        && (furnace.getInventory().getFuel() != null || furnace.getBurnTime() > 0);
            }
            case 16 -> !body.surfacing() && bot.getEyeLocation().getBlock().getType().isAir();
            case 17 -> phaseTick >= 100 && body.surfacing() && world.getBlockAt(2,157,2).getType() == Material.BEDROCK;
            case 18 -> world.getBlockAt(2,157,2).getType().isAir() && !body.surfacing();
            case 19 -> phaseTick >= 100 && deniedBreaks == 1 && world.getBlockAt(2,157,2).getType() == Material.DIRT;
            case 20 -> true;
            case 21 -> phaseTick >= 35 && world.getBlockAt(3,156,3).getBlockData() instanceof org.bukkit.block.data.Powerable power && !power.isPowered();
            case 22, 23 -> true;
            case 24 -> world.getBlockAt(2,157,2).getType() != Material.ICE && !body.surfacing();
            case 25 -> phaseTick >= 100 && world.getBlockAt(2,157,2).getType() == Material.DIRT;
            case 26 -> comboChats > 0 && comboBot != null && comboBot.getLocation().getX() > 6.0;
            case 27 -> {
                var cooldownField = AiPlayers.class.getDeclaredField("defeatCooldowns"); cooldownField.setAccessible(true);
                var cooldowns = (java.util.Map<?,?>) cooldownField.get(comboPlayers);
                boolean cooldownActive = cooldowns.values().stream().anyMatch(value -> value instanceof Long until && until > System.currentTimeMillis() + 170_000L);
                boolean respawned = comboPlayers.list().stream().anyMatch(value -> value.name().equals("ComboProbe") && !value.id().equals(defeatedId));
                yield cooldownActive && respawned;
            }
            case 28 -> lastResult != null && "FURNACE_BUSY".equals(lastResult.outcome())
                    && lastResult.detail().contains("IRON_ORE x3") && lastResult.detail().contains("IRON_INGOT x2");
            case 29 -> true;
            case 30, 31 -> true;
            default -> false;
        };
        if (ok) {
            getLogger().info("NAV_SMOKE_PASS phase="+phase+" ticks="+phaseTick);
            if (++phase == 32) { getLogger().info("NAV_SMOKE_ALL_PASSED"); Bukkit.shutdown(); }
            else startPhase();
        } else if (phaseTick>400) throw new AssertionError("timeout phase="+phase+" pos="+bot.getLocation()+" task="+body.task()+" next="+navigator.pendingTarget()+" action="+navigator.pendingAction());
    }
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void observeComboChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        if (comboBot != null && event.getPlayer().getUniqueId().equals(comboBot.getUniqueId())) comboChats++;
    }
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGH)
    public void protectInteract(org.bukkit.event.player.PlayerInteractEvent event) {
        if (phase == 22 || phase == 29) event.setCancelled(true);
    }
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGH)
    public void protectBreak(org.bukkit.event.block.BlockBreakEvent event) {
        if (phase == 19 && event.getBlock().getX() == 2 && event.getBlock().getY() == 157 && event.getBlock().getZ() == 2) {
            deniedBreaks++; event.setCancelled(true);
        }
        if (phase == 5 && event.getBlock().getX() == 3 && event.getBlock().getY() == 156 && event.getBlock().getZ() == 2) {
            deniedBreaks++; event.setCancelled(true);
        }
    }
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGH)
    public void protectPlace(org.bukkit.event.block.BlockPlaceEvent event) {
        if (phase == 6 && event.getBlock().getX() == 3 && event.getBlock().getY() == 155 && event.getBlock().getZ() == 2) {
            deniedPlacements++; event.setCancelled(true);
        }
    }
    void fail(Throwable e) { failed=true; getLogger().log(java.util.logging.Level.SEVERE,"NAV_SMOKE_FAILED",e); Bukkit.shutdown(); }
    public void onDisable() { if (killerProbe != null) killerProbe.remove(); if (comboPlayers != null) comboPlayers.close(); if (manager != null) manager.close(); }
}
