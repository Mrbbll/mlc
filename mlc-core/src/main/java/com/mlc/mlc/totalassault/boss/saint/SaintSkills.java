package com.mlc.mlc.totalassault.boss.saint;

import com.google.gson.Gson;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.AssaultBossBar;
import com.mlc.mlc.totalassault.TaText;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.BlockDisplay;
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
import java.util.concurrent.ThreadLocalRandom;

/**
 * 圣徒的一次出战技能控制器，所有世界和实体操作均在服务端主线程执行。
 *
 * 普通攻击：在玩家当前位置生成圆形预警，多次攻击时每次重新锁定位置。
 * 落雷：锁定玩家当前位置，预警后对圆形区域造成伤害。
 * 冲击波：向玩家方向释放扇形攻击。
 * 大招：战斗期间持续积攒进度，满值时攻击安全区外的玩家。
 * 移动追踪弹：每次施放依次经过难度表指定的全部固定点，途中发射追踪弹；未配置点位时跳过。
 * 头顶弹幕：在圣徒上方随机偏移的位置持续发射弹幕，弹幕沿发射时的方向飞行。
 *
 * 普通技能按难度表和冷却轮流选择；大招可以打断普通技能，眩晕会中断当前普通技能。
 * 各技能的伤害、范围、时间及可用技能在 SaintDifficulty 中按难度调整。
 * 技能音效使用原版声音，仅发送给本次挑战玩家；音效名称、音量和音调在下方统一调整。
 * 已生成的弹幕由本控制器维护，在出战结束时统一清理。
 */
final class SaintSkills implements BossHandle {
    private static final Gson GSON = new Gson();
    private static final double FULL = 100;
    /** 圣徒战斗台词；每 20 秒随机选择一句，仅挑战玩家可见。 */
    private static final List<String> DIALOGUES = List.of(
            "<#f8e5a0>「此刻，群星将为汝等送葬。」",
            "<#f8e5a0>「神明不再垂怜，唯有终焉永存。」",
            "<#f8e5a0>「见证吧，此即万象归墟之刻！」",
            "<#f8e5a0>「以吾之名，宣告此世终末。」",
            "<#f8e5a0>「时间、空间、因果……皆归于虚无！」",
            "<#f8e5a0>「天幕倾覆，星海沉沦。」",
            "<#f8e5a0>「星辰坠落之时，便是尔等葬身之日。」",
            "<#f8e5a0>「汝逃得过幻影，却逃不过宿命。」",
            "<#f8e5a0>「僭越神权者，当受天诛！」"
    );
    /** 音效标识、音量与音调；替换为资源包音效时可直接修改声音标识。 */
    private record SoundCue(String sound, float volume, float pitch) {}
    private record SkillSounds(SoundCue start, SoundCue hit) {}

    private static final SkillSounds NORMAL_SOUNDS = new SkillSounds(
            new SoundCue("minecraft:entity.player.attack.sweep", 1.0f, 1.0f),
            new SoundCue("minecraft:entity.player.attack.strong", 1.0f, 1.0f));
    private static final SkillSounds LIGHTNING_SOUNDS = new SkillSounds(
            new SoundCue("minecraft:block.beacon.ambient", 0.8f, 1.5f),
            new SoundCue("minecraft:entity.lightning_bolt.thunder", 0.8f, 1.3f));
    private static final SkillSounds SHOCKWAVE_SOUNDS = new SkillSounds(
            new SoundCue("minecraft:entity.warden.sonic_charge", 0.9f, 1.2f),
            new SoundCue("minecraft:entity.warden.sonic_boom", 1.0f, 1.2f));
    private static final SkillSounds ULTIMATE_SOUNDS = new SkillSounds(
            new SoundCue("minecraft:entity.ender_dragon.growl", 0.9f, 0.8f),
            new SoundCue("minecraft:entity.generic.explode", 1.0f, 0.8f));
    private static final SkillSounds MOVE_SOUNDS = new SkillSounds(
            new SoundCue("minecraft:entity.illusioner.prepare_mirror", 0.8f, 1.1f),
            new SoundCue("minecraft:block.glass.break", 0.8f, 1.4f));
    private static final SkillSounds BARRAGE_SOUNDS = new SkillSounds(
            new SoundCue("minecraft:block.amethyst_block.chime", 0.8f, 1.2f),
            new SoundCue("minecraft:entity.arrow.hit_player", 0.8f, 1.0f));
    private static final SoundCue TRACKING_SHOT = new SoundCue("minecraft:entity.snowball.throw", 0.6f, 1.3f);
    private static final SoundCue BARRAGE_SHOT = new SoundCue("minecraft:entity.arrow.shoot", 0.45f, 1.6f);
    private static final SoundCue LIGHTNING_ZONE_TICK = new SoundCue("minecraft:block.beacon.deactivate", 0.65f, 1.8f);
    private static final Particle.DustOptions NORMAL_OUTER_COLOR = new Particle.DustOptions(Color.WHITE, 1.15f);
    private static final Particle.DustOptions NORMAL_INNER_COLOR = new Particle.DustOptions(Color.fromRGB(255, 224, 130), 1.0f);
    private static final Particle.DustOptions LIGHTNING_OUTER_COLOR = new Particle.DustOptions(Color.fromRGB(110, 220, 255), 1.25f);
    private static final Particle.DustOptions LIGHTNING_INNER_COLOR = new Particle.DustOptions(Color.fromRGB(255, 232, 115), 1.1f);
    private static final Particle.DustOptions LIGHTNING_ZONE_COLOR = new Particle.DustOptions(Color.fromRGB(95, 210, 255), 1.1f);
    private static final Particle.DustOptions SHOCKWAVE_FILL_COLOR = new Particle.DustOptions(Color.YELLOW, 1.0f);
    private static final Particle.DustOptions SHOCKWAVE_EDGE_COLOR = new Particle.DustOptions(Color.fromRGB(255, 168, 56), 1.35f);
    private static final Particle.DustOptions MOVE_TRAIL_COLOR = new Particle.DustOptions(Color.fromRGB(145, 232, 255), 0.9f);
    private static final Particle.DustOptions BARRAGE_RING_COLOR = new Particle.DustOptions(Color.fromRGB(255, 215, 102), 1.2f);
    private static final Particle.DustOptions BARRAGE_TRAIL_COLOR = new Particle.DustOptions(Color.fromRGB(255, 230, 140), 0.85f);
    private static final Particle.DustOptions ULTIMATE_OUTER_COLOR = new Particle.DustOptions(Color.fromRGB(199, 125, 255), 1.8f);
    private static final Particle.DustOptions ULTIMATE_CHARGE_COLOR = new Particle.DustOptions(Color.fromRGB(255, 209, 102), 1.6f);
    /** 普通技能的轮换顺序；大招由进度单独触发。 */
    private static final SaintDifficulty.Skill[] ROTATION = {
            SaintDifficulty.Skill.NORMAL_ATTACK, SaintDifficulty.Skill.LIGHTNING, SaintDifficulty.Skill.SHOCKWAVE,
            SaintDifficulty.Skill.MOVE, SaintDifficulty.Skill.BARRAGE
    };
    private final Mannequin entity;
    private final Location spawnLocation;
    private final double maximumHealth;
    private final Saint.Model model;
    private final long[] ready = new long[ROTATION.length];
    private final SaintDifficulty difficulty;
    private final List<Bullet> bullets = new ArrayList<>();
    private final List<HazardZone> zones = new ArrayList<>();
    private Player player;
    private JavaPlugin plugin;
    private SaintRites rites;
    private final List<Location> refuges = new ArrayList<>(3);
    private static final double REFUGE_RADIUS = 2.25;
    private static final Particle.DustOptions REFUGE_COLOR = new Particle.DustOptions(Color.fromRGB(55, 255, 165), 1.6f);
    private double previousHealth;
    private long gestureUntil;
    private boolean recovering;
    private BukkitTask task;
    private AssaultBossBar bossBar;
    private double ultimate;
    private double stun;
    private long lastTime;
    private long nextDialogue;
    private long activeAt;
    private boolean waitingActivation;
    private long stunnedUntil;
    private boolean pendingStun;
    private int current = -1;
    private int selection;
    private long hitAt;
    private Location target;
    private Vector direction;
    private Location moveStart;
    private Location moveEnd;
    private long skillStart;
    private long nextAction;
    private long nextSkillAt;
    private int strikes;
    private int previewTicks;
    private List<SaintDifficulty.Point> movePoints = List.of();
    private int movePoint;

