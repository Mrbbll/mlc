package com.mlc.mlc.totalassault.boss.saint;

import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.boss.BossTactics;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.mlc.mlc.totalassault.boss.saint.SaintDifficulty.Skill;
import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.tracker.DummyTracker;
import org.bukkit.Color;
import org.bukkit.attribute.Attribute;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** V2 的额外施法沿用圣徒控制器的主线程时钟，伤害始终归属于本场圣徒。 */
final class SaintRites implements Listener {
    static final int PRISON_WARNING = 20;
    private static final double PRISON_RADIUS = 3;
    static List<String> requiredAnimations() {
        var names = new ArrayList<>(List.of("idle", "normal_attack", "lightning", "shockwave", "move",
                "barrage", "ultimate", "intro", "walk", "hurt", "stunned", "recover", "death",
                "idle_phase2", "idle_fallen", "idle_final", "taunt"));
        for (var skill : Skill.values()) if (skill.isRite()) names.add(skill.animation());
        return names;
    }

    static int phase(double fraction) {
        return fraction <= .30 ? 3 : fraction <= .60 ? 2 : fraction <= .70 ? 1 : 0;
    }

    static double prayerHealth(double current, double maximum) {
        return Math.min(maximum, current + maximum * .20);
    }

    private static final List<Skill> ORDER = List.of(Skill.CROSS_BURST, Skill.HOLY_PRISON,
            Skill.STAR_RING, Skill.GRAVITY_PULL, Skill.BLINK, Skill.SANCTUARY);
    static List<Skill> rotationFor(SaintDifficulty difficulty) {
        return ORDER.stream().filter(difficulty::hasSkill).toList();
    }

    static Skill stageSkill(SaintDifficulty difficulty, int stage) {
        Skill skill = switch (stage) {
            case 1 -> Skill.AWAKEN;
            case 2 -> Skill.MIRROR_SPLIT;
            case 3 -> Skill.LAST_PRAYER;
            default -> throw new IllegalArgumentException("未知圣徒阶段：" + stage);
        };
        return difficulty.hasSkill(skill) ? skill : null;
    }

    private final List<Skill> rotation;
    private final Mannequin boss;
    private final Player player;
    private final Saint.Model model;
    private final SaintDifficulty difficulty;
    private final SaintMirror[] mirrors = new SaintMirror[2];
    private final Location arena;
    private final Location[] mirrorFrames = new Location[2];
    private int mirrorAge;
    private Skill casting;
    private Location center, target;
    private int last, cursor, stage;
    private long started;
    private boolean prisonClosed, insidePrison;
    private final SaintLightShow lights;
    private final BossArea area = new BossArea();
    private double originalAbsorptionCap;

    double ordinaryDamage(double damage) {
        return stage >= 1 && difficulty.hasSkill(Skill.AWAKEN) ? damage * 1.25 : damage;
    }
    private boolean due, broken;
    private Skill previous;
    private final BossTactics<Skill> tactics;
    boolean shieldBroken() { return broken; }
    void interrupted() { tactics.interrupt(casting); }

    boolean ownsMirror(java.util.UUID entityId) {
        for (SaintMirror mirror : mirrors) {
            if (mirror != null && mirror.entityId().equals(entityId)) return true;
        }
        return false;
    }

    private Skill chooseRite() {
        double distance = horizontal(player.getLocation(),boss.getLocation());
        int high = Integer.MIN_VALUE;
        Skill chosen = null;
        for (int offset=0; offset<rotation.size(); offset++) {
            Skill s = rotation.get((cursor+offset)%rotation.size());
            if (s == Skill.STAR_RING && distance > 15) continue;
            if (s == Skill.GRAVITY_PULL && (distance > 16 || !boss.hasLineOfSight(player))) continue;
            int score = switch (s) {
                case HOLY_PRISON -> tactics.camping() ? 11 : 4;
                case CROSS_BURST -> tactics.camping() || tactics.covered() ? 10 : 6;
                case BLINK -> (tactics.kiting() || tactics.covered() ? 10 : 4) + stage;
                case STAR_RING -> distance >= 3 && distance <= 13 ? 8 : 3;
                case SANCTUARY -> tactics.archery() ? 9 : 2;
                case GRAVITY_PULL -> distance > 5 ? 7 : 3;
                default -> 0;
            };
            score += tactics.score(s) - (s == previous ? 12 : 0);
            if (score > high) { high = score; chosen = s; }
        }
        if (chosen != null) {
            cursor = (rotation.indexOf(chosen)+1)%rotation.size();
            previous = chosen;
        }
        return chosen;
    }

