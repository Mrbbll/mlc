package com.mlc.mlc.totalassault.boss.saint;

import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.boss.BossTactics;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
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
 * 大招：战斗期间持续积攒进度，满值时攻击全场。
 * 移动追踪弹：每次施放依次经过难度表指定的全部固定点，途中发射追踪弹；未配置点位时跳过。
 * 头顶弹幕：在圣徒上方随机偏移的位置持续发射弹幕，弹幕沿发射时的方向飞行。
 *
 * 普通技能按距离、视线、命中情况和难度冷却加权选择；大招可以打断普通技能，眩晕会中断当前普通技能。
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
            new SoundCue("minecraft:entity.warden.sonic_charge", 1f, .9f),
            new SoundCue("minecraft:entity.warden.sonic_boom", 1f, .78f));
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
    private static final Particle.DustOptions BARRAGE_RING_COLOR = new Particle.DustOptions(Color.fromRGB(255, 215, 102), 1.2f);
    private static final Particle.DustOptions BARRAGE_TRAIL_COLOR = new Particle.DustOptions(Color.fromRGB(255, 230, 140), 0.85f);
    private static final Particle.DustOptions LIGHTNING_ZONE_COLOR = new Particle.DustOptions(Color.fromRGB(95, 210, 255), 1.75f);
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
    private record Wind(Location center, double radius, double base, double half) {}
    private final BossArea warning = new BossArea();
    private Wind wind;
    private int windAge;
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
        private final BossArea area = new BossArea();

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
    @Override public boolean isCombatTarget(UUID entityId) {
        return entity.getUniqueId().equals(entityId) || (rites != null && rites.ownsMirror(entityId));
    }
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
        tactics.start(plugin,player);
        Saint.Progress progress = parseProgress(savedStateJson);
        previousHealth = entity.getHealth();
        if (model.enhanced) {
            rites = new SaintRites(entity, player, model, difficulty, progress, tactics);
            if (difficulty.hasSkill(SaintDifficulty.Skill.HOLY_PRISON)) {
                plugin.getServer().getPluginManager().registerEvents(rites, plugin);
            }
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
        bossBar = new AssaultBossBar(player, Saint.DISPLAY_NAME, entity.getHealth(), maximumHealth, this.stun, this.ultimate);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    @Override
    public void onCritical() {
        onCritical(1.0);
    }

    @Override
    public void onCritical(double stunMultiplier) {
        if (task == null || waitingActivation || recovering || stunnedUntil > System.nanoTime() || pendingStun) return;
        stun = Math.min(FULL, stun + SaintDifficulty.STUN_PER_CRITICAL * Math.max(0.0, stunMultiplier));
        if (stun < FULL) return;
        stun = 0;
        if (current == 3) pendingStun = true;
        else {
            long now = System.nanoTime();
            if (current >= 0) tactics.interrupt(ROTATION[current >= 4 ? current-1 : current]);
            if (rites != null) rites.interrupted();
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

    private final BossTactics<SaintDifficulty.Skill> tactics = new BossTactics<>(SaintDifficulty.Skill.class);
    private int strafe = 1, dodge, movementAge, blockedSteps, repeatCount;
    private String locomotion;
    private Vector drift = new Vector();

    static boolean safe(Mannequin boss, Location at, Location home) {
        if (at.getWorld() != home.getWorld() || at.distanceSquared(home) > 28*28
                || at.getBlock().isLiquid() || boss.collidesAt(at)) return false;
        for (double x : new double[]{-.31,.31}) for (double z : new double[]{-.31,.31}) {
            if (!at.clone().add(x,-.15,z).getBlock().getType().isSolid()) return false;
        }
        return true;
    }

    static boolean clearPath(Mannequin boss, Location from, Location to) {
        if (from.getWorld() != to.getWorld() || from.distanceSquared(to) > 32*32) return false;
        int steps = Math.max(1,(int)Math.ceil(from.distance(to)*4));
        Vector step = to.toVector().subtract(from.toVector()).multiply(1.0/steps);
        Location p = from.clone();
        for (int i = 0; i < steps; i++)
            if (boss.collidesAt(p.add(step)) || p.getBlock().isLiquid()) return false;
        return true;
    }

    private void glide() {
        if (gestureUntil != 0 || !model.enhanced) return;
        Location from = entity.getLocation();
        Vector toward = player.getLocation().toVector().subtract(from.toVector()).setY(0);
        double distance = toward.length();
        if (distance < .01) toward = from.getDirection().setY(0);
        if (toward.lengthSquared() < .001) return;
        toward.normalize();
        int stage = rites.stage();
        if (tactics.dodgeReady()) {
            tactics.dodged();
            strafe *= -1;
            dodge = 11;
        }
        boolean evade = dodge > 0;
        if (evade) dodge--;
        if (++movementAge % (stage >= 2 ? 29 : 44) == 0 && !evade) strafe *= -1;
        double radial = distance < 8 ? -1 : distance > 14 ? 1 : 0;
        if (tactics.covered()) radial = .65;
        double side = evade ? .36 : tactics.covered() ? .17 : .065 + .014*stage;
        Vector tangent = new Vector(-toward.getZ(),0,toward.getX()).multiply(strafe*side);
        Vector desired = tangent.add(toward.multiply(radial*(.145+.02*stage)));
        drift.multiply(.63).add(desired.multiply(.37));
        boolean moved = false;
        for (double angle : new double[]{0,strafe*1.15,-strafe*1.15,Math.PI}) {
            Location at = from.clone().add(drift.clone().rotateAroundY(angle));
            if (safe(entity,at,spawnLocation) && clearPath(entity,from,at) && entity.teleport(at)) {
                if (angle != 0) drift.rotateAroundY(angle);
                moved = true;
                break;
            }
        }
        if (moved) blockedSteps = 0;
        else if (++blockedSteps >= 5) { strafe *= -1; drift.zero(); blockedSteps = 0; }
        String action = !moved ? "hover" : evade ? (strafe > 0 ? "dodge_right" : "dodge_left")
                : radial > 0 ? "glide_forward" : radial < 0 ? "glide_back" : "hover";
        if (!action.equals(locomotion)) {
            locomotion = action;
            model.play(action);
        }
    }

    private int chooseOrdinary(long now) {
        double d = entity.getLocation().distance(player.getLocation());
        boolean visible = entity.hasLineOfSight(player);
        int best = -1, high = Integer.MIN_VALUE;
        for (int i = 0; i < ROTATION.length; i++) {
            int slot = (selection+i)%ROTATION.length;
            var s = ROTATION[slot];
            if (!difficulty.hasSkill(s) || ready[slot] > now) continue;
            if (slot == 2 && (!visible || d > difficulty.area(s).radius())) continue;
            if (slot == 3 && SaintDifficulty.MOVEMENT_POINTS.isEmpty()) continue;
            if (slot == 4 && !visible) continue;
            int score = switch (slot) {
                case 0 -> 5;
                case 1 -> tactics.camping() || !visible ? 11 : 6;
                case 2 -> tactics.pressed() ? 16 : 9;
                case 3 -> tactics.archery() || tactics.kiting() || !visible ? 12 : 5;
                default -> d > 9 ? 8 : 5;
            };
            score += tactics.score(s) + ThreadLocalRandom.current().nextInt(3);
            if (slot == (selection+ROTATION.length-1)%ROTATION.length && repeatCount > 0) score -= 8;
            if (score > high) { best = slot; high = score; }
        }
        return best;
    }

    private Location predict(int ticks) {
        Location actual = player.getLocation();
        Location p = tactics.predict(actual,ticks);
        return p.getBlock().isPassable() && p.clone().subtract(0,1,0).getBlock().getType().isSolid() ? p : actual;
    }

    private List<SaintDifficulty.Point> flightPoints() {
        Location start = entity.getLocation();
        var configured = SaintDifficulty.MOVEMENT_POINTS;
        Location previous = start;
        boolean valid = true;
        for (var point : configured) {
            Location next = new Location(entity.getWorld(),point.x(),point.y(),point.z());
            if (next.distanceSquared(spawnLocation)>28*28 || !clearPath(entity,previous,next)) { valid=false; break; }
            previous = next;
        }
        if (valid && safe(entity,previous,spawnLocation)) return configured;
        List<SaintDifficulty.Point> points = new ArrayList<>();
        previous = start;
        for (int i=0; i<configured.size(); i++) {
            double f = (i+1.0)/configured.size();
            Location next = start.clone().add(Math.sin(2*Math.PI*f)*5, Math.sin(Math.PI*f)*3,0);
            if (!clearPath(entity,previous,next)) next = start.clone();
            points.add(new SaintDifficulty.Point(next.getX(),next.getY(),next.getZ()));
            previous = next;
        }
        return points;
    }

    private void tick() {
        if (!entity.isValid() || entity.isDead() || !player.isOnline() || !player.getWorld().equals(entity.getWorld())) return;
        tactics.sample(player.getLocation(),entity.getLocation().distance(player.getLocation()),entity.hasLineOfSight(player));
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
            player.sendMessage(TaText.line("<#ffd166>" + Saint.DISPLAY_NAME + " <#aab8b0>» " + dialogue));
            nextDialogue = now + 20_000_000_000L;
        }
        ultimate = Math.min(FULL, ultimate + Math.max(0, now - lastTime) / 1_000_000_000.0 * 2);
        lastTime = now;
        if (rites != null) rites.tickMirrors();
        if (task == null) return;
        if (wind != null && ++windAge % 2 == 0) {
            windLayer(wind, 1 + windAge / 2);
            if (windAge == 4) wind = null;
        }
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
        // 追加施法与原有技能互斥，分身的行动单独推进。
        if (rites != null && rites.active()) {
            if (rites.advance(now) && task != null) {
                boolean broken = rites.shieldBroken();
                nextSkillAt = now + Math.max(rites.recoveryTicks(),broken ? 15 : 0) * 50_000_000L;
                rites.cancel();
                if (broken) {
                    gestureUntil = now + 750_000_000L;
                    model.play("shield_break");
                } else model.idle();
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
            warning.clear();
            hit(now);
            if (task == null) return;
            SaintDifficulty.AreaSkill settings = areaSkill(current);
            if (++strikes < settings.strikes()) {
                // 普通攻击的每一轮重新锁定玩家，其他技能沿用最初的目标位置。
                if (current == 0) target = predict(settings.strikeIntervalTicks());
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
            glide();
            if (rites != null && hurt && gestureUntil == 0 && nextSkillAt - now > 400_000_000L) {
                locomotion = null;
                model.play("hurt");
                gestureUntil = now + 400_000_000L;
            }
            return;
        }
        if (rites != null && rites.beginIfReady(now)) {
            gestureUntil = 0;
            locomotion = null;
            dodge = 0;
            return;
        }
        int skill = chooseOrdinary(now);
        if (skill >= 0) {
            repeatCount++;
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
        } else glide();
    }

    /** 普通技能结束后等待该技能设置的间隔；大招仍由进度条独立触发。 */
    private void finishSkill(long now) {
        warning.clear();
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
        if (safe(entity,ground,spawnLocation)) entity.teleport(ground);
        else if (safe(entity,entity.getLocation(),spawnLocation)) return;
        else for (int radius=1; radius<=5; radius++) {
            for (int i=0;i<8;i++) {
                Location p = ground.clone().add(radius*Math.cos(i*Math.PI/4),0,radius*Math.sin(i*Math.PI/4));
                if (safe(entity,p,spawnLocation) && entity.teleport(p)) return;
            }
        }
        facePlayer();
    }

    private void begin(int skill, long now) {
        warning.clear();
        gestureUntil = 0;
        locomotion = null;
        dodge = 0;
        current = skill;
        strikes = 0;
        previewTicks = 0;
        skillStart = now;
        nextAction = now;
        facePlayer();
        target = predict(skill <= 1 ? areaSkill(skill).warningTicks() : 0);
        direction = entity.getLocation().getDirection().setY(0).normalize();
        if (skill <= 3) hitAt = now + areaSkill(skill).warningTicks() * 50_000_000L;
        if (skill == 4) {
            moveStart = entity.getLocation().clone();
            movePoints = flightPoints();
            movePoint = 0;
            SaintDifficulty.Point point = movePoints.get(movePoint);
            moveEnd = new Location(entity.getWorld(), point.x(), point.y(), point.z());
        }
        // 动画从技能预警开始时播放，名称与难度表中的英文技能名保持一致。
        SaintDifficulty.Skill casting = switch (skill) {
            case 0 -> SaintDifficulty.Skill.NORMAL_ATTACK;
            case 1 -> SaintDifficulty.Skill.LIGHTNING;
            case 2 -> SaintDifficulty.Skill.SHOCKWAVE;
            case 3 -> SaintDifficulty.Skill.ULTIMATE;
            case 4 -> SaintDifficulty.Skill.MOVE;
            case 5 -> SaintDifficulty.Skill.BARRAGE;
            default -> throw new IllegalArgumentException("未知技能：" + skill);
        };
        BossTelegraph.cast(player, Saint.DISPLAY_NAME, casting.displayName());
        tactics.cast(casting,skill != 3);
        model.play(skill == 2 && tactics.pressed() ? "counter" : casting.animation());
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
            if (previewTicks++ % 3 != 0) return;
            int degrees = (int) Math.round(settings.halfAngleDegrees() * 2);
            if ((degrees == 90 || degrees == 96) && warning.show(center, "saint/shockwave/fan_" + degrees, 2 * radius, base)) {
                for (int i = -2; i <= 2; i++) {
                    double a = base + half * i / 2;
                    Location from = center.clone().add(Math.cos(a), .22, Math.sin(a));
                    Location to = center.clone().add(radius * Math.cos(a), .32, radius * Math.sin(a));
                    player.spawnParticle(Particle.TRAIL, from, 1, 0, 0, 0, 0,
                            new Particle.Trail(to, Color.fromRGB(164, 240, 255), 9));
                }
                return;
            }
            BossTelegraph.arc(player, center, radius, base - half, 2 * half, BossTelegraph.DANGER);
            for (double angle : new double[]{base - half, base + half}) {
                Location end = center.clone().add(radius * Math.cos(angle), 0, radius * Math.sin(angle));
                BossTelegraph.line(player, center, end, BossTelegraph.DANGER);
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

    /** 蚀界连环预警：红色外圈 + 随每次攻击倒计时收缩的星金内环。 */
    private void previewNormalAttack(Location center, double radius, int totalTicks) {
        int tick = previewTicks++;
        if (tick % 3 != 0) return;
        var world = entity.getWorld();
        double progress = Math.min(1.0, (double) tick / Math.max(1, totalTicks));
        double innerRadius = Math.max(0.4, radius * (1.0 - progress));
        if (!warning.circle(center, radius, BossArea.Circle.DANGER))
            BossTelegraph.ring(player, center, radius, BossTelegraph.DANGER);
        for (int i = 0; i < 8; i++) {
            double angle = 2 * Math.PI * i / 8 + tick * 0.15;
            Location inner = center.clone().add(Math.cos(angle) * innerRadius, 0.25, Math.sin(angle) * innerRadius);
            player.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION, inner, 1, 0, 0, 0, 0);
        }
        world.spawnParticle(Particle.GLOW, center.clone().add(0, 0.4, 0), 2, 0.4, 0.2, 0.4, 0);
    }

    /** 苍雷神罚预警：红色外环、收缩内环与自下而上的引雷电火花。 */
    private void previewLightning(Location center, double radius, int warningTicks) {
        int tick = previewTicks++;
        if (tick % 3 != 0) return;
        var world = entity.getWorld();
        double progress = Math.min(1.0, (double) tick / Math.max(1, warningTicks));
        double innerRadius = Math.max(0.4, radius * (1.0 - progress));
        if (!warning.circle(center, radius, BossArea.Circle.DANGER))
            BossTelegraph.ring(player, center, radius, BossTelegraph.DANGER);
        for (int i = 0; i < 8; i++) {
            double angle = 2 * Math.PI * i / 8 - tick * 0.18;
            Location inner = center.clone().add(Math.cos(angle) * innerRadius, 0.25, Math.sin(angle) * innerRadius);
            player.spawnParticle(Particle.ELECTRIC_SPARK, inner, 1, 0, 0, 0, 0);
        }
        // 引雷电弧向上汇聚
        for (double y = 0.4; y <= 2.0 + progress * 5.0; y += 1.1) {
            world.spawnParticle(Particle.ELECTRIC_SPARK, center.clone().add(0, y, 0), 2, 0.25, 0.15, 0.25, 0.03);
        }
        world.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION_OMINOUS, center.clone().add(0, 0.4, 0), 4, 0.7, 0.3, 0.7, 0.02);
    }

    private double ordinaryDamage(double base) {
        return rites == null ? base : rites.ordinaryDamage(base);
    }

    private void previewUltimate(Location center, int warningTicks) {
        int tick = previewTicks++;
        if (tick % 3 != 0) return;
        var world = entity.getWorld();
        double spin = tick * .08;
        // 全场攻击只在施法者头顶显示蓄力进度，地面不再出现避难标记。
        double progress = Math.min(1, (double) tick / warningTicks);
        Location crown = center.clone().add(0, 4.5, 0);
        BossTelegraph.arc(player, crown, 2, spin, Math.PI * 2 * progress, ULTIMATE_CHARGE_COLOR);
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

    /** 大招爆发瞬间粒子：中心超新星爆发、星辉气流与天降星陨。 */
    private void spawnUltimateBurst(Location center, double radius) {
        var world = entity.getWorld();
        Location core = center.clone().add(0, 1.5, 0);
        world.spawnParticle(Particle.EXPLOSION_EMITTER, core, 2, 1.5, 1.0, 1.5, 0);
        world.spawnParticle(Particle.SONIC_BOOM, core, 1, 0, 0, 0, 0);
        world.spawnParticle(Particle.FIREWORK, core, 80, 1.2, 1.2, 1.2, 0.45);
        world.spawnParticle(Particle.END_ROD, core, 60, 1.0, 1.0, 1.0, 0.35);

        for (int i = 0; i < 16; i++) {
            double angle = i * Math.PI / 8;
            Location at = center.clone().add(radius * .6 * Math.cos(angle), .35, radius * .6 * Math.sin(angle));
            player.spawnParticle(Particle.GUST, at, 1, 0, 0, 0, 0);
            player.spawnParticle(Particle.OMINOUS_SPAWNING, at, 4, .3, .35, .3, .02);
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
            player.damage(settings.damage(), entity);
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
        tactics.hit(ROTATION[current]);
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
        double baseAngle = Math.atan2(direction.getZ(), direction.getX());
        double half = Math.toRadians(halfAngleDegrees);
        Location front = center.clone().add(direction.clone().multiply(2.0)).add(0, 1.2, 0);
        player.spawnParticle(Particle.SONIC_BOOM, front, 1, 0, 0, 0, 0);
        player.spawnParticle(Particle.GUST, front, 1, 0, 0, 0, 0);
        wind = new Wind(center.clone(), radius, baseAngle, half);
        windAge = 0;
        windLayer(wind, 1);
    }

    // 伤害仍只结算一次，外两段气浪在第 2、4 刻跟进。
    private void windLayer(Wind wave, int layer) {
        if (layer == 1 || layer == 3) {
            player.playSound(player.getLocation(), "minecraft:entity.breeze.wind_burst",
                    SoundCategory.HOSTILE, layer == 1 ? .7f : 1f, layer == 1 ? .85f : .65f);
        }
        double dist = wave.radius * layer / 3.0;
        int count = 8 + layer * 4;
        for (int i = 0; i <= count; i++) {
            double angle = wave.base - wave.half + 2 * wave.half * i / count;
            Location point = wave.center.clone().add(Math.cos(angle) * dist, 0.8, Math.sin(angle) * dist);
            player.spawnParticle(i % 4 == 2 ? Particle.GUST : Particle.SMALL_GUST,
                    point, 1, .1, .1, .1, .02);
            if (i % 2 == 0) {
                Location start = point.clone().add(-Math.cos(angle) * wave.radius / 3, -.5,
                        -Math.sin(angle) * wave.radius / 3);
                Location crest = point.clone().add(0, .4 * layer, 0);
                player.spawnParticle(Particle.TRAIL, start, 1, 0, 0, 0, 0,
                        new Particle.Trail(crest, Color.fromRGB(195, 240, 255), 4));
            }
            if (layer == 2 && i % 3 == 0) {
                player.spawnParticle(Particle.SWEEP_ATTACK, point, 1, 0, 0, 0, 0);
            }
        }
    }

    /** 推进落雷遗留的持续伤害区：绘制雷电粒子并对区域内玩家定期造成伤害。 */
    private void tickZones(long now) {
        var iterator = zones.iterator();
        while (iterator.hasNext()) {
            HazardZone zone = iterator.next();
            if (now >= zone.expiresAt || player.isDead()) {
                zone.area.clear();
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
            tactics.hit(SaintDifficulty.Skill.LIGHTNING);
            player.damage(zone.damage, entity);
            if (task == null) return;
        }
    }

    private void drawHazardZone(HazardZone zone) {
        var world = entity.getWorld();
        if (!zone.area.circle(zone.center, zone.radius, BossArea.Circle.LIGHTNING))
            BossTelegraph.ring(player, zone.center, zone.radius, LIGHTNING_ZONE_COLOR);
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
            if (!clearPath(entity,entity.getLocation(),next) || !entity.teleport(next)) {
                finishSkill(now);
                return;
            }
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
        final int points = 18;
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points + spin;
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
                transformation.getScale().set(.16f, .16f, .16f);
                transformation.getTranslation().set(-.08f, -.08f, -.08f);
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
                tactics.hit(bullet.tracking ? SaintDifficulty.Skill.MOVE : SaintDifficulty.Skill.BARRAGE);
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
        tactics.close(plugin);
        if (task != null) { task.cancel(); task = null; }
        if (bossBar != null) { bossBar.remove(); bossBar = null; }
        bullets.forEach(Bullet::remove);
        bullets.clear();
        wind = null;
        warning.clear();
        zones.forEach(zone -> zone.area.clear());
        zones.clear();
        try {
            if (rites != null) {
                rites.close();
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
