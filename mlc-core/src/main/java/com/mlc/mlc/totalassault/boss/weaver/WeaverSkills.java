package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.google.gson.Gson;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.AssaultBossBar;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.weaver.RuinsWeaver.Body;
import com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

/** 每场战斗只有一个主线程任务。锁定点和所有幼蛛均归本次出战所有。 */
final class WeaverSkills implements BossHandle {
    private static final Gson GSON = new Gson();
    private static final Particle.DustOptions WARNING = new Particle.DustOptions(Color.fromRGB(255, 145, 56), 1.25f);
    private static final List<Skill> ROTATION = List.of(SILK, DASH, BITE, SLAM, SUMMON, PULL, STAB, WALL, BURROW, BLOOM);
    private final List<Skill> rotation;
    private record Field(Location center, Skill kind, int expires) {}
    private final List<Field> fields = new ArrayList<>();
    private final List<Block> pillars = new ArrayList<>();
    private int pillarExpiry, eruptions, venom, venomExpiry;
    private final Body body;
    private final Mannequin boss;
    private final WeaverDifficulty stats;
    private final List<Young> brood = new ArrayList<>();
    private final Location spawn;
    private Player player;
    private BukkitTask task;
    private AssaultBossBar bar;
    private Skill skill;
    private Location origin, target, wall;
    private int age, elapsed, wait, cursor, stunned;
    private double stun, charge;
    private boolean enraged, ramHit, removed;

    WeaverSkills(Body body, WeaverDifficulty stats) {
        this.body = body;
        this.boss = body.entity;
        this.spawn = boss.getLocation();
        this.stats = stats;
        rotation = rotationFor(stats);
    }

    static List<Skill> rotationFor(WeaverDifficulty stats) {
        return ROTATION.stream().filter(stats.skills()::contains).toList();
    }

    record Progress(double stun, double charge, int cursor, boolean enraged) {
        static Progress read(String text) {
            if (text != null && !text.isBlank()) {
                try {
                    Progress p = GSON.fromJson(text, Progress.class);
                    if (p != null && Double.isFinite(p.stun) && Double.isFinite(p.charge)) {
                        return new Progress(Math.clamp(p.stun, 0, 100), Math.clamp(p.charge, 0, 100),
                                Math.floorMod(p.cursor, ROTATION.size()), p.enraged);
                    }
                } catch (RuntimeException ignored) {
                    // 旧记录或损坏的可选状态不影响已保存的血量。
                }
            }
            return new Progress(0, 0, 0, false);
        }
    }

    @Override public UUID entityId() { return boss.getUniqueId(); }
    @Override public double health() { return boss.getHealth(); }
    @Override public String saveStateJson() { return GSON.toJson(new Progress(stun, charge, cursor, enraged)); }