    /** 弹幕由服务端计算轨迹；追踪弹的冰展示实体随弹幕移动并在结束时移除。 */
    private static final class Bullet {
        private final Location location;
        private Vector velocity;
        private final boolean tracking;
        private final double damage;
        private final double speed;
        private final int freezeTicks;
        private final BlockDisplay display;
        private int remaining = 100;

        private Bullet(Location location, Vector velocity, boolean tracking, double damage, double speed,
                       int freezeTicks, BlockDisplay display) {
            this.location = location;
            this.velocity = velocity;
            this.tracking = tracking;
            this.damage = damage;
            this.speed = speed;
            this.freezeTicks = freezeTicks;
            this.display = display;
        }

        private void remove() { if (display != null) display.remove(); }
    }

    /** 苍雷神罚落地后生成的持续雷电伤害区。 */
    private static final class HazardZone {
        private final Location center;
        private final double radius;
        private final double damage;
        private final long intervalNanos;
        private final long expiresAt;
        private long nextDamageAt;
        private int particleTicks;

        private HazardZone(Location center, double radius, double damage, long intervalNanos, long now, long durationNanos) {
            this.center = center;
            this.radius = radius;
            this.damage = damage;
            this.intervalNanos = intervalNanos;
            this.expiresAt = now + durationNanos;
            this.nextDamageAt = now + intervalNanos;
        }
    }

    SaintSkills(Mannequin entity, double maximumHealth, Saint.Model model, SaintDifficulty difficulty) {
        this.entity = entity;
        this.spawnLocation = entity.getLocation().clone();
        this.maximumHealth = maximumHealth;
        this.model = model;
        this.difficulty = difficulty;
    }
    @Override public UUID entityId() { return entity.getUniqueId(); }
    @Override public double health() { return entity.getHealth(); }
    @Override public String saveStateJson() {
        return GSON.toJson(rites == null ? new Saint.Progress(ultimate, stun)
                : new Saint.Progress(ultimate, stun, rites.stage(), rites.rotation()));
    }

