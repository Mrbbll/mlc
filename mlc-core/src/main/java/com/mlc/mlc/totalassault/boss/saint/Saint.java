package com.mlc.mlc.totalassault.boss.saint;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import com.mlc.mlc.totalassault.boss.BossAttributes;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.TaText;
import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.tracker.EntityTracker;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mannequin;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;

/** 圣徒定义；使用假人承载 BetterModel 模型。 */
public final class Saint implements AssaultBoss {
    static final String DISPLAY_NAME = "第七圣徒";
    static final String MODEL_ID = "saint";
    /** 保留旧存档的两条进度，V2 另存阶段和轮换位置。 */
    public record Progress(double ultimate, double stun, int phase, int rotation) {
        public Progress(double ultimate, double stun) { this(ultimate, stun, 0, 0); }
    }
    @Override public String id() { return MODEL_ID; }
    @Override public String displayName() { return DISPLAY_NAME; }
    @Override
    public Optional<IntroConfig> intro() {
        return Optional.of(new IntroConfig(
                SaintDifficulty.INTRO_POINTS,
                SaintDifficulty.INTRO_TITLE,
                SaintDifficulty.INTRO_SUBTITLE,
                SaintDifficulty.INTRO_DIALOGUE,
                SaintDifficulty.INTRO_TITLE_CHARACTER_TICKS
        ));
    }
    @Override public CombatTypes.Attack attackType(String difficulty) { return SaintDifficulty.attackType(difficulty); }
    @Override public CombatAttributes.BossAttack bossAttack(String difficulty) { return SaintDifficulty.bossAttack(difficulty); }
    @Override public CombatAttributes.Defender combatAttributes(String difficulty) { return SaintDifficulty.combatAttributes(difficulty); }
    @Override public Set<String> bannedModels() { return Set.of(); }
    @Override public Set<Material> bannedMaterials() { return Set.of(); }

    /** 根据实际启用的技能和本难度参数生成菜单说明。 */
    @Override
    public List<SkillInfo> skillInfo(String difficulty) {
        SaintDifficulty values = SaintDifficulty.of(difficulty);
        boolean showRites = Bukkit.getServer() == null || (Bukkit.getPluginManager().isPluginEnabled("BetterModel")
                && BetterModel.model(MODEL_ID).filter(m -> enhanced(m.animations().keySet())).isPresent());
        List<SkillInfo> result = new ArrayList<>();
        for (SaintDifficulty.Skill skill : SaintDifficulty.Skill.values()) {
            if (!values.hasSkill(skill) || (skill.isRite() && !showRites)) continue;
            List<String> details = new ArrayList<>();
            var settings = values.skills().get(skill);
            if (settings instanceof SaintDifficulty.AreaSkill area) {
                details.add("伤害：" + area.damage() + (skill == SaintDifficulty.Skill.ULTIMATE
                        ? "　范围：全场" : "　范围：" + area.radius() + " 格"));
                details.add("预警：" + area.warningTicks() + " 刻　攻击次数：" + area.strikes());
                if (area.zoneDurationTicks() > 0 && area.zoneIntervalTicks() > 0) {
                    details.add("持续伤害区：每 " + area.zoneIntervalTicks() + " 刻 " + area.zoneDamage()
                            + " 伤害，持续 " + area.zoneDurationTicks() + " 刻");
                }
                if (area.slownessTicks() > 0) details.add("迟缓：" + (area.slownessAmplifier() + 1) + " 级，持续 " + area.slownessTicks() + " 刻");
            } else if (settings instanceof SaintDifficulty.ProjectileSkill projectile) {
                details.add("每发伤害：" + projectile.damage() + "　发射间隔：" + projectile.intervalTicks() + " 刻");
                if (projectile.freezeTicks() > 0) details.add("霜冻：" + projectile.freezeTicks() + " 刻");
            } else if (settings instanceof SaintDifficulty.MirrorSkill mirror) {
                details.add("每只生命：" + mirror.health() + "　数量：2");
                details.add("单次伤害：" + mirror.damage() + "　冷却：" + mirror.cooldownTicks() + " 刻");
                details.add("分身存活至被击杀或本次出战结束");
            } else if (settings instanceof SaintDifficulty.RiteSkill rite) {
                if (skill == SaintDifficulty.Skill.HOLY_PRISON) {
                    details.add("预警：" + SaintRites.PRISON_WARNING + " 刻　封锁："
                            + (rite.durationTicks() - SaintRites.PRISON_WARNING) + " 刻");
                    details.add("间隔：" + rite.recoveryTicks() + " 刻");
                } else {
                    details.add("持续：" + rite.durationTicks() + " 刻　间隔：" + rite.recoveryTicks() + " 刻");
                }
                if (rite.damage() > 0) details.add("单次伤害：" + rite.damage());
            }
            result.add(new SkillInfo(skill.displayName(), skill.description(), List.copyOf(details)));
        }
        return List.copyOf(result);
    }

    /** 新旧模型共用 saint，按新增技能动画识别版本。 */
    static boolean enhanced(Set<String> animations) {
        for (var rite : SaintDifficulty.Skill.values()) {
            if (rite.isRite() && animations.contains(rite.animation())) return true;
        }
        return false;
    }

    /** 在准备挑战和扣票前确认模型已经加载。 */
    @Override
    public void validate() {
        if (!Bukkit.getPluginManager().isPluginEnabled("BetterModel")) {
            throw new IllegalStateException("BetterModel 未启用，无法使用圣徒模型");
        }
        var renderer = BetterModel.model(MODEL_ID)
                .orElseThrow(() -> new IllegalStateException("BetterModel 中未找到圣徒模型：" + MODEL_ID));
        if (!enhanced(renderer.animations().keySet())) return;
        for (String animation : SaintRites.requiredAnimations()) {
            if (renderer.animation(animation).isEmpty()) {
                throw new IllegalStateException("圣徒模型 saint 缺少动画：" + animation);
            }
        }
    }

