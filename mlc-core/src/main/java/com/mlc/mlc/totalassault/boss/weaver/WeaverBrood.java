package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.BossVisual;
import com.mlc.mlc.totalassault.boss.weaver.RuinsWeaver.Model;
import com.mlc.mlc.totalassault.boss.weaver.WeaverSkills.Arena;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.Level;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.SUMMON;

/** 对应圣徒分身的独立召唤物控制器。母蛛只负责调度及伤害归属。 */
final class WeaverBrood {
    private final Model body;
    private final WeaverDifficulty stats;
    private final Arena arena;
    private final List<Young> brood = new ArrayList<>();
    private record Egg(BlockDisplay shell, Location start, Location end, int laid) {}
    private final List<Egg> eggs = new ArrayList<>();

    WeaverBrood(Model body, WeaverDifficulty stats, Arena arena) {
        this.body = body;
        this.stats = stats;
        this.arena = arena;
    }

    boolean active() { return !brood.isEmpty(); }

    boolean contains(java.util.UUID entityId) {
        for (Young young : brood) {
            if (young.model.entity.getUniqueId().equals(entityId)) return true;
        }
        return false;
    }

    void advance(Player player, Location origin, int age, int t) {
        if (t == 1 || t == 10) {
            player.playSound(body.entity.getLocation(), "minecraft:entity.slime.squish", 1f, .85f);
            layEggs(origin, t == 1 ? (stats.broodSize() + 1) / 2 : stats.broodSize() / 2, t);
        }
        tickEggs(player, origin, age, t);
    }

    private record Young(Model model, int born) {}

    private void layEggs(Location origin, int count, int t) {
        Location start = body.bonePoint("silk", origin.clone().subtract(origin.getDirection().multiply(1.4)).add(0, 1, 0));
        for (int i = 0; i < count && brood.size() + eggs.size() < stats.broodSize(); i++) {
            double angle = 2 * Math.PI * (brood.size() + eggs.size()) / stats.broodSize();
            Location end = WeaverSkills.radial(origin, 1.6, angle);
            if (!arena.safe(end)) end = origin.clone();
            BlockDisplay shell = BossVisual.block(start, Material.TURTLE_EGG, 1.35f, 1.35f, 1.35f);
            eggs.add(new Egg(shell, start, end, t));
        }
    }

    private void tickEggs(Player player, Location origin, int age, int t) {
        for (var it = eggs.iterator(); it.hasNext();) {
            Egg egg = it.next();
            int life = t - egg.laid;
            if (life <= 8) {
                Location point = WeaverSkills.jump(egg.start, egg.end, life / 8.0, 1.2);
                point.setPitch(0);
                point.setYaw(0);
                egg.shell.teleport(point);
            } else if (life == 9 || life == 12 || life == 15) {
                float size = life == 12 ? 1.45f : 1.95f;
                BossVisual.shape(egg.shell, 0, 0, 0, size, size, size, 3);
            } else if (life >= 18) {
                it.remove();
                egg.shell.remove();
                Location at = arena.safe(egg.end) ? egg.end : origin;
                WeaverLightShow.debris(player, at, Material.TURTLE_EGG, 14);
                player.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION, at.clone().add(0, .4, 0), 8, .25, .25, .25, .02);
                player.playSound(at, "minecraft:entity.turtle.egg_hatch", .8f, 1.25f);
                if (brood.size() >= stats.broodSize()) continue;
                double hp = stats.youngHealth();
                try {
                    brood.add(new Young(new Model(at, hp, hp, true), age));
                } catch (RuntimeException | LinkageError ex) {
                    body.entity.getServer().getLogger().log(Level.WARNING, "遗迹幼蛛生成失败", ex);
                }
            }
        }
    }

    void clearEggs() {
        for (Egg egg : eggs) egg.shell.remove();
        eggs.clear();
    }

    void tick(Player player, int age, boolean enraged, Predicate<Location> hit) {
        for (var it = brood.iterator(); it.hasNext();) {
            Young young = it.next();
            Mannequin mob = young.model.entity;
            int life = age - young.born;
            if (!mob.isValid() || mob.isDead() || life >= WeaverDifficulty.YOUNG_LIFETIME) {
                it.remove();
                arena.forget(mob);
                young.model.close();
                continue;
            }
            if (life < 9 || !Arena.grounded(mob)) continue;
            Location here = player.getLocation();
            boolean close = here.distanceSquared(mob.getLocation()) <= SUMMON.radius * SUMMON.radius && mob.hasLineOfSight(player);
            boolean moving = !close && arena.step(mob, here, enraged ? .23 : .17, age);
            young.model.face(here);
            young.model.play(moving ? "walk" : "idle");
            if (close && life % (enraged ? 20 : 30) == 0) {
                // 使用母蛛作为伤害来源，沿用总力战属性克制及死亡判定。
                if (!hit.test(mob.getLocation())) return;
            }
        }
    }

    void close() {
        clearEggs();
        for (Young young : brood) {
            arena.forget(young.model.entity);
            young.model.close();
        }
        brood.clear();
    }
}
