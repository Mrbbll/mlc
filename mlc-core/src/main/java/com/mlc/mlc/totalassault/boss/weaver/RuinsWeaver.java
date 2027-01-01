package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import com.mlc.mlc.totalassault.boss.BossAttributes;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill;

import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.tracker.EntityTracker;
import kr.toxicity.model.api.tracker.ModelRotation;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class RuinsWeaver implements AssaultBoss {
    static final String MOTHER = "ruins_weaver";
    static final String YOUNG = "ruins_hatchling";
    static final String NAME = "远古遗迹蛛王";

    /** 跨出战保留暴击眩晕、能量、轮换位置与狂怒状态。 */
    public record Progress(double stun, double charge, int cursor, boolean enraged) {}

    @Override public String id() { return MOTHER; }
    @Override public String displayName() { return NAME; }
    @Override
    public Optional<IntroConfig> intro() {
        return Optional.of(new IntroConfig(
                WeaverDifficulty.INTRO_POINTS,
                WeaverDifficulty.INTRO_TITLE,
                WeaverDifficulty.INTRO_SUBTITLE,
                WeaverDifficulty.INTRO_DIALOGUE,
                WeaverDifficulty.INTRO_TITLE_CHARACTER_TICKS
        ));
    }
    @Override public Set<String> bannedModels() { return Set.of(); }
    @Override public Set<Material> bannedMaterials() { return Set.of(); }
    @Override
    public List<SkillInfo> skillInfo(String difficulty) {
        WeaverDifficulty values = WeaverDifficulty.of(difficulty);
        List<SkillInfo> result = new java.util.ArrayList<>();
        for (Skill skill : Skill.values()) {
            if (!values.skills().contains(skill) || skill == Skill.ULTIMATE) continue;
            result.add(describe(skill, values));
        }
        if (values.skills().contains(Skill.ULTIMATE)) result.add(describe(Skill.ULTIMATE, values));
        return List.copyOf(result);
    }

    private static SkillInfo describe(Skill skill, WeaverDifficulty values) {
        List<String> details;
        if (skill == Skill.ULTIMATE) {
            details = List.of("落丝波次：" + WeaverDifficulty.RAIN_WAVES, "每波蛛网：" + WeaverDifficulty.RAIN_COUNT,
                    "散布半径：" + skill.radius + " 格");
        } else if (skill == Skill.AWAKEN) {
            details = List.of("石柱持续：" + WeaverDifficulty.PILLAR_TICKS / 20 + " 秒", "分布半径：" + skill.radius + " 格");
        } else if (skill.multiplier == 0) {
            details = List.of("持续施法：" + skill.duration + " 刻");
        } else {
            String hit = "单次伤害：" + Math.round(values.damage() * skill.multiplier * 100) / 100.0;
            if (skill == Skill.SUMMON) hit += "　数量：" + values.broodSize();
            if (skill == Skill.BLOOM) hit += "　花朵生命：" + values.flowerHealth();
            boolean lane = skill == Skill.SILK || skill == Skill.PULL || skill == Skill.DASH;
            details = List.of(hit, (lane ? "半宽：" : "半径：") + skill.radius + " 格");
        }
        return new SkillInfo(skill.title, skill.description, details);
    }

    @Override public CombatTypes.Attack attackType(String difficulty) { return WeaverDifficulty.of(difficulty).attackType(); }

    @Override public CombatAttributes.BossAttack bossAttack(String difficulty) { return WeaverDifficulty.of(difficulty).bossAttack(); }

    @Override public CombatAttributes.Defender combatAttributes(String difficulty) {
        return WeaverDifficulty.of(difficulty).combatAttributes();
    }

    @Override public BossAttributes attributes(String difficulty) {
        return new BossAttributes(WeaverDifficulty.of(difficulty).health(), 0, 0);
    }

    @Override public void validate() {
        if (!Bukkit.getPluginManager().isPluginEnabled("BetterModel")) {
            throw new IllegalStateException("BetterModel 未启用，无法使用蛛王模型");
        }
        var required = new java.util.LinkedHashSet<>(List.of("idle", "walk", "stunned",
                "wall_stop", "wall_idle"));
        for (var skill : WeaverDifficulty.Skill.values()) required.add(skill.animation);
        checkModel(MOTHER, required);
        checkModel(YOUNG, List.of("spawn", "idle", "walk"));
    }

    private static void checkModel(String id, Iterable<String> animations) {
        var renderer = BetterModel.model(id)
                .orElseThrow(() -> new IllegalStateException("BetterModel 中未找到模型：" + id));
        for (String name : animations) {
            if (renderer.animation(name).isEmpty()) {
                throw new IllegalStateException("BetterModel 模型 " + id + " 缺少动画：" + name);
            }
        }
    }

    @Override public BossHandle spawn(Location location, String difficulty, double health) {
        var stats = WeaverDifficulty.of(difficulty);
        if (!Double.isFinite(health) || health <= 0 || health > stats.health()) {
            throw new IllegalArgumentException("蛛王血量无效");
        }
        validate();
        Model body = new Model(location, stats.health(), health, false);
        try {
            WeaverSkills controller = new WeaverSkills(body, stats);
            controller.beginIntro();
            return controller;
        } catch (RuntimeException | LinkageError failure) {
            body.close();
            throw failure;
        }
    }

    /** BetterModel 只在实际生成时加载。母蛛和幼蛛各自拥有独立控制器。 */
    static final class Model {
        private static final AnimationModifier LOOP = AnimationModifier.builder().type(AnimationIterator.Type.LOOP).build();
        final Mannequin entity;
        private final EntityTracker tracker;
        private final Set<String> missing = new HashSet<>();
        private String current;
        // 渲染线程只读取主线程写入的角度，不查询 Bukkit 实体。
        private volatile ModelRotation facing;
        private final Set<String> animations;
        private volatile float headAngle, stride = 1;
        private final AnimationModifier gait = AnimationModifier.builder()
                .type(AnimationIterator.Type.LOOP).speed(() -> stride).build();

        Model(Location at, double max, double health, boolean young) {
            String model = young ? YOUNG : MOTHER;
            if (!young && !at.getChunk().load()) throw new IllegalStateException("Cannot load ruins_weaver chunk at " + at);
            entity = at.getWorld().spawn(at, Mannequin.class, mob -> {
                Objects.requireNonNull(mob.getAttribute(Attribute.MAX_HEALTH)).setBaseValue(max);
                mob.setHealth(health);
                mob.setImmovable(false);
                mob.setGravity(true);
                Objects.requireNonNull(mob.getAttribute(Attribute.KNOCKBACK_RESISTANCE)).setBaseValue(1);
                mob.setPersistent(false);
                mob.setInvulnerable(false);
                mob.customName(TaText.line(young ? "<#90ad59>遗迹幼蛛" : "<#ebc35a><b>" + NAME));
                mob.setCustomNameVisible(!young);
            });
            try {
                if (!entity.isValid()) throw new IllegalStateException(model + " spawn rejected at " + at);
                var renderer = BetterModel.model(model).orElseThrow();
                animations = Set.copyOf(renderer.animations().keySet());
                tracker = renderer.getOrCreate(BukkitAdapter.adapt(entity));
            } catch (RuntimeException | LinkageError e) {
                entity.remove();
                throw e;
            }
            try {
                facing = new ModelRotation(0, entity.getYaw());
                tracker.rotation(() -> facing);
                if (!young) for (var bone : tracker.bones()) {
                    if (bone.name().name().equals("mask")) {
                        bone.addLocalRotModifier(part -> part == bone, q -> q.rotateY(-headAngle));
                        break;
                    }
                }
                play(young ? "spawn" : "idle");
            } catch (RuntimeException | LinkageError e) {
                close();
                throw e;
            }
        }

        void watch(Location target) {
            Location at = entity.getLocation();
            float yaw = at.clone().setDirection(target.toVector().subtract(at.toVector())).getYaw();
            double delta = Math.IEEEremainder(yaw-at.getYaw(),360);
            headAngle = (float)Math.toRadians(Math.clamp(delta,-32,32));
        }

        void stride(double rate) { stride = (float)Math.clamp(rate,.55,1.55); }

        void face(Location target) {
            headAngle = 0;
            Location here = entity.getLocation();
            double dx = target.getX() - here.getX(), dz = target.getZ() - here.getZ();
            if (dx * dx + dz * dz < .001) return;
            turn((float) Math.toDegrees(Math.atan2(-dx, dz)));
        }

        void turn(float yaw) {
            entity.setRotation(yaw, 0);
            entity.setBodyYaw(yaw);
            facing = new ModelRotation(0, yaw);
        }

        boolean ensureVisible(Player player) {
            if (tracker.isClosed()) return false;
            var id = player.getUniqueId();
            if (!tracker.isSpawned(id)) tracker.registry().spawnIfNotSpawned(BukkitAdapter.adapt(player));
            return tracker.isSpawned(id);
        }

        Location bonePoint(String name, Location fallback) {
            for (var bone : tracker.bones()) {
                if (!bone.name().name().equals(name)) continue;
                var offset = bone.worldPosition();
                return entity.getLocation().add(offset.x(), offset.y(), offset.z());
            }
            return fallback;
        }

        void enrage() {
            for (var bone : tracker.bones()) {
                if (bone.name().name().matches(".*(flower|petal|bloom|bud|pollen|corolla).*")) {
                    bone.tint(part -> true, 0xFF773F);
                }
            }
            tracker.forceUpdate(true);
        }

        void play(String animation) {
            if (!animations.contains(animation)) {
                animation = switch (animation) {
                    case "wall_walk" -> "wall_climb";
                    case "wall_silk" -> "wall_idle";
                    case "wall_fall" -> "stunned";
                    case "strafe_left", "strafe_right", "sprint", "back_jump" -> "walk";
                    case "stalk", "hurt" -> "idle";
                    default -> animation;
                };
            }
            if (animation.equals(current)) return;
            if (current != null) tracker.stopAnimation(current);
            current = null;
            var modifier = switch (animation) {
                case "walk", "sprint", "strafe_left", "strafe_right", "wall_walk" -> gait;
                case "idle", "wall_idle", "wall_climb", "stunned", "stalk" -> LOOP;
                default -> AnimationModifier.DEFAULT;
            };
            if (tracker.animate(animation, modifier)) current = animation;
            else if (missing.add(animation)) Bukkit.getLogger().warning("蛛王模型缺少动画：" + animation);
        }

        void close() {
            try { tracker.close(); }
            catch (RuntimeException | LinkageError failure) {
                Bukkit.getLogger().log(java.util.logging.Level.WARNING, "释放蛛王模型失败", failure);
            }
            finally { entity.remove(); }
        }
    }

    /** 镜头由 BattleManager 管理。这里只编排模型与声画，不进入技能状态机。 */
    static final class Intro extends BukkitRunnable {
        private final Model body;
        private int elapsed, waiting;
        private Player viewer;

        Intro(Model body) {
            this.body = body;
        }

        void begin() {
            body.turn(180f);
            runTaskTimer(JavaPlugin.getProvidingPlugin(RuinsWeaver.class), 1, 1);
        }

        @Override public void run() {
            if (!body.entity.isValid()) { cancel(); return; }
            if (viewer == null) {
                // 镜头可能延迟加载，按玩家实际绑定镜头的时刻起算。
                for (Player p : body.entity.getWorld().getPlayers()) {
                    if (p.getGameMode() == GameMode.SPECTATOR && p.getSpectatorTarget() instanceof ItemDisplay) {
                        viewer = p;
                        break;
                    }
                }
                if (viewer == null) {
                    if (++waiting > 105) cancel();
                    return;
                }
                body.ensureVisible(viewer);
                body.play("temple_awaken");
            }
            Location center = body.entity.getLocation();
            int t = ++elapsed;
            if (t == 60) body.play("rage");
            WeaverLightShow.intro(viewer, center, body, t);
            if (t >= 105) {
                body.play("idle");
                cancel();
            }
        }
    }
}
