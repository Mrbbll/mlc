package com.mlc.mlc.totalassault.boss.saint;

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
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** V2 的额外施法沿用圣徒控制器的主线程时钟，伤害始终归属于本场圣徒。 */
final class SaintRites {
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
    private Skill casting;
    private Location center, target;
    private int last, cursor, stage;
    private long started;
    private boolean trapped;
    private final SaintLightShow lights;
    private double originalAbsorptionCap;

    double ordinaryDamage(double damage) {
        return stage >= 1 && difficulty.hasSkill(Skill.AWAKEN) ? damage * 1.25 : damage;
    }
    private boolean due;

    SaintRites(Mannequin boss, Player player, Saint.Model model, SaintDifficulty difficulty, Saint.Progress progress) {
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
            casting = rotation.get(cursor);
            cursor = (cursor + 1) % rotation.size();
        }
        due = false;
        started = now;
        last = -1;
        center = boss.getLocation();
        target = player.getLocation();
        BossTelegraph.cast(player, "圣徒", casting.displayName());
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
            var settings = (SaintDifficulty.MirrorSkill) difficulty.rite(casting);
            for (int i = 0; i < mirrors.length; i++) {
                try {
                    mirrors[i] = new SaintMirror(boss, player, arena, settings, i == 0 ? -1 : 1);
                } catch (RuntimeException | LinkageError failure) {
                    boss.getServer().getLogger().log(java.util.logging.Level.WARNING, "圣徒分身生成失败", failure);
                }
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
        casting = null;
        trapped = false;
    }

    // 分身与本体的施法、眩晕相互独立，只有退场时才统一销毁。
    void tickMirrors() {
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
        for (int i = 0; i < mirrors.length; i++) {
            if (mirrors[i] != null) mirrors[i].close();
            mirrors[i] = null;
        }
        cancel();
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
                if (crossed(t, 20)) {
                    trapped = within(here, target, 3);
                    hit = trapped;
                }
                if (draw) {
                    circle(target, 3);
                    if (t >= 20) for (int i = 0; i < 10; i++) pillar(radial(target, 3, i * Math.PI / 5));
                }
                if (trapped && !within(here, target, 2.45)) pull(target, .65);
            }
            case MIRROR_SPLIT -> { /* 本体只播放召唤动作，分身独立结算。 */ }
            case SANCTUARY -> { if (draw) circle(center, 2); }
            case STAR_RING -> hit = lights.ring(t, center, here);
            case BLINK -> {
                if (crossed(t, 10)) {
                    Location at = target.clone().subtract(target.getDirection().setY(0).multiply(2));
                    if (at.getBlock().isPassable() && at.clone().add(0, 1, 0).getBlock().isPassable()
                            && at.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) boss.teleport(at);
                    center = boss.getLocation();
                }
                if (t >= 10 && draw) circle(center, 3);
                hit = crossed(t, 22) && within(here, center, 3);
            }
            case CROSS_BURST -> {
                if (draw && t <= 30) {
                    for (int sign : new int[]{-1, 1}) {
                        double end = sign * 12, edge = sign * 1.4;
                        for (double w : new double[]{-1.4, 1.4}) {
                            border(edge, w, end, w);
                            border(w, edge, w, end);
                        }
                        border(end, -1.4, end, 1.4);
                        border(-1.4, end, 1.4, end);
                    }
                }
                hit = crossed(t, 30) && onCross(here.getX() - target.getX(), here.getZ() - target.getZ());
            }
            case AWAKEN -> {
                if (draw) circle(center, 1 + 3.0 * t / settings.durationTicks());
            }
            case LAST_PRAYER -> {
                if (boss.getAbsorptionAmount() <= 0) return true;
                if (draw) circle(center, 3.0 * (1 - (double) t / settings.durationTicks()));
                if (crossed(t, settings.durationTicks())) {
                    boss.setHealth(prayerHealth(boss.getHealth(), difficulty.health()));
                    player.spawnParticle(Particle.HEART, center.clone().add(0, 2, 0), 16, .6, .5, .6);
                }
            }
            case GRAVITY_PULL -> {
                double radius = 4;
                int mark = settings.durationTicks() - 10;
                if (draw && t <= mark) circle(center, radius);
                if (t < 29 && t % 4 == 0) pull(center, .48);
                if (crossed(t, mark)) {
                    hit = within(here, center, radius);
                    player.spawnParticle(Particle.END_ROD, center, 90, radius / 2, 1, radius / 2, .08);
                }
            }
        }
        last = t;
        if (hit) {
            player.playSound(here, "minecraft:block.amethyst_block.break", 1, .8f);
            player.damage(settings.damage(), boss);
        }
        return casting != null && t >= settings.durationTicks();
    }

    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 185, 45), 1.65f);

    static boolean onCross(double dx, double dz) {
        return Math.min(Math.abs(dx), Math.abs(dz)) <= 1.4 && Math.max(Math.abs(dx), Math.abs(dz)) <= 12;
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

    private static Location radial(Location origin, double r, double angle) {
        return origin.clone().add(r * Math.cos(angle), 0, r * Math.sin(angle));
    }

    private void pillar(Location at) {
        player.spawnParticle(Particle.END_ROD, at.clone().add(0, 2, 0), 7, .08, 1.6, .08, .01);
    }

    private void circle(Location at, double radius) {
        BossTelegraph.ring(player, at, radius, switch (casting) {
            case AWAKEN, SANCTUARY, LAST_PRAYER -> GOLD;
            default -> BossTelegraph.DANGER;
        });
    }

    private void border(double x, double z, double endX, double endZ) {
        BossTelegraph.line(player, target.clone().add(x, 0, z), target.clone().add(endX, 0, endZ),
                BossTelegraph.DANGER);
    }
}