    @Override
    public void start(JavaPlugin plugin, Player player, String savedStateJson) {
        if (task != null) throw new IllegalStateException("圣徒控制器已经启动");
        this.player = player;
        this.plugin = plugin;
        Saint.Progress progress = parseProgress(savedStateJson);
        previousHealth = entity.getHealth();
        if (model.enhanced) {
            rites = new SaintRites(entity, player, model, difficulty, progress);
            model.play("taunt");
            gestureUntil = System.nanoTime() + 1_800_000_000L;
        }
        this.ultimate = Math.max(0, Math.min(FULL, progress.ultimate()));
        this.stun = Math.max(0, Math.min(FULL, progress.stun()));
        this.lastTime = System.nanoTime();
        this.activeAt = this.lastTime + SaintDifficulty.ACTIVATION_DELAY_TICKS * 50_000_000L;
        this.waitingActivation = SaintDifficulty.ACTIVATION_DELAY_TICKS > 0;
        if (this.waitingActivation) {
            entity.setInvulnerable(true);
        }
        this.nextDialogue = this.activeAt + 20_000_000_000L;
        // 控制器只在镜头结束或跳过后启动，因此入场镜头期间不会显示进度条。
        bossBar = new AssaultBossBar(player, "圣徒", entity.getHealth(), maximumHealth, this.stun, this.ultimate);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    @Override
    public void onCritical() {
        if (task == null || waitingActivation || recovering || stunnedUntil > System.nanoTime() || pendingStun) return;
        stun = Math.min(FULL, stun + SaintDifficulty.STUN_PER_CRITICAL);
        if (stun < FULL) return;
        stun = 0;
        if (current == 3) pendingStun = true;
        else {
            long now = System.nanoTime();
            finishSkill(now);
            // 眩晕生效时打断蓄力；之后仍按原规则重新累计。
            ultimate = 0;
            startStun(now);
        }
    }

    private void startStun(long now) {
        stunnedUntil = now + 5_000_000_000L;
        if (rites != null) {
            rites.cancel();
            gestureUntil = 0;
            model.play("stunned");
        }
    }

    private void tick() {
        if (!entity.isValid() || entity.isDead() || !player.isOnline() || !player.getWorld().equals(entity.getWorld())) return;
        bossBar.update(entity.getHealth(), maximumHealth, stun, ultimate);
        // 持续朝向玩家；已锁定的范围技能方向仍沿用施法开始时的方向。
        facePlayer();
        long now = System.nanoTime();
        boolean hurt = entity.getHealth() < previousHealth;
        previousHealth = entity.getHealth();
        if (gestureUntil > 0 && now >= gestureUntil) {
            gestureUntil = 0;
            model.idle();
        }
        if (now < activeAt) {
            // 等待激活期间 Boss 保持无敌，技能和大招进度都不运行。
            lastTime = now;
            return;
        }
        if (waitingActivation) {
            waitingActivation = false;
            entity.setInvulnerable(false);
        }
        if (now >= nextDialogue) {
            String dialogue = DIALOGUES.get(ThreadLocalRandom.current().nextInt(DIALOGUES.size()));
            player.sendMessage(TaText.line("<#ffd166>圣徒 <#aab8b0>» " + dialogue));
            nextDialogue = now + 20_000_000_000L;
        }
        ultimate = Math.min(FULL, ultimate + Math.max(0, now - lastTime) / 1_000_000_000.0 * 2);
        lastTime = now;
        tickBullets();
        // 弹幕伤害可能同步触发死亡和出战结束，此时控制器已经被清理。
        if (task == null) return;
        tickZones(now);
        if (task == null) return;
        if (rites != null && stunnedUntil > 0 && !recovering && now >= stunnedUntil - 1_200_000_000L) {
            recovering = true;
            model.play("recover");
        }
        if (now < stunnedUntil) return;
        if (recovering) {
            recovering = false;
            stunnedUntil = 0;
            model.idle();
        }
        // 追加施法与原有技能互斥，避免蓄力满时残留镜像或护盾。
        if (rites != null && rites.active()) {
            if (rites.advance(now) && task != null) {
                nextSkillAt = now + rites.recoveryTicks() * 50_000_000L;
                rites.cancel();
                model.idle();
            }
            return;
        }
        // 大招充满后立即打断普通技能；眩晕期间则等待眩晕结束。
        if (ultimate >= FULL && current != 3 && difficulty.hasSkill(SaintDifficulty.Skill.ULTIMATE)) {
            ultimate = 0;
            begin(3, now);
            return;
        }
        if (current >= 0) {
            if (current == 4 || current == 5) {
                tickContinuous(now);
                return;
            }
            preview();
            if (now < hitAt) return;
            hit(now);
            if (task == null) return;
            SaintDifficulty.AreaSkill settings = areaSkill(current);
            if (++strikes < settings.strikes()) {
                // 普通攻击的每一轮重新锁定玩家，其他技能沿用最初的目标位置。
                if (current == 0) target = player.getLocation().clone();
                previewTicks = 0;
                hitAt = now + settings.strikeIntervalTicks() * 50_000_000L;
                return;
            }
            finishSkill(now);
            if (pendingStun) {
                pendingStun = false;
                // 大招施放期间积满眩晕时，等施放结束才清空充能并触发眩晕。
                ultimate = 0;
                startStun(now);
            }
            return;
        }
        if (now < nextSkillAt) {
            if (rites != null && hurt && gestureUntil == 0 && nextSkillAt - now > 400_000_000L) {
                model.play("hurt");
                gestureUntil = now + 400_000_000L;
            }
            return;
        }
        if (rites != null && rites.beginIfReady(now)) return;
        facePlayer();
        double distance = entity.getLocation().distanceSquared(player.getLocation());
        for (int i = 0; i < ROTATION.length; i++) {
            int skill = (selection + i) % ROTATION.length;
            if (!difficulty.hasSkill(ROTATION[skill])) continue;
            double shockwaveRadius = skill == 2 ? difficulty.area(SaintDifficulty.Skill.SHOCKWAVE).radius() : 0;
            if (now < ready[skill] || (skill == 2 && distance > shockwaveRadius * shockwaveRadius)) continue;
            if (skill == 3 && SaintDifficulty.MOVEMENT_POINTS.isEmpty()) continue;
            selection = (skill + 1) % ROTATION.length;
            // 3 保留给大招，普通技能编号 3、4 对应移动和弹幕。
            int actualSkill = skill >= 3 ? skill + 1 : skill;
            begin(actualSkill, now);
            double multiplier = entity.getHealth() <= maximumHealth * 0.5 ? 0.8 : 1.0;
            int cooldown = switch (skill) {
                case 0 -> difficulty.area(SaintDifficulty.Skill.NORMAL_ATTACK).cooldownSeconds();
                case 1 -> difficulty.area(SaintDifficulty.Skill.LIGHTNING).cooldownSeconds();
                case 2 -> difficulty.area(SaintDifficulty.Skill.SHOCKWAVE).cooldownSeconds();
                case 3 -> difficulty.projectile(SaintDifficulty.Skill.MOVE).cooldownSeconds();
                default -> difficulty.projectile(SaintDifficulty.Skill.BARRAGE).cooldownSeconds();
            };
            ready[skill] = now + (long) (cooldown * multiplier * 1_000_000_000L);
            return;
        }
    }

    /** 普通技能结束后等待该技能设置的间隔；大招仍由进度条独立触发。 */
    private void finishSkill(long now) {
        int finished = current;
        int recoveryTicks = switch (finished) {
            case 0, 1, 2 -> areaSkill(finished).recoveryTicks();
            case 4 -> difficulty.projectile(SaintDifficulty.Skill.MOVE).recoveryTicks();
            case 5 -> difficulty.projectile(SaintDifficulty.Skill.BARRAGE).recoveryTicks();
            default -> 0;
        };
        if (recoveryTicks > 0) nextSkillAt = Math.max(nextSkillAt, now + recoveryTicks * 50_000_000L);
        if (finished == 3 || (finished == 4 && movePoint < movePoints.size())) {
            returnToGround();
        }
        if (rites != null && finished >= 0 && finished != 3) rites.afterOrdinary();
        model.idle();
        current = -1;
    }

    /** 大招结束或移动追踪弹在空中被打断时，送回初始地面出生点，避免滞留空中。 */
    private void returnToGround() {
        Location ground = spawnLocation.clone();
        ground.setYaw(entity.getLocation().getYaw());
        ground.setPitch(entity.getLocation().getPitch());
        entity.teleport(ground);
        facePlayer();
    }

    private void begin(int skill, long now) {
        gestureUntil = 0;
        current = skill;
        strikes = 0;
        previewTicks = 0;
        skillStart = now;
        nextAction = now;
        facePlayer();
        target = player.getLocation().clone();
        direction = entity.getLocation().getDirection().setY(0).normalize();
        if (skill == 3) chooseRefuges();
        if (skill <= 3) hitAt = now + areaSkill(skill).warningTicks() * 50_000_000L;
        if (skill == 4) {
            moveStart = entity.getLocation().clone();
            movePoints = SaintDifficulty.MOVEMENT_POINTS;
            movePoint = 0;
            SaintDifficulty.Point point = movePoints.get(movePoint);
            moveEnd = new Location(entity.getWorld(), point.x(), point.y(), point.z());
        }
        // 动画从技能预警开始时播放，名称与难度表中的英文技能名保持一致。
        model.play(switch (skill) {
            case 0 -> "normal_attack";
            case 1 -> "lightning";
            case 2 -> "shockwave";
            case 3 -> "ultimate";
            case 4 -> "move";
            case 5 -> "barrage";
            default -> throw new IllegalArgumentException("未知技能：" + skill);
        });
        playSound(entity.getLocation(), sounds(skill).start());
    }

    /** 将技能编号映射到对应的预警和命中音效。 */
    private SkillSounds sounds(int skill) {
        return switch (skill) {
            case 0 -> NORMAL_SOUNDS;
            case 1 -> LIGHTNING_SOUNDS;
            case 2 -> SHOCKWAVE_SOUNDS;
            case 3 -> ULTIMATE_SOUNDS;
            case 4 -> MOVE_SOUNDS;
            case 5 -> BARRAGE_SOUNDS;
            default -> throw new IllegalArgumentException("未知技能：" + skill);
        };
    }

    /** 音效只发送给挑战玩家，不向世界中的其他玩家广播。 */
    private void playSound(Location location, SoundCue sound) {
        if (player.isOnline() && player.getWorld().equals(location.getWorld())) {
            // 从玩家位置播放并设为最大音量，避免远程技能因距离产生衰减。
            player.playSound(player.getLocation(), sound.sound(), SoundCategory.HOSTILE,
                    Math.max(1.0f, sound.volume()), sound.pitch());
        }
    }

    /** 根据正在释放的范围技能读取当前难度的参数。 */
    private SaintDifficulty.AreaSkill areaSkill(int skill) {
        return switch (skill) {
            case 0 -> difficulty.area(SaintDifficulty.Skill.NORMAL_ATTACK);
            case 1 -> difficulty.area(SaintDifficulty.Skill.LIGHTNING);
            case 2 -> difficulty.area(SaintDifficulty.Skill.SHOCKWAVE);
            case 3 -> difficulty.area(SaintDifficulty.Skill.ULTIMATE);
            default -> throw new IllegalArgumentException("不是范围技能：" + skill);
        };
    }

    private void facePlayer() {
        Vector direction = player.getLocation().toVector().subtract(entity.getLocation().toVector()).setY(0);
        if (direction.lengthSquared() > 0.0001) entity.setRotation((float) Math.toDegrees(Math.atan2(-direction.getX(), direction.getZ())), 0);
    }

    /** 通过粒子标记技能边界，真实伤害仍在命中时间计算。 */
    private void preview() {
        Location center = current == 0 || current == 1 ? target : entity.getLocation();
        SaintDifficulty.AreaSkill settings = areaSkill(current);
        double radius = settings.radius();
        double half = Math.toRadians(settings.halfAngleDegrees());
        double base = settings.halfAngleDegrees() < 180 ? Math.atan2(direction.getZ(), direction.getX()) : 0;
        if (current == 3) {
            previewUltimate(center, settings.warningTicks());
            return;
        }
        if (current == 2) {
            // 每四刻绘制一次扇形，沿每隔五度的射线以半格间距填充粒子，并高亮边线与外弧。
            if (previewTicks++ % 4 != 0) return;
            double angleStep = Math.toRadians(5);
            drawShockwaveLine(center, base - half, radius, SHOCKWAVE_EDGE_COLOR);
            for (double offset = -half + angleStep; offset < half; offset += angleStep) {
                drawShockwaveLine(center, base + offset, radius, SHOCKWAVE_FILL_COLOR);
            }
            drawShockwaveLine(center, base + half, radius, SHOCKWAVE_EDGE_COLOR);
            var world = entity.getWorld();
            for (int i = 0; i <= 24; i++) {
                double angle = base - half + 2 * half * i / 24;
                Location arc = center.clone().add(Math.cos(angle) * radius, 0.25, Math.sin(angle) * radius);
                world.spawnParticle(Particle.DUST, arc, 1, 0, 0, 0, 0, SHOCKWAVE_EDGE_COLOR);
                if (i % 4 == 0) world.spawnParticle(Particle.GLOW, arc.clone().add(0, 0.2, 0), 1, 0, 0, 0, 0);
            }
            return;
        }
        if (current == 0) {
            int totalTicks = strikes == 0 ? settings.warningTicks() : settings.strikeIntervalTicks();
            previewNormalAttack(center, radius, totalTicks);
            return;
        }
        if (current == 1) {
            previewLightning(center, radius, settings.warningTicks());
        }
    }

    /** 蚀界连环预警：白色外圈 + 随每次攻击倒计时收缩的星金内环。 */
    private void previewNormalAttack(Location center, double radius, int totalTicks) {
        int tick = previewTicks++;
        if (tick % 2 != 0) return;
        var world = entity.getWorld();
        double progress = Math.min(1.0, (double) tick / Math.max(1, totalTicks));
        double innerRadius = Math.max(0.4, radius * (1.0 - progress));
        for (int i = 0; i < 36; i++) {
            double angle = 2 * Math.PI * i / 36;
            Location outer = center.clone().add(Math.cos(angle) * radius, 0.2, Math.sin(angle) * radius);
            world.spawnParticle(Particle.DUST, outer, 1, 0, 0, 0, 0, NORMAL_OUTER_COLOR);
            if (i % 6 == 0) {
                world.spawnParticle(Particle.END_ROD, outer.clone().add(0, 0.1, 0), 1, 0, 0, 0, 0);
            }
        }
        for (int i = 0; i < 20; i++) {
            double angle = 2 * Math.PI * i / 20 + tick * 0.15;
            Location inner = center.clone().add(Math.cos(angle) * innerRadius, 0.25, Math.sin(angle) * innerRadius);
            world.spawnParticle(Particle.DUST, inner, 1, 0, 0, 0, 0, NORMAL_INNER_COLOR);
        }
        world.spawnParticle(Particle.GLOW, center.clone().add(0, 0.4, 0), 2, 0.4, 0.2, 0.4, 0);
    }

    /** 苍雷神罚预警：蓝金双色电光外环、收缩内环与自下而上的引雷电火花。 */
    private void previewLightning(Location center, double radius, int warningTicks) {
        int tick = previewTicks++;
        if (tick % 2 != 0) return;
        var world = entity.getWorld();
        double progress = Math.min(1.0, (double) tick / Math.max(1, warningTicks));
        double innerRadius = Math.max(0.4, radius * (1.0 - progress));
        for (int i = 0; i < 40; i++) {
            double angle = 2 * Math.PI * i / 40;
            Location outer = center.clone().add(Math.cos(angle) * radius, 0.2, Math.sin(angle) * radius);
            world.spawnParticle(Particle.DUST, outer, 1, 0, 0, 0, 0, i % 2 == 0 ? LIGHTNING_OUTER_COLOR : LIGHTNING_INNER_COLOR);
        }
        for (int i = 0; i < 20; i++) {
            double angle = 2 * Math.PI * i / 20 - tick * 0.18;
            Location inner = center.clone().add(Math.cos(angle) * innerRadius, 0.25, Math.sin(angle) * innerRadius);
            world.spawnParticle(Particle.DUST, inner, 1, 0, 0, 0, 0, LIGHTNING_INNER_COLOR);
        }
        // 引雷电弧向上汇聚
        for (double y = 0.4; y <= 2.0 + progress * 5.0; y += 1.1) {
            world.spawnParticle(Particle.ELECTRIC_SPARK, center.clone().add(0, y, 0), 2, 0.25, 0.15, 0.25, 0.03);
        }
        world.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION_OMINOUS, center.clone().add(0, 0.4, 0), 4, 0.7, 0.3, 0.7, 0.02);
    }