    @Override public void start(JavaPlugin plugin, Player player, String savedStateJson) {
        if (task != null || removed) throw new IllegalStateException("蛛王控制器已启动或关闭");
        this.player = player;
        Progress p = Progress.read(savedStateJson);
        stun = p.stun;
        charge = p.charge;
        cursor = p.cursor % rotation.size();
        enraged = p.enraged && stats.skills().contains(RAGE);
        bar = new AssaultBossBar(player, RuinsWeaver.NAME, health(), stats.health(), stun, charge);
        player.sendMessage(TaText.line("<#ebc35a>远古遗迹蛛王 <#aab8b0>» 别惊醒沉睡的神殿。"));
        wait = 60;
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    @Override public void onCritical() {
        // BattleManager 只转发实际造成伤害的暴击。
        if (!removed && task != null && stunned == 0) stun = Math.min(100, stun + 10);
    }

    private void tick() {
        if (removed || !boss.isValid() || !player.isOnline() || player.isDead()
                || !boss.getWorld().equals(player.getWorld())) return;
        age++;
        bar.update(health(), stats.health(), stun, charge);
        tickFields();
        if (removed) return;
        tickBrood();
        if (removed) return;
        if (stunned > 0) {
            if (--stunned == 0) body.play("idle");
            return;
        }
        if (stun >= 100) {
            if (skill == WALL) boss.teleport(origin);
            boss.setInvulnerable(false);
            skill = null;
            wait = 0;
            stunned = 100;
            stun = charge = 0;
            body.play("stunned");
            return;
        }
        if (stats.skills().contains(AWAKEN) && skill != AWAKEN) charge = Math.min(100, charge + (enraged ? .16 : .1));
        if (skill != null) {
            advance(++elapsed);
            return;
        }
        face(boss, player.getLocation());
        if (wait > 0) {
            wait--;
            if (age > 60 && wait > 4 && boss.getLocation().distanceSquared(player.getLocation()) > 12
                    && step(boss, enraged ? .17 : .115)) body.play("walk");
            else body.play("idle");
            return;
        }
        if (stats.skills().contains(RAGE) && !enraged && health() <= stats.health() * .4) {
            enraged = true;
            begin(RAGE);
        } else if (stats.skills().contains(AWAKEN) && charge >= 100) {
            charge = 0;
            begin(AWAKEN);
        } else {
            Skill next = rotation.get(cursor);
            cursor = (cursor + 1) % rotation.size();
            if (next == WALL && (wall = findWall()) == null) next = SLAM;
            if (next == BURROW) eruptions = 0;
            if ((next == BITE || next == STAB) && boss.getLocation().distanceSquared(player.getLocation()) > 25) {
                next = stats.skills().contains(PULL) ? PULL : SILK;
            }
            begin(next);
        }
    }

    private void begin(Skill next) {
        skill = next;
        String title = next == BURROW ? next.title + " (" + (eruptions + 1) + "/3)" : next.title;
        BossTelegraph.cast(player, RuinsWeaver.NAME, title);
        elapsed = 0;
        ramHit = false;
        origin = boss.getLocation();
        target = player.getLocation().clone();
        target.setY(origin.getY());
        if (next == SLAM || next == DASH) target = path(origin, target, next == DASH ? 13 : 10);
        if (next == BURROW && !safe(target)) target = origin.clone();
        if (next == WALL) {
            face(boss, wall);
            body.play("walk");
        } else body.play(next.animation);
        sound("minecraft:entity.spider.ambient", .85f);
    }

    private void advance(int t) {
        if (skill == WALL) {
            climb(t);
            return;
        }
        if (skill == BURROW) {
            if (t == 12) boss.setInvulnerable(true);
            if (t <= 18) {
                Location track = player.getLocation();
                track.setY(origin.getY());
                if (safe(track)) target = track;
            }
            if (t >= 12 && t % 3 == 0) ring(target, skill.radius);
            if (t == skill.duration) {
                if (!safe(target) || !boss.teleport(target)) target = origin;
                skill = EMERGE;
                elapsed = 0;
                body.play(skill.animation);
            }
            return;
        }
        if (skill == EMERGE && t == skill.duration && ++eruptions < 3) {
            begin(BURROW);
            return;
        }
        if (skill == AWAKEN) {
            if (t < skill.impact && t % 3 == 0) ring(origin, skill.radius);
            int rise = t - skill.impact;
            if (rise >= 0 && rise <= 8 && rise % 4 == 0) raisePillars(rise / 4);
        } else if (skill == RAGE) {
            if (t == skill.impact) sound("minecraft:entity.ravager.roar", .85f);
        } else if (skill == BLOOM) {
            if (t < skill.impact && t % 3 == 0) ring(target, skill.radius);
            if (t == skill.impact) fields.add(new Field(target, BLOOM, age + 160));
        } else if (skill == SUMMON) {
            if (t == 19 || t == 28) summon(t == 19 ? (stats.broodSize() + 1) / 2 : stats.broodSize() / 2);
        } else if (skill == DASH) {
            if (t <= 8 && t % 2 == 1) lane();
            if (t >= 8 && t <= 14) {
                boss.teleport(between(origin, target, (t - 7) / 7.0));
                if (!ramHit && near(boss.getLocation(), skill.radius)) {
                    ramHit = true;
                    hurt(skill);
                }
            }
        } else if (skill == SILK || skill == PULL) {
            if (t <= skill.impact && t % 3 == 0) lane();
            if (t == skill.impact && inLane(origin, target, player.getLocation(), skill.radius)
                    && boss.hasLineOfSight(player)) {
                if (skill == PULL) {
                    Vector toward = origin.toVector().subtract(player.getLocation().toVector()).setY(0);
                    if (toward.lengthSquared() > 4) player.setVelocity(toward.normalize().multiply(1.35).setY(.28));
                } else slow();
                hurt(skill);
            }
        } else {
            if (skill == SLAM && t >= 7 && t <= 22) boss.teleport(between(origin, target, (t - 6) / 16.0));
            if (skill == EMERGE && t == 8) boss.setInvulnerable(false);
            Location center = switch (skill) {
                case SLAM, EMERGE -> target;
                default -> origin;
            };
            int repeat = skill == STAB ? 7 : 10;
            int last = skill.impact + (skill == STAB ? 3 * repeat : 0);
            if (t <= last && t % 3 == 0) ring(center, skill.radius);
            if (t >= skill.impact && t <= last && (t - skill.impact) % repeat == 0) {
                burst(center);
                if (near(center, skill.radius) && (skill != BITE || facingPlayer())) {
                    if (skill == BITE) poison();
                    if (skill == EMERGE && eruptions == 2) player.setVelocity(player.getVelocity().setY(.95));
                    hurt(skill);
                }
            }
        }
        // damage 可能同步结束出战，不能再访问已经释放的模型。
        if (!removed && t >= skill.duration) finish();
    }

    private void finish() {
        boss.setInvulnerable(false);
        body.play("idle");
        skill = null;
        wait = enraged ? stats.recovery() / 2 : stats.recovery();
    }

    private static Location between(Location from, Location to, double fraction) {
        return from.clone().add(to.toVector().subtract(from.toVector()).multiply(fraction));
    }

    private boolean safe(Location at) {
        return at.getWorld() == spawn.getWorld() && at.distanceSquared(spawn) <= 32 * 32
                && at.getBlock().isPassable() && at.getBlock().getRelative(BlockFace.UP).isPassable()
                && at.getBlock().getRelative(BlockFace.DOWN).getType().isSolid();
    }

    private Location path(Location from, Location to, double limit) {
        double length = from.distance(to);
        Location end = from.clone();
        for (double d = .25; d <= Math.min(length, limit); d += .25) {
            Location sample = between(from, to, d / length);
            if (!safe(sample)) break;
            end = sample;
        }
        return end;
    }

    private boolean step(Mannequin mob, double speed) {
        Location from = mob.getLocation();
        Vector delta = player.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (delta.lengthSquared() < .01) return false;
        Location at = from.add(delta.normalize().multiply(speed));
        return safe(at) && mob.teleport(at);
    }

    private static void face(Mannequin mob, Location point) {
        Vector delta = point.toVector().subtract(mob.getLocation().toVector()).setY(0);
        if (delta.lengthSquared() > .001) mob.setRotation((float) Math.toDegrees(Math.atan2(-delta.getX(), delta.getZ())), 0);
    }

    private boolean facingPlayer() {
        return origin.getDirection().dot(player.getLocation().toVector().subtract(origin.toVector()).setY(0)) >= 0;
    }

    private boolean near(Location at, double radius) {
        return player.getLocation().distanceSquared(at) <= radius * radius;
    }

    static boolean inLane(Location from, Location to, Location player, double width) {
        Vector delta = player.toVector().subtract(from.toVector());
        Vector direction = to.toVector().subtract(from.toVector()).setY(0);
        if (direction.lengthSquared() < .001) return delta.lengthSquared() <= width * width;
        double along = delta.dot(direction.normalize());
        return along >= 0 && along <= 24 && delta.subtract(direction.multiply(along)).lengthSquared() <= width * width;
    }

    private void lane() {
        Vector delta = target.toVector().subtract(origin.toVector()).setY(0);
        if (delta.lengthSquared() < .001) {
            BossTelegraph.ring(player, origin, skill.radius, BossTelegraph.DANGER);
            return;
        }
        double length = skill == DASH ? delta.length() : 24;
        Vector forward = delta.normalize();
        Vector edge = new Vector(-forward.getZ(), 0, forward.getX()).multiply(skill.radius);
        Location end = origin.clone().add(forward.clone().multiply(length));
        Location start = origin;
        if (skill == DASH) {
            // 第一次碰撞检测在冲刺路径的 1/7 处。
            start = between(origin, end, 1.0 / 7);
            double angle = Math.atan2(forward.getZ(), forward.getX());
            BossTelegraph.arc(player, start, skill.radius, angle + Math.PI / 2, Math.PI, BossTelegraph.DANGER);
            BossTelegraph.arc(player, end, skill.radius, angle - Math.PI / 2, Math.PI, BossTelegraph.DANGER);
        } else {
            for (Location point : List.of(origin, end)) {
                BossTelegraph.line(player, point.clone().subtract(edge), point.clone().add(edge), BossTelegraph.DANGER);
            }
        }
        for (int sign : new int[]{-1, 1}) {
            Vector offset = edge.clone().multiply(sign);
            BossTelegraph.line(player, start.clone().add(offset), end.clone().add(offset), BossTelegraph.DANGER);
        }
    }

    private void ring(Location at, double radius) {
        if (skill == BITE) {
            Vector forward = origin.getDirection().setY(0);
            double start = Math.atan2(forward.getZ(), forward.getX()) - Math.PI / 2;
            Vector side = new Vector(Math.cos(start), 0, Math.sin(start)).multiply(radius);
            BossTelegraph.arc(player, at, radius, start, Math.PI, BossTelegraph.DANGER);
            BossTelegraph.line(player, at.clone().subtract(side), at.clone().add(side), BossTelegraph.DANGER);
        } else if (skill == AWAKEN) {
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                Location base = at.clone().add(radius * Math.cos(a), 0, radius * Math.sin(a));
                BossTelegraph.ring(player, base.getBlock().getLocation().add(.5, 0, .5), .65, WARNING);
            }
        } else {
            BossTelegraph.ring(player, at, radius, BossTelegraph.DANGER);
        }
    }

