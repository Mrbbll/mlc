package com.mlc.mlc.totalassault.boss.wyvern;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import com.mlc.mlc.totalassault.boss.BossAttributes;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.wyvern.WyvernDifficulty.Skill;

import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.tracker.EntityTracker;
import kr.toxicity.model.api.tracker.ModelRotation;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class Wyvern implements AssaultBoss {
    static final String MODEL_ID = "crown_wyvern";
    static final String NAME = "极冠飞龙";
    public record Progress(double stun, double charge, int cursor, boolean winter) {}

    @Override public String id() { return MODEL_ID; }
    @Override public String displayName() { return NAME; }
    @Override
    public Optional<IntroConfig> intro() {
        return Optional.of(new IntroConfig(
                WyvernDifficulty.INTRO_POINTS,
                WyvernDifficulty.INTRO_TITLE,
                WyvernDifficulty.INTRO_SUBTITLE,
                WyvernDifficulty.INTRO_DIALOGUE,
                WyvernDifficulty.INTRO_TITLE_CHARACTER_TICKS
        ));
    }
    @Override public Set<String> bannedModels() { return Set.of(); }
    @Override public Set<Material> bannedMaterials() { return Set.of(); }
    @Override
    public List<SkillInfo> skillInfo(String difficulty) {
        WyvernDifficulty values = WyvernDifficulty.of(difficulty);
        List<SkillInfo> result = new java.util.ArrayList<>();
        for (Skill skill : Skill.values()) {
            if (!values.skills().contains(skill) || skill == Skill.ULTIMATE) continue;
            result.add(describe(skill, values));
        }
        if (values.skills().contains(Skill.ULTIMATE)) result.add(describe(Skill.ULTIMATE, values));
        return List.copyOf(result);
    }

    private static SkillInfo describe(Skill skill, WyvernDifficulty values) {
        return new SkillInfo(skill.title, skill.description, List.of(
                "单次伤害：" + Math.round(values.damage() * skill.multiplier * 100) / 100.0,
                "预警：" + skill.delay + " 刻", skill.range));
    }

    @Override public CombatTypes.Attack attackType(String difficulty) { return WyvernDifficulty.of(difficulty).attackType(); }

    @Override public CombatAttributes.BossAttack bossAttack(String difficulty) { return WyvernDifficulty.of(difficulty).bossAttack(); }

    @Override public CombatAttributes.Defender combatAttributes(String difficulty) {
        return WyvernDifficulty.of(difficulty).combatAttributes();
    }

    @Override public BossAttributes attributes(String difficulty) {
        return new BossAttributes(WyvernDifficulty.of(difficulty).health(), 0, 0);
    }

    @Override public void validate() {
        if (!Bukkit.getPluginManager().isPluginEnabled("BetterModel")) {
            throw new IllegalStateException("BetterModel 未启用，无法使用飞龙模型");
        }
        var required = new HashSet<>(List.of("idle", "takeoff", "fly", "land", "crash", "stunned", "hurt", "death", "bank_left", "bank_right", "air_hit"));
        for (Skill skill : Skill.values()) required.add(skill.animation);
        checkModel(MODEL_ID, required);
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
        var stats = WyvernDifficulty.of(difficulty);
        if (!Double.isFinite(health) || health <= 0 || health > stats.health()) {
            throw new IllegalArgumentException("飞龙血量无效");
        }
        validate();
        Model body = new Model(location, stats.health(), health);
        try {
            WyvernSkills controller = new WyvernSkills(body, stats);
            controller.beginIntro();
            return controller;
        } catch (RuntimeException | LinkageError failure) {
            body.close();
            throw failure;
        }
    }

    static final class Model {
        private static final AnimationModifier LOOP = AnimationModifier.builder().type(AnimationIterator.Type.LOOP).build();
        final Mannequin entity;
        private final EntityTracker tracker;
        private final Set<String> missing = new HashSet<>();
        private String current;
        private int frame;

        // 与 Blockbench 右翼下压的局部最低点同步。
        void soundTick(Player player) {
            if (current == null) return;
            int t = ++frame;
            boolean down = switch (current) {
                case "takeoff" -> t == 18;
                case "land" -> t == 13;
                case "fly" -> t % 28 == 11;
                case "bank_left", "bank_right" -> t % 28 == 10;
                case "dive" -> t % 22 == 10;
                case "wing" -> t == 26;
                case "air_crystal" -> t == 9 || t == 33;
                case "air_breath" -> t == 9 || t == 31;
                case "air_winter" -> t == 11 || t == 40;
                case "air_hail" -> t == 10 || t == 34 || t == 59;
                case "blizzard" -> t == 28 || t == 64 || t == 100;
                case "skim" -> t == 6;
                case "sweep" -> t == 8 || t == 32;
                default -> false;
            };
            if (down) player.playSound(entity.getLocation(),"minecraft:entity.ender_dragon.flap",1.5f,.88f);
        }
        // 渲染线程只读取主线程写入的角度，不查询 Bukkit 实体。
        private volatile ModelRotation facing;

        Model(Location at, double max, double health) {
            String model = MODEL_ID;
            if (!at.getChunk().load()) throw new IllegalStateException("Cannot load crown_wyvern chunk at " + at);
            entity = at.getWorld().spawn(at, Mannequin.class, mob -> {
                Objects.requireNonNull(mob.getAttribute(Attribute.MAX_HEALTH)).setBaseValue(max);
                mob.setHealth(health);
                mob.setImmovable(false);
                mob.setGravity(false);
                Objects.requireNonNull(mob.getAttribute(Attribute.SCALE)).setBaseValue(1.8);
                Objects.requireNonNull(mob.getAttribute(Attribute.KNOCKBACK_RESISTANCE)).setBaseValue(1);
                mob.setPersistent(false);
                mob.setInvulnerable(false);
                mob.customName(TaText.line("<#91eaff><b>" + NAME));
                mob.setCustomNameVisible(true);
            });
            try {
                if (!entity.isValid()) throw new IllegalStateException(model + " spawn rejected at " + at);
                tracker = BetterModel.model(model).orElseThrow().getOrCreate(BukkitAdapter.adapt(entity));
            } catch (RuntimeException | LinkageError e) {
                entity.remove();
                throw e;
            }
            try {
                facing = new ModelRotation(0, entity.getYaw());
                tracker.rotation(() -> facing);
                play("idle");
            } catch (RuntimeException | LinkageError e) {
                close();
                throw e;
            }
        }

        void face(Location target) {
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

        void play(String animation) {
            if (animation.startsWith("air_") && BetterModel.model(MODEL_ID).orElseThrow().animation(animation).isEmpty()) {
                animation = animation.substring(4);
            }
            if (animation.equals(current)) return;
            if (current != null) tracker.stopAnimation(current);
            current = null;
            frame = 0;
            var modifier = switch (animation) {
                case "fly", "idle", "dive", "stunned", "bank_left", "bank_right" -> LOOP;
                default -> AnimationModifier.DEFAULT;
            };
            if (tracker.animate(animation, modifier)) current = animation;
            else if (missing.add(animation)) Bukkit.getLogger().warning("飞龙模型缺少动画：" + animation);
        }

        // 真身随死亡事件移除，用仅对挑战者可见的模型播放最后 48 刻。
        void death(Player player, org.bukkit.plugin.java.JavaPlugin plugin) {
            if (!plugin.isEnabled() || !player.isOnline() || player.getWorld() != entity.getWorld()) return;
            var copy = BetterModel.model(MODEL_ID).orElseThrow().create(BukkitAdapter.adapt(entity.getLocation()));
            try {
                copy.spawn(BukkitAdapter.adapt(player));
                copy.animate("death");
                plugin.getServer().getScheduler().runTaskLater(plugin, copy::close, 48L);
            } catch (RuntimeException | LinkageError failure) {
                copy.close();
                throw failure;
            }
        }

        void close() {
            try { tracker.close(); }
            catch (RuntimeException | LinkageError failure) {
                Bukkit.getLogger().log(java.util.logging.Level.WARNING, "释放飞龙模型失败", failure);
            }
            finally { entity.remove(); }
        }
    }

}