    private void blink() {
        Vector forward = target.getDirection().setY(0);
        if (forward.lengthSquared() < .001) forward.setZ(1);
        forward.normalize();
        for (int i : new int[]{0,1,-1,2,-2,3,-3,4}) {
            Location next = target.clone().subtract(forward.clone().rotateAroundY(i*Math.PI/4).multiply(2.3));
            for (int dy : new int[]{0,-1,1,-2,-3}) {
                Location at = next.clone();
                at.setY(next.getBlockY()+dy);
                if (!SaintSkills.safe(boss,at,arena)) continue;
                if (!SaintSkills.clearPath(boss,at,target)) continue;
                at.setDirection(target.toVector().subtract(at.toVector()).setY(0));
                if (boss.teleport(at)) return;
            }
        }
    }

    SaintRites(Mannequin boss, Player player, Saint.Model model, SaintDifficulty difficulty, Saint.Progress progress, BossTactics<Skill> tactics) {
        this.tactics = tactics;
        this.boss = boss;
        arena = boss.getLocation();
        lights = new SaintLightShow(player);
        this.player = player;
        this.model = model;
        this.difficulty = difficulty;
        // 祈祷回血后重进仍保留最高阶段，避免重复触发。
        stage = Math.clamp(progress.phase(), 0, 3);
        rotation = rotationFor(difficulty);
        cursor = rotation.isEmpty() ? 0 : Math.floorMod(progress.rotation(), rotation.size());
        model.phase(stage);
    }

    int stage() { return stage; }
    int rotation() { return cursor; }
    boolean active() { return casting != null; }
    void afterOrdinary() { due = !rotation.isEmpty(); }
    int recoveryTicks() { return difficulty.rite(casting).recoveryTicks(); }