    private void sound(String key, float pitch) {
        player.playSound(boss.getLocation(), key, 1f, pitch);
    }

    private void burst(Location at) {
        player.spawnParticle(Particle.CRIT, at.clone().add(0, .45, 0), 36, 1.2, .4, 1.2, .2);
        sound("minecraft:entity.generic.explode", 1.3f);
    }

    private void hurt(Skill action) {
        player.damage(stats.damage() * action.multiplier, boss);
    }

    private void slow() {
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
    }

    /** 只在有路可达、墙面连续且上方净空足够时使用攀墙动作。 */
    private Location findWall() {
        Location from = boss.getLocation();
        for (BlockFace face : List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)) {
            for (int i = 1; i <= 10; i++) {
                Location at = from.clone().add(face.getDirection().multiply(i));
                if (!safe(at)) break;
                var block = at.getBlock();
                if (!block.getRelative(face).getType().isSolid()) continue;
                boolean clear = true;
                for (int h = 1; h <= 6; h++) {
                    var next = block.getRelative(BlockFace.UP, h);
                    if (!next.isPassable() || !next.getRelative(face).getType().isSolid()) {
                        clear = false;
                        break;
                    }
                }
                if (clear) return block.getLocation().add(.5, 0, .5).setDirection(face.getDirection());
                break;
            }
        }
        return null;
    }

    private void climb(int t) {
        if (t <= 20) {
            Location at = between(origin, wall, t / 20.0);
            at.setYaw(wall.getYaw());
            boss.teleport(at);
        }
        if (t == 21) body.play("wall_climb");
        if (t >= 21 && t <= 44) boss.teleport(wall.clone().add(0, (t - 20) / 6.0, 0));
        if (t == 45) body.play("wall_stop");
        if (t == 51) {
            body.play("wall_idle");
            BossTelegraph.cast(player, RuinsWeaver.NAME, WALL.title);
        }
        if (t >= 61 && t <= 125) {
            int shot = (t - 61) % 23;
            if (shot == 0) {
                target = player.getLocation();
                target.setY(wall.getY());
            }
            if (shot < 18 && shot % 3 == 0) ring(target, WALL.radius);
            if (shot == 18) {
                for (int i = 0; i < 12; i++) {
                    player.spawnParticle(Particle.SMALL_GUST, between(boss.getLocation(), target, i / 12.0),
                            1, 0, 0, 0, 0);
                }
                fields.add(new Field(target, WALL, age + 120));
                if (near(target, WALL.radius)) hurt(WALL);
            }
        }
        if (t == 131) body.play("wall_start");
        if (t == 137) body.play("wall_climb");
        if (t >= 137 && t <= 160) boss.teleport(wall.clone().add(0, (160 - t) / 6.0, 0));
        if (t == WALL.duration) finish();
    }

    private void poison() {
        venom = Math.min(3, venom + 1);
        venomExpiry = age + 200;
    }

    private void tickFields() {
        if (age >= pillarExpiry && !pillars.isEmpty()) clearPillars();
        fields.removeIf(field -> age >= field.expires);
        boolean spores = false;
        for (Field field : fields) {
            boolean web = field.kind == WALL;
            if (age % 5 == 0) {
                BossTelegraph.ring(player, field.center, field.kind.radius,
                        web ? BossTelegraph.WEB : BossTelegraph.SPORES);
                player.spawnParticle(web ? Particle.WHITE_ASH : Particle.SPORE_BLOSSOM_AIR,
                        field.center.clone().add(0, .65, 0), 32, 1.5, .4, 1.5, 0);
            }
            if (!near(field.center, field.kind.radius)) continue;
            if (web && age % 5 == 0) player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 2));
            if (!web) spores = true;
        }
        if (age >= venomExpiry) venom = 0;
        if (age % 20 == 0 && (spores || venom > 0)) {
            // 毒素由本场战斗结算，不在退场后继续扣血。
            player.spawnParticle(Particle.SNEEZE, player.getLocation().add(0, 1, 0), 8, .25, .3, .25, 0);
            player.damage(stats.damage() * ((spores ? BLOOM.multiplier : 0) + .1 * venom), boss);
        }
    }

    private void raisePillars(int layer) {
        if (layer > 0) {
            for (Block previous : List.copyOf(pillars)) {
                if (previous.getY() != origin.getBlockY() + layer - 1
                        || previous.getType() != Material.MOSSY_STONE_BRICKS) continue;
                Block next = previous.getRelative(BlockFace.UP);
                if (next.getType() != Material.AIR || !next.getWorld().getNearbyEntities(
                        next.getLocation().add(.5, .5, .5), .6, .6, .6).isEmpty()) continue;
                next.setType(Material.MOSSY_STONE_BRICKS, false);
                pillars.add(next);
            }
            return;
        }
        clearPillars();
        pillarExpiry = age + 240;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            Location at = origin.clone().add(AWAKEN.radius * Math.cos(angle), 0, AWAKEN.radius * Math.sin(angle));
            if (!safe(at)) continue;
            Block base = at.getBlock();
            if (!base.getWorld().getNearbyEntities(base.getLocation().add(.5, 1.5, .5), .6, 1.5, .6).isEmpty()) continue;
            List<Block> column = List.of(base, base.getRelative(BlockFace.UP), base.getRelative(BlockFace.UP, 2));
            if (column.stream().anyMatch(block -> block.getType() != Material.AIR)) continue;
            base.setType(Material.MOSSY_STONE_BRICKS, false);
            pillars.add(base);
        }
        sound("minecraft:block.stone.place", .6f);
    }

    private void clearPillars() {
        for (Block block : pillars) {
            if (block.getType() == Material.MOSSY_STONE_BRICKS) block.setType(Material.AIR, false);
        }
        pillars.clear();
    }

    private record Young(Body model, int born) {}

    private void summon(int count) {
        for (int i = 0; i < count && brood.size() < stats.broodSize(); i++) {
            double angle = Math.PI * 2 * brood.size() / stats.broodSize();
            Location at = origin.clone().add(1.6 * Math.cos(angle), 0, 1.6 * Math.sin(angle));
            double hp = Math.max(2, stats.health() * .025);
            try {
                brood.add(new Young(new Body(safe(at) ? at : origin, hp, hp, true), age));
            } catch (RuntimeException | LinkageError ex) {
                boss.getServer().getLogger().log(Level.WARNING, "遗迹幼蛛生成失败", ex);
                break;
            }
        }
    }

    private void tickBrood() {
        for (var it = brood.iterator(); it.hasNext();) {
            Young young = it.next();
            Mannequin mob = young.model.entity;
            int life = age - young.born;
            if (!mob.isValid() || mob.isDead() || life >= 300) {
                it.remove();
                young.model.close();
                continue;
            }
            if (life < 9) continue;
            face(mob, player.getLocation());
            boolean close = near(mob.getLocation(), SUMMON.radius);
            young.model.play(!close && step(mob, enraged ? .23 : .17) ? "walk" : "idle");
            if (close && life % (enraged ? 20 : 30) == 0 && mob.hasLineOfSight(player)) {
                // 使用母蛛作为伤害来源，沿用总力战属性克制及死亡判定。
                poison();
                hurt(SUMMON);
                if (removed) return;
            }
        }
    }

    @Override public void remove() {
        if (removed) return;
        removed = true;
        if (task != null) task.cancel();
        if (bar != null) bar.remove();
        try {
            clearPillars();
            fields.clear();
            for (Young young : brood) young.model.close();
            brood.clear();
        } finally {
            body.close();
        }
    }
}