    private void chooseRefuges() {
        refuges.clear();
        double start = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        // 从玩家附近向外搜索，避免在空中、墙内或同一位置生成多个圈。
        for (int r : new int[]{6, 4, 8, 10}) {
            for (int i = 0; i < 24 && refuges.size() < 3; i++) {
                double angle = start + (i % 3) * Math.PI * 2 / 3 + (i / 3) * Math.PI / 12;
                Location at = target.clone().add(r * Math.cos(angle), 0, r * Math.sin(angle));
                if (refuges.stream().anyMatch(p -> horizontalDistance(p, at) < 5)) continue;
                for (int dy : new int[]{0, -1, 1, -2, -3}) {
                    Location ground = at.clone().add(0, dy, 0);
                    if (ground.getBlock().isPassable() && ground.clone().add(0, 1, 0).getBlock().isPassable()
                            && ground.clone().subtract(0, 1, 0).getBlock().getType().isSolid()
                            && clearApproach(target, ground)) {
                        refuges.add(ground);
                        break;
                    }
                }
            }
        }
        if (refuges.isEmpty()) refuges.add(target.clone());
    }

    private static boolean clearApproach(Location from, Location ground) {
        Location eye = from.clone().add(0, 1.5, 0);
        Vector path = ground.clone().add(0, 1.5, 0).subtract(eye).toVector();
        return eye.getWorld().rayTraceBlocks(eye, path, path.length(), org.bukkit.FluidCollisionMode.NEVER, true) == null;
    }

