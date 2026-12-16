package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import com.mlc.mlc.totalassault.boss.BossAttributes;
import com.mlc.mlc.totalassault.boss.BossHandle;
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
import java.util.Set;

public final class RuinsWeaver implements AssaultBoss {
    static final String MOTHER = "ruins_weaver";
    static final String YOUNG = "ruins_hatchling";
    static final String NAME = "远古遗迹蛛王";

    @Override public String id() { return MOTHER; }
    @Override public String displayName() { return NAME; }
    @Override public Set<String> bannedModels() { return Set.of(); }
    @Override public Set<Material> bannedMaterials() { return Set.of(); }
    @Override public List<SkillInfo> skillInfo(String difficulty) { return WeaverDifficulty.of(difficulty).menu(); }
    @Override public CombatTypes.Attack attackType(String difficulty) { return WeaverDifficulty.of(difficulty).attackType(); }

    @Override public CombatAttributes.Defender combatAttributes(String difficulty) {
        return new CombatAttributes.Defender(CombatTypes.Defense.HEAVY, WeaverDifficulty.of(difficulty).resistance());
    }

    @Override public BossAttributes attributes(String difficulty) {
        return new BossAttributes(WeaverDifficulty.of(difficulty).health(), 0, 0);
    }

    @Override public void validate() {
        if (!Bukkit.getPluginManager().isPluginEnabled("BetterModel")) {
            throw new IllegalStateException("BetterModel 未启用，无法使用蛛王模型");
        }
        var required = new java.util.LinkedHashSet<>(List.of("idle", "walk", "stunned",
                "wall_stop", "wall_idle", "wall_start"));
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
        return new WeaverSkills(new Body(location, stats.health(), health, false), stats);
    }

    /** BetterModel 只在实际生成时加载。母蛛和幼蛛各自拥有独立控制器。 */
    static final class Body {
        private static final AnimationModifier LOOP = AnimationModifier.builder().type(AnimationIterator.Type.LOOP).build();
        final Mannequin entity;
        private final EntityTracker tracker;
        private final Set<String> missing = new HashSet<>();
        private String current;
        // 渲染线程只读取主线程写入的角度，不查询 Bukkit 实体。
        private volatile ModelRotation facing;

        Body(Location at, double max, double health, boolean young) {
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
                tracker = BetterModel.model(model).orElseThrow().getOrCreate(BukkitAdapter.adapt(entity));
            } catch (RuntimeException | LinkageError e) {
                entity.remove();
                throw e;
            }
            try {
                facing = new ModelRotation(0, entity.getYaw());
                tracker.rotation(() -> facing);
                play(young ? "spawn" : "idle");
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

        void enrage() {
            for (var bone : tracker.bones()) {
                if (bone.name().name().matches(".*(flower|petal|bloom|bud|pollen|corolla).*")) {
                    bone.tint(part -> true, 0xFF773F);
                }
            }
            tracker.forceUpdate(true);
        }

        void play(String animation) {
            if (animation.equals(current)) return;
            if (current != null) tracker.stopAnimation(current);
            current = null;
            var modifier = switch (animation) {
                case "walk", "idle", "wall_idle", "wall_climb", "stunned" -> LOOP;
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
}