    @Override
    public BossAttributes attributes(String difficulty) {
        SaintDifficulty values = SaintDifficulty.of(difficulty);
        return new BossAttributes(values.health(), 0, 0);
    }

    @Override
    public BossHandle spawn(Location location, String difficulty, double health) {
        validate();
        BossAttributes attributes = attributes(difficulty);
        if (!Double.isFinite(health) || health <= 0 || health > attributes.health()) throw new IllegalArgumentException("圣徒血量无效");
        Mannequin entity = Objects.requireNonNull(location.getWorld()).spawn(location, Mannequin.class, mannequin -> {
            Objects.requireNonNull(mannequin.getAttribute(Attribute.MAX_HEALTH)).setBaseValue(attributes.health());
            mannequin.setHealth(health);
            mannequin.setInvulnerable(false);
            mannequin.setImmovable(true);
            mannequin.setPersistent(true);
            // 使用总力战 Boss 名称，避免死亡消息显示原版假人名称。
            mannequin.customName(TaText.line("<#ffd166><b>" + DISPLAY_NAME));
            mannequin.setCustomNameVisible(true);
        });
        try {
            return new SaintSkills(entity, attributes.health(), new Model(entity), SaintDifficulty.of(difficulty));
        } catch (RuntimeException | LinkageError exception) {
            // 模型绑定失败时不要留下没有控制器的假人。
            entity.remove();
            throw exception;
        }
    }

    /** 绑定 BetterModel 模型，并管理当前技能动画。 */
    static final class Model {
        private static final String IDLE = "idle";
        private static final String LEGACY_IDLE = "\tidle";
        private static final AnimationModifier IDLE_LOOP = AnimationModifier.builder()
                .type(AnimationIterator.Type.LOOP)
                .build();

        private final EntityTracker tracker;
        private final Set<String> reportedFailures = new HashSet<>();
        private String currentAnimation;
        final boolean enhanced;
        private final Set<String> animations;
        private String resting = IDLE;

        Model(Mannequin entity) {
            this(entity, false);
        }

        Model(Mannequin entity, boolean mirror) {
            var renderer = BetterModel.model(MODEL_ID)
                    .orElseThrow(() -> new IllegalStateException("BetterModel 中未找到圣徒模型：" + MODEL_ID));
            animations = Set.copyOf(renderer.animations().keySet());
            enhanced = Saint.enhanced(animations);
            tracker = renderer.getOrCreate(BukkitAdapter.adapt(entity));
            try {
                if (mirror) {
                    tint(0x74E3FF);
                    play("mirror_split");
                } else if (enhanced) play("intro");
                else idle();
            } catch (RuntimeException | LinkageError failure) {
                tracker.close();
                throw failure;
            }
        }

        void phase(int phase) {
            resting = switch (phase) {
                case 1 -> "idle_phase2";
                case 2 -> "idle_fallen";
                case 3 -> "idle_final";
                default -> IDLE;
            };
            if (phase < 2) return;
            tint(phase == 2 ? 0xDB7BF6 : 0xFF476F);
        }

        private void tint(int color) {
            for (var bone : tracker.bones()) {
                if (bone.name().name().matches("(wing_.*|arc_.*|orbit|mandala|heart|range)")) {
                    bone.tint(b -> true, color);
                }
            }
            tracker.forceUpdate(true);
        }

        /** 技能结束后恢复待机；兼容模型文件中名称带前导制表符的旧动画。 */
        void idle() {
            if (resting.equals(currentAnimation) || LEGACY_IDLE.equals(currentAnimation)) return;
            if (switchAnimation(resting, IDLE_LOOP) || switchAnimation(LEGACY_IDLE, IDLE_LOOP)) return;
            stop();
            if (reportedFailures.add(IDLE)) {
                Bukkit.getLogger().warning("圣徒待机动画无法播放，请检查 BetterModel 模型中的动画名称：idle");
            }
        }

        /** 新技能会替换上一技能的动画，避免循环动画在技能结束后继续播放。 */
        void play(String animation) {
            if (!animations.contains(animation)) {
                animation = switch (animation) {
                    case "hover" -> resting;
                    case "glide_forward", "glide_back", "dodge_left", "dodge_right" -> "walk";
                    case "shield_break" -> "hurt";
                    case "counter" -> "shockwave";
                    default -> animation;
                };
            }
            if (animation.equals(resting)) { idle(); return; }
            var modifier = switch (animation) {
                case "stunned", "walk", "move", "hover", "glide_forward", "glide_back" -> IDLE_LOOP;
                default -> AnimationModifier.DEFAULT;
            };
            if (switchAnimation(animation, modifier)) return;
            if (reportedFailures.add(animation)) {
                Bukkit.getLogger().warning("圣徒动画无法播放，请检查 BetterModel 模型中的动画名称：" + animation);
            }
            idle();
        }

        private boolean switchAnimation(String animation, AnimationModifier modifier) {
            if (!tracker.animate(animation, modifier)) return false;
            if (!animation.equals(currentAnimation)) stop();
            currentAnimation = animation;
            return true;
        }

        private void stop() {
            if (currentAnimation == null) return;
            tracker.stopAnimation(currentAnimation);
            currentAnimation = null;
        }

        void close() { stop(); tracker.close(); }
    }

}
