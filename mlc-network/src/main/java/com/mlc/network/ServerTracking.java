package com.mlc.network;

import net.minecraft.world.entity.UpdateInterval;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntityType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.spigotmc.SpigotWorldConfig;
import org.spigotmc.TrackingRange;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

final class ServerTracking {
    enum SpigotTrackingType {
        PLAYERS {
            @Override int get(SpigotWorldConfig cfg) { return cfg.playerTrackingRange; }
            @Override void set(SpigotWorldConfig cfg, int value) { cfg.playerTrackingRange = value; }
        },
        ANIMALS {
            @Override int get(SpigotWorldConfig cfg) { return cfg.animalTrackingRange; }
            @Override void set(SpigotWorldConfig cfg, int value) { cfg.animalTrackingRange = value; }
        },
        MONSTERS {
            @Override int get(SpigotWorldConfig cfg) { return cfg.monsterTrackingRange; }
            @Override void set(SpigotWorldConfig cfg, int value) { cfg.monsterTrackingRange = value; }
        },
        MISC {
            @Override int get(SpigotWorldConfig cfg) { return cfg.miscTrackingRange; }
            @Override void set(SpigotWorldConfig cfg, int value) { cfg.miscTrackingRange = value; }
        },
        DISPLAY {
            @Override int get(SpigotWorldConfig cfg) { return cfg.displayTrackingRange; }
            @Override void set(SpigotWorldConfig cfg, int value) { cfg.displayTrackingRange = value; }
        },
        OTHER {
            @Override int get(SpigotWorldConfig cfg) { return cfg.otherTrackingRange; }
            @Override void set(SpigotWorldConfig cfg, int value) { cfg.otherTrackingRange = value; }
        };

        abstract int get(SpigotWorldConfig cfg);
        abstract void set(SpigotWorldConfig cfg, int value);
    }

    private final Class<?> craftEntity = type("org.bukkit.craftbukkit.entity.CraftEntity");
    private final Method getHandle = method(craftEntity, "getHandle");
    private final Method getTracker = method(type("net.minecraft.world.entity.Entity"), "moonrise$getTrackedEntity");
    private final Field range = field(type("net.minecraft.server.level.ChunkMap$TrackedEntity"), "range");
    private final Field typeRange = field(type("net.minecraft.world.entity.EntityType"), "clientTrackingRange");
    private final Field typeInterval = field(type("net.minecraft.world.entity.EntityType"), "updateInterval");
    private final Field serverEntity = field(type("net.minecraft.server.level.ChunkMap$TrackedEntity"), "serverEntity");
    private final Field interval = field(type("net.minecraft.server.level.ServerEntity"), "updateInterval");
    private final Map<Object, Original> originals = new WeakHashMap<>();
    private final Map<Object, Integer> originalTypeRanges = new HashMap<>();
    private final Map<Object, Integer> originalTypeIntervals = new HashMap<>();
    private final Map<UUID, Map<SpigotTrackingType, Integer>> originalSpigotRanges = new HashMap<>();

    private record Original(int range, Object interval) {}

    void applyTypes(NetworkSettings.Tracking settings) {
        settings.clientRanges().forEach((type, chunks) -> {
            var nativeType = CraftEntityType.bukkitToMinecraft(type);
            originalTypeRanges.putIfAbsent(nativeType, (int) get(typeRange, nativeType));
            set(typeRange, nativeType, chunks);
        });
        settings.intervals().forEach((type, ticks) -> {
            var nativeType = CraftEntityType.bukkitToMinecraft(type);
            originalTypeIntervals.putIfAbsent(nativeType, (int) get(typeInterval, nativeType));
            set(typeInterval, nativeType, ticks);
        });
    }