    boolean beginIfReady(long now) {
        int desired = phase(boss.getHealth() / difficulty.health());
        while (stage < desired && casting == null) {
            model.phase(++stage);
            casting = stageSkill(difficulty, stage);
        }
        if (casting == null) {
            if (!due) return false;
            casting = chooseRite();
            if (casting == null) return false;
        }
        due = false;
        started = now;
        last = -1;
        center = boss.getLocation();
        target = player.getLocation();
        broken = false;
        if (casting == Skill.BLINK || casting == Skill.CROSS_BURST || casting == Skill.HOLY_PRISON) {
            Location candidate = tactics.predict(target,casting == Skill.BLINK ? 10 : 20);
            if (candidate.getBlock().isPassable() && candidate.clone().subtract(0,1,0).getBlock().getType().isSolid())
                target = candidate;
        }
        tactics.cast(casting,difficulty.rite(casting).damage()>0);
        BossTelegraph.cast(player, Saint.DISPLAY_NAME, casting.displayName());
        model.play(casting.animation());
        player.playSound(center, "minecraft:block.amethyst_block.chime", 1, .7f);
        if (casting == Skill.LAST_PRAYER) {
            var cap = boss.getAttribute(Attribute.MAX_ABSORPTION);
            if (cap != null) {
                originalAbsorptionCap = cap.getBaseValue();
                double shield = difficulty.health() * .03;
                cap.setBaseValue(Math.max(originalAbsorptionCap, shield));
                boss.setAbsorptionAmount(shield);
            }
        }
        if (casting == Skill.SANCTUARY) {
            boss.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, difficulty.rite(casting).durationTicks(), 2, false, false));
        }
        if (casting == Skill.MIRROR_SPLIT) {
            mirrorAge = 0;
            for (int i = 0; i < mirrors.length; i++) {
                mirrorFrames[i] = SaintMirror.spawnPoint(center, player, arena, i == 0 ? -1 : 1);
                lights.mirror(mirrorFrames[i], 0);
            }
        }
        return true;
    }

    /** 只在本次战斗玩家的客户端显示，不生成可选中、可掉落的实体。 */
    private static DummyTracker image(Location at, Player viewer, String animation) {
        var renderer = BetterModel.model(Saint.MODEL_ID).orElse(null);
        if (renderer == null) return null;
        var copy = renderer.create(BukkitAdapter.adapt(at));
        try {
            copy.spawn(BukkitAdapter.adapt(viewer));
            copy.animate(animation);
            return copy;
        } catch (RuntimeException | LinkageError e) {
            copy.close();
            throw e;
        }
    }

    void death(JavaPlugin plugin) {
        if (!plugin.isEnabled() || !player.isOnline() || player.getWorld() != boss.getWorld()) return;
        DummyTracker copy = image(boss.getLocation(), player, "death");
        if (copy != null) plugin.getServer().getScheduler().runTaskLater(plugin, copy::close, 48L);
    }

    void cancel() {
        if (casting == Skill.SANCTUARY) boss.removePotionEffect(PotionEffectType.RESISTANCE);
        if (casting == Skill.LAST_PRAYER) {
            boss.setAbsorptionAmount(0);
            var cap = boss.getAttribute(Attribute.MAX_ABSORPTION);
            if (cap != null) cap.setBaseValue(originalAbsorptionCap);
        }
        lights.clearSigil();
        area.clear();
        lights.clearPrison();
        casting = null;
        prisonClosed = false;
    }

    // 分身与本体的施法、眩晕相互独立，只有退场时才统一销毁。
    void tickMirrors() {
        if (mirrorFrames[0] != null && ++mirrorAge % 3 == 0) {
            for (int i = 0; i < mirrors.length; i++) {
                Location frame = mirrorFrames[i];
                lights.mirror(frame, mirrorAge);
                if (mirrorAge < 12) continue;
                mirrorFrames[i] = null;
                var settings = (SaintDifficulty.MirrorSkill) difficulty.rite(Skill.MIRROR_SPLIT);
                try {
                    mirrors[i] = new SaintMirror(boss, player, arena, settings, i == 0 ? -1 : 1, frame);
                } catch (RuntimeException | LinkageError failure) {
                    boss.getServer().getLogger().log(java.util.logging.Level.WARNING, "圣徒分身生成失败", failure);
                }
            }
        }
        for (int i = 0; i < mirrors.length; i++) {
            SaintMirror mirror = mirrors[i];
            if (mirror == null) continue;
            if (!mirror.tick()) {
                mirrors[i] = null;
                mirror.close();
            }
            // 伤害可同步触发玩家死亡和本场清理。
            if (player.isDead() || !boss.isValid()) return;
        }
    }

    void close() {
        HandlerList.unregisterAll(this);
        for (int i = 0; i < mirrors.length; i++) {
            mirrorFrames[i] = null;
            if (mirrors[i] != null) mirrors[i].close();
            mirrors[i] = null;
        }
        cancel();
    }

    @EventHandler(ignoreCancelled = true)
    public void onPrisonMove(PlayerMoveEvent event) {
        if (!prisonClosed || !player.equals(event.getPlayer()) || event instanceof PlayerTeleportEvent) return;
        Location from = event.getFrom(), to = event.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ()) return;
        if (from.getWorld() != target.getWorld() || to.getWorld() != target.getWorld()) return;
        // 取消越界移动，避免 setTo 触发总力战的外部传送回退。
        if (insidePrison != within(to, target, PRISON_RADIUS)
                || (!insidePrison && crossesInterior(from, to, target))) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPrisonTeleport(PlayerTeleportEvent event) {
        if (!prisonClosed || !player.equals(event.getPlayer())) return;
        // 仅处理场内位移道具，退场和外部传送仍交由 BattleManager。
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && event.getCause() != PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) return;
        Location to = event.getTo();
        if (to != null && event.getFrom().getWorld() == target.getWorld() && to.getWorld() == target.getWorld()
                && insidePrison != within(to, target, PRISON_RADIUS)) event.setCancelled(true);
    }

    // 高速移动的起点、终点可能都在圈外，检查水平线段与圆心的最近距离。
    private static boolean crossesInterior(Location from, Location to, Location center) {
        double x = from.getX() - center.getX(), z = from.getZ() - center.getZ();
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double t = -(x * dx + z * dz) / (dx * dx + dz * dz);
        return t > 0 && t < 1 && Math.hypot(x + t * dx, z + t * dz) < PRISON_RADIUS;
    }

    /** 跨过命中刻时也只结算一次，不依赖正好命中某个系统时间。 */
    private boolean crossed(int tick, int event) { return last < event && tick >= event; }

    boolean advance(long now) {
        var settings = difficulty.rite(casting);
        // 星环按服务器刻推进，避免跳过预警和两环之间的空档。
        int t = casting == Skill.STAR_RING ? last + 1
                : (int) Math.min(settings.durationTicks(), (now - started) / 50_000_000L);
        if (t <= last) return false;
        boolean draw = last < 0 || t / 3 != last / 3;
        boolean hit = false;
        Location here = player.getLocation();
        switch (casting) {
            case HOLY_PRISON -> {
                if (crossed(t, PRISON_WARNING)) {
                    prisonClosed = true;
                    lights.prison(target, PRISON_RADIUS);
                    insidePrison = within(here, target, PRISON_RADIUS);
                    hit = insidePrison;
                }
                if (draw && t < settings.durationTicks()) {
                    circle(target, PRISON_RADIUS);
                    if (prisonClosed) lights.chains(target, PRISON_RADIUS, t);
                }
            }
            case MIRROR_SPLIT -> { /* 本体只播放召唤动作，分身独立结算。 */ }
            case SANCTUARY -> {
                if (draw) {
                    circle(center, 2);
                    lights.dome(center, t);
                }
            }
            case STAR_RING -> hit = lights.ring(t, center, here);
            case BLINK -> {
                if (crossed(t, 6)) lights.afterimage(center);
                if (crossed(t, 10)) {
                    blink();
                    center = boss.getLocation();
                }
                if (t >= 10 && t < 22 && draw) circle(center, 3);
                if (crossed(t, 22)) {
                    area.clear();
                    lights.blinkImpact(center);
                    hit = within(here, center, 3);
                }
            }
            case CROSS_BURST -> {
                if (draw && t < SaintLightShow.CROSS_IMPACT) lights.crossWarning(t, target);
                if (crossed(t, SaintLightShow.CROSS_IMPACT)) {
                    lights.clearSigil();
                    lights.crossBurst(target);
                    hit = onCross(here.getX() - target.getX(), here.getZ() - target.getZ());
                }
            }
            case AWAKEN -> {
                if (draw) {
                    circle(center, 1 + 3.0 * t / settings.durationTicks());
                    lights.awaken(center, t);
                }
            }
            case LAST_PRAYER -> {
                double shield = boss.getAbsorptionAmount();
                if (shield <= 0) {
                    broken = true;
                    lights.breakShield(center);
                    return true;
                }
                if (draw) {
                    circle(center, 3.0 * (1 - (double) t / settings.durationTicks()));
                    lights.prayer(center, shield / (difficulty.health() * .03), t);
                }
                if (crossed(t, settings.durationTicks())) {
                    boss.setHealth(prayerHealth(boss.getHealth(), difficulty.health()));
                    player.spawnParticle(Particle.HEART, center.clone().add(0, 2, 0), 16, .6, .5, .6);
                }
            }
            case GRAVITY_PULL -> {
                double radius = 4;
                int mark = settings.durationTicks() - 10;
                if (draw && t <= mark) {
                    circle(center, radius);
                    lights.gravity(center, t, mark);
                }
                if (t < 29 && t % 4 == 0) pull(center, .48);
                if (crossed(t, mark)) {
                    area.clear();
                    hit = within(here, center, radius);
                    player.spawnParticle(Particle.END_ROD, center, 90, radius / 2, 1, radius / 2, .08);
                }
            }
        }
        last = t;
        if (hit) {
            tactics.hit(casting);
            player.playSound(here, "minecraft:block.amethyst_block.break", 1, .8f);
            player.damage(settings.damage(), boss);
        }
        return casting != null && t >= settings.durationTicks();
    }

    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 185, 45), 1.65f);

    static boolean onCross(double dx, double dz) {
        return Math.min(Math.abs(dx), Math.abs(dz)) <= SaintLightShow.CROSS_HALF_WIDTH
                && Math.max(Math.abs(dx), Math.abs(dz)) <= SaintLightShow.CROSS_LENGTH;
    }

    private static double horizontal(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private static boolean within(Location a, Location b, double radius) {
        return horizontal(a, b) <= radius;
    }

    private void pull(Location to, double strength) {
        Vector delta = to.toVector().subtract(player.getLocation().toVector()).setY(0);
        if (delta.lengthSquared() > 1) player.setVelocity(delta.normalize().multiply(strength).setY(.12));
    }

    private void circle(Location at, double radius) {
        boolean gold = casting == Skill.AWAKEN || casting == Skill.SANCTUARY || casting == Skill.LAST_PRAYER;
        if (!area.circle(at, radius, gold ? BossArea.Circle.HOLY : BossArea.Circle.DANGER))
            BossTelegraph.ring(player, at, radius, gold ? GOLD : BossTelegraph.DANGER);
    }
}
