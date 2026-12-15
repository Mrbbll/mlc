package com.mlc.mlc.totalassault.boss.saint;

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
        return fraction <= .10 ? 3 : fraction <= .35 ? 2 : fraction <= .70 ? 1 : 0;
    }

    private static final List<Skill> ORDER = List.of(Skill.JUDGMENT, Skill.CROSS_BURST, Skill.HOLY_PRISON,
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
    private final List<DummyTracker> echoes = new ArrayList<>();
    private final List<Location> origins = new ArrayList<>();
    private Skill casting;
    private Location center, target;
    private int last, cursor, stage;
    private long started;
    private boolean trapped;
    private double originalAbsorptionCap;
    private final Location[] locks = new Location[3];

    double ordinaryDamage(double damage) {
        return stage >= 1 && difficulty.hasSkill(Skill.AWAKEN) ? damage * 1.25 : damage;
    }
    private boolean due;

    SaintRites(Mannequin boss, Player player, Saint.Model model, SaintDifficulty difficulty, Saint.Progress progress) {
        this.boss = boss;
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
            Vector side = center.getDirection().setY(0).rotateAroundY(Math.PI / 2).multiply(4);
            origins.add(center);
            for (int sign : new int[]{-1, 1}) {
                Location at = center.clone().add(side.clone().multiply(sign));
                origins.add(at);
                DummyTracker copy = image(at, player, "mirror_split");
                if (copy != null) echoes.add(copy);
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
        origins.clear();
        echoes.forEach(DummyTracker::close);
        echoes.clear();
    }

    /** 跨过命中刻时也只结算一次，不依赖正好命中某个系统时间。 */
    private boolean crossed(int tick, int event) { return last < event && tick >= event; }

    boolean advance(long now) {
        var settings = difficulty.rite(casting);
        int t = (int) Math.min(settings.durationTicks(), (now - started) / 50_000_000L);
        if (t <= last) return false;
        boolean draw = t % 2 == 0;
        boolean hit = false;
        Location here = player.getLocation();
        switch (casting) {
            case JUDGMENT -> {
                // 固定三排落点，交错留出通道，预警与命中共用同一组坐标。
                for (int row = 0; row < 3; row++) {
                    int mark = 18 + row * 13;
                    boolean impact = crossed(t, mark);
                    if (!impact && (!draw || t > mark || t < mark - 18)) continue;
                    for (int x = -12; x <= 12; x += 2) {
                        if (Math.abs(x - (row == 1 ? 2 : -2)) <= 1) continue;
                        Location at = target.clone().add(x, 0, (row - 1) * 3);
                        if (impact) {
                            pillar(at);
                            hit |= within(here, at, 1.65);
                        } else dot(at);
                    }
                }
            }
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
            case MIRROR_SPLIT -> {
                // 本体先施放连环，两个镜像各自重新瞄准并延迟复现。
                for (int i = 0; i < origins.size(); i++) {
                    int start = 8 + 12 * i;
                    if (crossed(t, start)) {
                        locks[i] = here.clone();
                        if (i == 0) model.play("normal_attack");
                        else if (i <= echoes.size()) echoes.get(i - 1).animate("normal_attack");
                        Location source = origins.get(i);
                        Vector step = here.toVector().subtract(source.toVector()).multiply(.05);
                        for (int j = 0; j < 20; j++) dot(source.clone().add(step.clone().multiply(j)));
                    }
                    if (t < start) continue;
                    if (draw && t < start + 16) circle(locks[i], 2.5);
                    if (crossed(t, start + 16)) {
                        pillar(locks[i]);
                        hit |= within(here, locks[i], 2.5);
                    }
                }
            }
            case SANCTUARY -> { if (draw) circle(center, 2); }
            case STAR_RING -> {
                for (int i = 1; i <= 3; i++) {
                    int mark = i * 16;
                    if (draw && t >= mark - 16 && t <= mark) circle(center, 4 * i);
                    if (crossed(t, mark)) hit |= Math.abs(horizontal(here, center) - 4 * i) <= 1.25;
                }
            }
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
                if (draw && t <= 30) for (int i = -12; i <= 12; i++) {
                    dot(target.clone().add(i, 0, 0));
                    dot(target.clone().add(0, 0, i));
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
                    boss.setHealth(Math.min(difficulty.health(), boss.getHealth() + difficulty.health() * .08));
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
        player.spawnParticle(Particle.END_ROD, at.clone().add(0, 2, 0), 18, .08, 1.6, .08, .01);
    }

    private void circle(Location at, double radius) {
        int count = Math.max(24, (int) (radius * 8));
        for (int i = 0; i < count; i++) dot(radial(at, radius, i * 2 * Math.PI / count));
    }

    private void dot(Location at) {
        player.spawnParticle(Particle.DUST, at.add(0, .18, 0), 1, 0, 0, 0, 0,
                new Particle.DustOptions(stage >= 2 ? Color.fromRGB(255, 77, 154) : Color.fromRGB(255, 215, 110), 1.2f));
    }
}