    int updateAllTrackedEntities(NetworkSettings.Tracking settings) {
        int count = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (apply(entity, settings)) count++;
            }
        }
        return count;
    }

    boolean apply(Entity entity, NetworkSettings.Tracking settings) {
        Integer nextRange = settings.ranges().get(entity.getType());
        Integer nextInterval = settings.intervals().get(entity.getType());
        Integer clientRange = settings.clientRanges().get(entity.getType());
        if (nextRange == null && nextInterval == null && clientRange == null) return false;
        var handle = (net.minecraft.world.entity.Entity) invoke(getHandle, entity);
        Object tracker = invoke(getTracker, handle);
        if (tracker == null) return false;
        Object state = get(serverEntity, tracker);
        originals.computeIfAbsent(tracker, ignored -> {
            Integer originalClientRange = originalTypeRanges.get(handle.getType());
            int previousRange = originalClientRange == null ? (int) get(range, tracker)
                : TrackingRange.getEntityTrackingRange(handle, originalClientRange << 4);
            Integer originalInterval = originalTypeIntervals.get(handle.getType());
            Object previousInterval = originalInterval == null ? get(interval, state) : updateInterval(originalInterval);
            return new Original(previousRange, previousInterval);
        });
        if (clientRange != null) nextRange = TrackingRange.getEntityTrackingRange(handle, clientRange << 4);
        if (nextRange != null) set(range, tracker, nextRange);
        if (nextInterval != null) set(interval, state, updateInterval(nextInterval));
        return true;
    }

    static int getClientTrackingRange(EntityType type) {
        return CraftEntityType.bukkitToMinecraft(type).clientTrackingRange();
    }

    static int getUpdateInterval(EntityType type) {
        return CraftEntityType.bukkitToMinecraft(type).updateInterval();
    }

    static Map<String, Integer> getSpigotTrackingRanges(SpigotTrackingType type) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (World world : Bukkit.getWorlds()) {
            SpigotWorldConfig cfg = ((CraftWorld) world).getHandle().spigotConfig;
            result.put(world.getName(), type.get(cfg));
        }
        return result;
    }

    void setSpigotTrackingRange(SpigotTrackingType type, int value) {
        for (World world : Bukkit.getWorlds()) {
            SpigotWorldConfig cfg = ((CraftWorld) world).getHandle().spigotConfig;
            originalSpigotRanges.computeIfAbsent(world.getUID(), ignored -> new HashMap<>())
                .putIfAbsent(type, type.get(cfg));
            type.set(cfg, value);
        }
    }

    void restore() {
        originalTypeRanges.forEach((type, value) -> set(typeRange, type, value));
        originalTypeRanges.clear();
        originalTypeIntervals.forEach((type, value) -> set(typeInterval, type, value));
        originalTypeIntervals.clear();
        originals.forEach((tracker, values) -> {
            set(range, tracker, values.range());
            set(interval, get(serverEntity, tracker), values.interval());
        });
        originals.clear();
        originalSpigotRanges.forEach((worldId, values) -> {
            World world = Bukkit.getWorld(worldId);
            if (world == null) return;
            SpigotWorldConfig cfg = ((CraftWorld) world).getHandle().spigotConfig;
            values.forEach((type, rangeValue) -> type.set(cfg, rangeValue));
        });
        originalSpigotRanges.clear();
    }

    private static UpdateInterval updateInterval(int ticks) {
        return ticks == net.minecraft.world.entity.EntityType.NO_UPDATE_INTERVAL
            ? UpdateInterval.NEVER : UpdateInterval.periodic(ticks);
    }

    static final class ChunkRate {
        private final Method getHandle = method(type("org.bukkit.craftbukkit.entity.CraftPlayer"), "getHandle");
        private final Method getLoader = method(type("net.minecraft.server.level.ServerPlayer"), "moonrise$getChunkLoader");
        private final Field limiter = field(getLoader.getReturnType(), "chunkSendLimiter");
        private final Field loadLimiter = field(getLoader.getReturnType(), "chunkLoadTicketLimiter");
        private final Field generateLimiter = field(getLoader.getReturnType(), "chunkGenerateTicketLimiter");
        private final Method preview = declaredMethod(limiter.getType(), "previewAllocation", long.class);
        private final Method take = method(limiter.getType(), "takeAllocation", long.class);

        void throttle(Player player, int reserve, boolean includeLoadAndGenerate) {
            Object loader = invoke(getLoader, invoke(getHandle, player));
            if (loader == null) return;
            throttle(get(limiter, loader), reserve);
            if (includeLoadAndGenerate) {
                throttle(get(loadLimiter, loader), reserve);
                throttle(get(generateLimiter, loader), reserve);
            }
        }

        private void throttle(Object budget, int reserve) {
            long available = (long) invoke(preview, budget, Long.MAX_VALUE);
            if (available > reserve) invoke(take, budget, available - reserve);
        }
    }

    static final class SendDistance {
        private final Method getHandle = method(type("org.bukkit.craftbukkit.entity.CraftPlayer"), "getHandle");
        private final Method getHolder = method(type("net.minecraft.server.level.ServerPlayer"), "moonrise$getViewDistanceHolder");
        private final Method getDistances = method(getHolder.getReturnType(), "getViewDistances");
        private final Method getSendDistance = method(getDistances.getReturnType(), "sendViewDistance");

        int override(Player player) {
            Object holder = invoke(getHolder, invoke(getHandle, player));
            return (int) invoke(getSendDistance, invoke(getDistances, holder));
        }
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("缺少服务端类 " + name, e);
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) {
        try {
            Method method = type.getMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("缺少服务端方法 " + type.getName() + "." + name, e);
        }
    }

    private static Method declaredMethod(Class<?> type, String name, Class<?>... parameters) {
        try {
            Method method = type.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("缺少服务端方法 " + type.getName() + "." + name, e);
        }
    }

    private static Field field(Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("缺少服务端字段 " + type.getName() + "." + name, e);
        }
    }

    private static Object invoke(Method method, Object instance, Object... arguments) {
        try {
            return method.invoke(instance, arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法调用 " + method, e);
        }
    }

    private static Object get(Field field, Object instance) {
        try {
            return field.get(instance);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("无法读取 " + field, e);
        }
    }

    private static void set(Field field, Object instance, Object value) {
        try {
            field.set(instance, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("无法更新 " + field, e);
        }
    }
}