    private static double horizontalDistance(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private double ordinaryDamage(double base) {
        return rites == null ? base : rites.ordinaryDamage(base);
    }

    private void previewUltimate(Location center, int warningTicks) {
        int tick = previewTicks++;
        if (tick % 2 != 0) return;
        var world = entity.getWorld();
        double spin = tick * .08;
        for (Location at : refuges) {
            for (int i = 0; i < 32; i++) {
                double angle = i * Math.PI / 16;
                Location edge = at.clone().add(REFUGE_RADIUS * Math.cos(angle), .18, REFUGE_RADIUS * Math.sin(angle));
                player.spawnParticle(Particle.DUST, edge, 1, 0, 0, 0, 0, REFUGE_COLOR);
            }
            double height = 3 * Math.max(0, 1 - (double) tick / warningTicks);
            player.spawnParticle(Particle.END_ROD, at.clone().add(0, height, 0), 4, .2, .1, .2, .01);
        }
        // 圣徒周身双螺旋星尘升腾与虚空坍缩粒子
        for (int arm = 0; arm < 2; arm++) {
            double armOffset = arm * Math.PI;
            for (int step = 0; step < 8; step++) {
                double h = step * 0.9 + (tick % 10) * 0.08;
                double a = spin * 2.5 + armOffset + step * 0.65;
                double r = 1.8 - step * 0.12;
                Location spiral = center.clone().add(Math.cos(a) * r, h, Math.sin(a) * r);
                world.spawnParticle(Particle.END_ROD, spiral, 1, 0, 0, 0, 0);
                if (step % 2 == 0) {
                    world.spawnParticle(Particle.WITCH, spiral, 1, 0.08, 0.08, 0.08, 0.01);
                }
            }
        }
        world.spawnParticle(Particle.REVERSE_PORTAL, center.clone().add(0, 2.0, 0), 20, 2.5, 2.0, 2.5, 0.15);
    }

    /** 大招爆发瞬间粒子：中心超新星爆发、多层星辉冲击环与天降星陨。 */
    private void spawnUltimateBurst(Location center, double radius) {
        var world = entity.getWorld();
        Location core = center.clone().add(0, 1.5, 0);
        world.spawnParticle(Particle.EXPLOSION_EMITTER, core, 2, 1.5, 1.0, 1.5, 0);
        world.spawnParticle(Particle.SONIC_BOOM, core, 1, 0, 0, 0, 0);
        world.spawnParticle(Particle.FIREWORK, core, 80, 1.2, 1.2, 1.2, 0.45);
        world.spawnParticle(Particle.END_ROD, core, 60, 1.0, 1.0, 1.0, 0.35);

        // 5 层同心冲击波扩散环覆盖整个 20 格范围
        for (int ring = 1; ring <= 5; ring++) {
            double r = radius * ring / 5.0;
            int points = 24 + ring * 12;
            Particle.DustOptions color = ring % 2 == 0 ? ULTIMATE_OUTER_COLOR : ULTIMATE_CHARGE_COLOR;
            for (int i = 0; i < points; i++) {
                double angle = 2 * Math.PI * i / points;
                double cx = Math.cos(angle) * r;
                double cz = Math.sin(angle) * r;
                world.spawnParticle(Particle.DUST, center.clone().add(cx, 0.6, cz), 1, 0.1, 0.3, 0.1, 0, color);
                if (i % 3 == 0) {
                    world.spawnParticle(Particle.END_ROD, center.clone().add(cx, 0.4, cz), 1, 0, 0.5, 0, 0.12);
                }
            }
        }

        // 场内随机 12 道天降星陨光束
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 12; i++) {
            double angle = random.nextDouble(0, 2 * Math.PI);
            double dist = Math.sqrt(random.nextDouble()) * radius;
            double sx = Math.cos(angle) * dist;
            double sz = Math.sin(angle) * dist;
            for (double y = 0.3; y <= 10.0; y += 0.9) {
                world.spawnParticle(Particle.END_ROD, center.clone().add(sx, y, sz), 1, 0.05, 0, 0.05, 0.01);
            }
            world.spawnParticle(Particle.WITCH, center.clone().add(sx, 0.6, sz), 12, 0.6, 0.4, 0.6, 0.05);
        }
    }

    /** 绘制冲击波预警区域内的一条黄色射线，包含最外侧边界。 */
    private void drawShockwaveLine(Location center, double angle, double radius, Particle.DustOptions color) {
        double x = Math.cos(angle);
        double z = Math.sin(angle);
        for (double distance = 0; distance < radius; distance += 0.5) {
            entity.getWorld().spawnParticle(Particle.DUST, center.clone().add(x * distance, 0.2, z * distance),
                    1, 0, 0, 0, 0, color);
        }
        entity.getWorld().spawnParticle(Particle.DUST, center.clone().add(x * radius, 0.2, z * radius),
                1, 0, 0, 0, 0, color);
    }

    private void hit(long now) {
        Location center = current == 0 || current == 1 ? target : entity.getLocation();
        SaintDifficulty.AreaSkill settings = areaSkill(current);
        if (current == 0) {
            spawnNormalAttackBurst(center, settings.radius());
        } else if (current == 1) {
            // 召唤纯视觉虚拟闪电实体模拟雷击，并在落点生成持续伤害区。
            entity.getWorld().strikeLightningEffect(center);
            spawnLightningBurst(center, settings.radius());
            if (settings.zoneDurationTicks() > 0 && settings.zoneIntervalTicks() > 0 && settings.zoneDamage() > 0) {
                zones.add(new HazardZone(
                        center.clone(),
                        settings.radius(),
                        ordinaryDamage(settings.zoneDamage()),
                        settings.zoneIntervalTicks() * 50_000_000L,
                        now,
                        settings.zoneDurationTicks() * 50_000_000L
                ));
            }
        } else if (current == 2) {
            spawnShockwaveBurst(center, settings.radius(), settings.halfAngleDegrees());
        } else if (current == 3) {
            spawnUltimateBurst(center, settings.radius());
        }
        // 即使玩家成功躲开，也能听到技能落下的声音。
        playSound(center, sounds(current).hit());
        if (current == 3) {
            Location here = player.getLocation();
            if (refuges.stream().noneMatch(p -> horizontalDistance(p, here) <= REFUGE_RADIUS)) {
                player.damage(settings.damage(), entity);
            }
            return;
        }
        Vector delta = player.getLocation().toVector().subtract(center.toVector());
        double radius = settings.radius();
        // 落雷（苍雷神罚）无视 Y 轴高度差。
        if (current != 1 && Math.abs(delta.getY()) > 3) return;
        delta.setY(0);
        if (delta.lengthSquared() > radius * radius) return;
        if (settings.halfAngleDegrees() < 180 && delta.lengthSquared() > 0.0001) {
            if (direction.dot(delta.normalize()) < Math.cos(Math.toRadians(settings.halfAngleDegrees()))) return;
        }
        if (current == 0) {
            // 只抵消普通攻击造成的速度变化，保留玩家受击前已有的移动速度。
            Vector previousVelocity = player.getVelocity().clone();
            player.damage(ordinaryDamage(settings.damage()), entity);
            if (player.isValid() && !player.isDead()) player.setVelocity(previousVelocity);
        } else {
            player.damage(ordinaryDamage(settings.damage()), entity);
        }
        if (settings.slownessTicks() > 0 && !player.isDead()) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, settings.slownessTicks(), settings.slownessAmplifier()));
        }
    }

    /** 蚀界连环落点爆发粒子：白色星芒升腾 + 1.21 星辉旋涡与暴击星火。 */
    private void spawnNormalAttackBurst(Location center, double radius) {
        var world = entity.getWorld();
        Location base = center.clone().add(0, 0.4, 0);
        world.spawnParticle(Particle.END_ROD, base, 18, radius * 0.35, 0.8, radius * 0.35, 0.08);
        world.spawnParticle(Particle.VAULT_CONNECTION, base.clone().add(0, 0.5, 0), 14, radius * 0.4, 0.5, radius * 0.4, 0.06);
        world.spawnParticle(Particle.WITCH, base, 14, radius * 0.45, 0.3, radius * 0.45, 0.04);
        world.spawnParticle(Particle.CRIT, base.clone().add(0, 0.3, 0), 12, radius * 0.3, 0.4, radius * 0.3, 0.15);
    }

    /** 苍雷神罚雷击瞬间粒子：苍蓝电弧与 1.21 灾厄雷火花爆裂。 */
    private void spawnLightningBurst(Location center, double radius) {
        var world = entity.getWorld();
        for (int i = 0; i < 24; i++) {
            double angle = 2 * Math.PI * i / 24;
            Location point = center.clone().add(Math.cos(angle) * radius * 0.85, 0.35, Math.sin(angle) * radius * 0.85);
            world.spawnParticle(Particle.SOUL_FIRE_FLAME, point, 1, 0.08, 0.25, 0.08, 0.04);
            world.spawnParticle(Particle.ELECTRIC_SPARK, point, 2, 0.1, 0.3, 0.1, 0.08);
        }
        world.spawnParticle(Particle.OMINOUS_SPAWNING, center.clone().add(0, 0.8, 0), 24, radius * 0.4, 0.8, radius * 0.4, 0.08);
    }

    /** 裂空之息爆发粒子：音爆 + 1.21 烈风气浪沿 90° 扇形横扫。 */
    private void spawnShockwaveBurst(Location center, double radius, double halfAngleDegrees) {
        var world = entity.getWorld();
        double baseAngle = Math.atan2(direction.getZ(), direction.getX());
        double half = Math.toRadians(halfAngleDegrees);
        Location front = center.clone().add(direction.clone().multiply(2.0)).add(0, 1.2, 0);
        world.spawnParticle(Particle.SONIC_BOOM, front, 1, 0, 0, 0, 0);
        world.spawnParticle(Particle.GUST, front, 1, 0, 0, 0, 0);
        for (int layer = 1; layer <= 3; layer++) {
            double dist = radius * layer / 3.0;
            int count = 8 + layer * 4;
            for (int i = 0; i <= count; i++) {
                double angle = baseAngle - half + 2 * half * i / count;
                Location point = center.clone().add(Math.cos(angle) * dist, 0.8, Math.sin(angle) * dist);
                world.spawnParticle(Particle.SMALL_GUST, point, 1, 0.1, 0.1, 0.1, 0.02);
                if (i % 2 == 0) {
                    world.spawnParticle(Particle.END_ROD, point, 1, 0.1, 0.2, 0.1, 0.08);
                }
                if (layer == 2 && i % 3 == 0) {
                    world.spawnParticle(Particle.SWEEP_ATTACK, point, 1, 0, 0, 0, 0);
                }
            }
        }
    }

    /** 推进落雷遗留的持续伤害区：绘制雷电粒子并对区域内玩家定期造成伤害。 */
    private void tickZones(long now) {
        var iterator = zones.iterator();
        while (iterator.hasNext()) {
            HazardZone zone = iterator.next();
            if (now >= zone.expiresAt || player.isDead()) {
                iterator.remove();
                continue;
            }
            if (zone.particleTicks++ % 4 == 0) {
                drawHazardZone(zone);
            }
            if (now < zone.nextDamageAt) continue;
            zone.nextDamageAt += zone.intervalNanos;
            Vector delta = player.getLocation().toVector().subtract(zone.center.toVector());
            delta.setY(0);
            if (delta.lengthSquared() > zone.radius * zone.radius) continue;
            playSound(zone.center, LIGHTNING_ZONE_TICK);
            player.damage(zone.damage, entity);
            if (task == null) return;
        }
    }

    private void drawHazardZone(HazardZone zone) {
        var world = entity.getWorld();
        for (int i = 0; i < 20; i++) {
            double angle = 2 * Math.PI * i / 20;
            Location point = zone.center.clone().add(Math.cos(angle) * zone.radius, 0.15, Math.sin(angle) * zone.radius);
            world.spawnParticle(Particle.DUST, point, 1, 0, 0, 0, 0, LIGHTNING_ZONE_COLOR);
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 5; i++) {
            double angle = random.nextDouble(0, 2 * Math.PI);
            double dist = Math.sqrt(random.nextDouble()) * zone.radius;
            Location spark = zone.center.clone().add(Math.cos(angle) * dist, 0.25 + random.nextDouble(0, 0.5), Math.sin(angle) * dist);
            world.spawnParticle(Particle.ELECTRIC_SPARK, spark, 1, 0.05, 0.1, 0.05, 0.02);
        }
        world.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION_OMINOUS, zone.center.clone().add(0, 0.3, 0), 3,
                zone.radius * 0.4, 0.2, zone.radius * 0.4, 0.01);
    }

    /** 按当前难度设定的持续时间和间隔，移动并发射追踪弹或固定方向的弹幕。 */
    private void tickContinuous(long now) {
        if (current == 4) {
            SaintDifficulty.ProjectileSkill settings = difficulty.projectile(SaintDifficulty.Skill.MOVE);
            if (rites != null && movePoint == 0 && previewTicks == 0) model.play("walk");
            if (rites != null && movePoint == 1 && previewTicks == 0) model.play("move");
            double progress = Math.min(1, (now - skillStart) / (settings.durationTicks() * 50_000_000.0));
            Vector offset = moveEnd.toVector().subtract(moveStart.toVector()).multiply(progress);
            Location next = moveStart.clone().add(offset);
            next.setYaw(entity.getLocation().getYaw());
            next.setPitch(entity.getLocation().getPitch());
            entity.teleport(next);
            facePlayer();
            if (previewTicks++ % 2 == 0) {
                var world = entity.getWorld();
                Location trail = next.clone().add(0, 1.0, 0);
                world.spawnParticle(Particle.WITCH, trail, 3, 0.25, 0.4, 0.25, 0.01);
                world.spawnParticle(Particle.REVERSE_PORTAL, trail, 4, 0.25, 0.4, 0.25, 0.03);
                world.spawnParticle(Particle.END_ROD, trail, 1, 0.15, 0.25, 0.15, 0.01);
            }
            if (now >= nextAction && progress < 1) {
                fireBullet(true);
                nextAction = now + settings.intervalTicks() * 50_000_000L;
            }
            if (progress >= 1) {
                spawnMoveNodeRing(entity.getLocation());
                movePoint++;
                previewTicks = 0;
                if (movePoint >= movePoints.size()) {
                    finishSkill(now);
                } else {
                    // 以刚到达的位置作为下一段起点，继续前往本次施放中的下一个点。
                    moveStart = entity.getLocation().clone();
                    SaintDifficulty.Point point = movePoints.get(movePoint);
                    moveEnd = new Location(entity.getWorld(), point.x(), point.y(), point.z());
                    skillStart = now;
                }
            }
            return;
        }
        facePlayer();
        if (previewTicks++ % 2 == 0) {
            drawBarrageHalo(entity.getLocation());
        }
        SaintDifficulty.ProjectileSkill settings = difficulty.projectile(SaintDifficulty.Skill.BARRAGE);
        if (now - skillStart >= settings.durationTicks() * 50_000_000L) {
            finishSkill(now);
        } else if (now >= nextAction) {
            fireBullet(false);
            nextAction = now + settings.intervalTicks() * 50_000_000L;
        }
    }

    /** 幻影追魂折返点星环粒子。 */
    private void spawnMoveNodeRing(Location center) {
        var world = entity.getWorld();
        for (int i = 0; i < 16; i++) {
            double angle = 2 * Math.PI * i / 16;
            Location point = center.clone().add(Math.cos(angle) * 1.4, 0.8, Math.sin(angle) * 1.4);
            world.spawnParticle(Particle.SNOWFLAKE, point, 1, 0, 0.05, 0, 0.02);
        }
        world.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION_OMINOUS, center.clone().add(0, 1.0, 0), 8, 0.6, 0.5, 0.6, 0.02);
    }

    /** 星陨天幕头顶旋转竖直金色法阵粒子（正对玩家方向）。 */
    private void drawBarrageHalo(Location center) {
        var world = entity.getWorld();
        double spin = previewTicks * 0.12;
        Vector forward = player.getLocation().toVector().subtract(center.toVector()).setY(0);
        if (forward.lengthSquared() < 0.0001) {
            forward = new Vector(0, 0, 1);
        } else {
            forward.normalize();
        }
        double rightX = -forward.getZ();
        double rightZ = forward.getX();
        Location haloCenter = center.clone().add(0, 2.8, 0);
        for (int i = 0; i < 24; i++) {
            double angle = 2 * Math.PI * i / 24 + spin;
            double horizontal = Math.cos(angle) * 1.8;
            double vertical = Math.sin(angle) * 1.8;
            Location point = haloCenter.clone().add(rightX * horizontal, vertical, rightZ * horizontal);
            world.spawnParticle(Particle.DUST, point, 1, 0, 0, 0, 0, BARRAGE_RING_COLOR);
            if (i % 6 == 0) {
                world.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION, point, 1, 0.05, 0.05, 0.05, 0.01);
            }
        }
        world.spawnParticle(Particle.ENCHANT, haloCenter, 6, 0.9, 0.9, 0.9, 0.2);
    }

    /** 生成位置在圣徒头顶附近随机偏移，追踪弹每刻修正方向，弹幕按发射方向飞行。 */
    private void fireBullet(boolean tracking) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        SaintDifficulty.ProjectileSkill settings = difficulty.projectile(
                tracking ? SaintDifficulty.Skill.MOVE : SaintDifficulty.Skill.BARRAGE);
        double spread = settings.horizontalSpread();
        double heightSpread = settings.verticalSpread();
        Location start = entity.getLocation().clone().add(
                spread == 0 ? 0 : random.nextDouble(-spread, spread),
                settings.spawnHeight() + (heightSpread == 0 ? 0 : random.nextDouble(0, heightSpread)),
                spread == 0 ? 0 : random.nextDouble(-spread, spread));
        Vector aim = player.getEyeLocation().toVector().subtract(start.toVector());
        if (aim.lengthSquared() < 0.0001) return;
        playSound(start, tracking ? TRACKING_SHOT : BARRAGE_SHOT);
        BlockDisplay display = null;
        if (tracking) {
            display = entity.getWorld().spawn(start, BlockDisplay.class, block -> {
                block.setBlock(Material.ICE.createBlockData());
                block.setPersistent(false);
                var transformation = block.getTransformation();
                transformation.getScale().set(0.1f, 0.1f, 0.1f);
                transformation.getTranslation().set(-0.05f, -0.05f, -0.05f);
                block.setTransformation(transformation);
            });
        }
        bullets.add(new Bullet(start, aim.normalize().multiply(settings.speed()), tracking, ordinaryDamage(settings.damage()), settings.speed(),
                settings.freezeTicks(), display));
    }

    /** 推进和碰撞均在主线程处理；碰到方块、命中玩家或超时后移除。 */
    private void tickBullets() {
        var iterator = bullets.iterator();
        while (iterator.hasNext()) {
            Bullet bullet = iterator.next();
            if (--bullet.remaining <= 0 || player.isDead()) { bullet.remove(); iterator.remove(); continue; }
            if (bullet.tracking) {
                Vector aim = player.getEyeLocation().toVector().subtract(bullet.location.toVector());
                if (aim.lengthSquared() > 0.0001) {
                    Vector adjusted = bullet.velocity.clone().normalize().multiply(0.85).add(aim.normalize().multiply(0.15));
                    if (adjusted.lengthSquared() > 0.0001) bullet.velocity = adjusted.normalize().multiply(bullet.speed);
                }
            }
            bullet.location.add(bullet.velocity);
            if (bullet.location.getBlock().getType().isSolid()) {
                spawnBulletImpact(bullet);
                bullet.remove();
                iterator.remove();
                continue;
            }
            if (bullet.tracking) {
                if (bullet.display != null) bullet.display.teleport(bullet.location);
                entity.getWorld().spawnParticle(Particle.BLOCK, bullet.location, 3, 0.05, 0.05, 0.05, 0,
                        Material.ICE.createBlockData());
                entity.getWorld().spawnParticle(Particle.DUST, bullet.location, 1, 0, 0, 0, 0, MOVE_TRAIL_COLOR);
                entity.getWorld().spawnParticle(Particle.SNOWFLAKE, bullet.location, 1, 0.04, 0.04, 0.04, 0.01);
            } else {
                entity.getWorld().spawnParticle(Particle.END_ROD, bullet.location, 1, 0, 0, 0, 0);
                entity.getWorld().spawnParticle(Particle.DUST, bullet.location, 1, 0.03, 0.03, 0.03, 0, BARRAGE_TRAIL_COLOR);
            }
            if (player.getBoundingBox().expand(0.3).contains(bullet.location.toVector())) {
                // 先从迭代器移除，伤害事件可能同步结束出战并清空剩余弹幕。
                iterator.remove();
                spawnBulletImpact(bullet);
                bullet.remove();
                playSound(bullet.location, bullet.tracking ? MOVE_SOUNDS.hit() : BARRAGE_SOUNDS.hit());
                player.damage(bullet.damage, entity);
                if (task == null) return;
                if (bullet.freezeTicks > 0 && !player.isDead()) {
                    player.setFreezeTicks(Math.max(player.getFreezeTicks(), bullet.freezeTicks));
                }
            }
        }
    }

    private void spawnBulletImpact(Bullet bullet) {
        var world = entity.getWorld();
        if (bullet.tracking) {
            world.spawnParticle(Particle.SNOWFLAKE, bullet.location, 10, 0.25, 0.25, 0.25, 0.06);
            world.spawnParticle(Particle.SMALL_GUST, bullet.location, 1, 0, 0, 0, 0);
            world.spawnParticle(Particle.BLOCK, bullet.location, 8, 0.2, 0.2, 0.2, 0.05, Material.ICE.createBlockData());
        } else {
            world.spawnParticle(Particle.VAULT_CONNECTION, bullet.location, 6, 0.2, 0.2, 0.2, 0.05);
            world.spawnParticle(Particle.FIREWORK, bullet.location, 5, 0.15, 0.15, 0.15, 0.08);
        }
    }

    private static Saint.Progress parseProgress(String savedStateJson) {
        if (savedStateJson == null || savedStateJson.isBlank()) {
            return new Saint.Progress(0, 0);
        }
        try {
            Saint.Progress parsed = GSON.fromJson(savedStateJson, Saint.Progress.class);
            if (parsed == null || !Double.isFinite(parsed.ultimate()) || !Double.isFinite(parsed.stun())) {
                return new Saint.Progress(0, 0);
            }
            return parsed;
        } catch (RuntimeException ignored) {
            return new Saint.Progress(0, 0);
        }
    }

    @Override
    public void remove() {
        if (task != null) { task.cancel(); task = null; }
        if (bossBar != null) { bossBar.remove(); bossBar = null; }
        bullets.forEach(Bullet::remove);
        bullets.clear();
        zones.clear();
        try {
            if (rites != null) {
                rites.cancel();
                if (entity.isDead() || entity.getHealth() <= 0) {
                    try {
                        rites.death(plugin);
                    } catch (RuntimeException | LinkageError failure) {
                        plugin.getLogger().log(java.util.logging.Level.WARNING, "圣徒退场演出失败", failure);
                    }
                }
            }
        } finally {
            try { model.close(); } finally { entity.remove(); }
        }
    }
}
