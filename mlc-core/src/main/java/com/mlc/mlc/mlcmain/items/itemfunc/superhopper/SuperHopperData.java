package com.mlc.mlc.mlcmain.items.itemfunc.superhopper;

import com.mlc.mlc.Mlc;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Hopper;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * 超级漏斗数据模型与 PDC 序列化工具。
 */
public final class SuperHopperData {

    public static final int MAX_PER_CHUNK = 4;
    public static final int MAX_FILTER_MATERIALS = 14;
    public static final int MAX_BUFFER_TYPES = 27;
    public static final int[] RADIUS_OPTIONS = {1, 2, 4};
    public static final int DEFAULT_RADIUS = 4;
    public static final int MAX_OFFSET = 16;
    public static final long FULL_COOLDOWN_MS = 2000L;

    public static final NamespacedKey KEY_MARKER = new NamespacedKey(Mlc.instance, "super_hopper");
    public static final NamespacedKey KEY_OWNER = new NamespacedKey(Mlc.instance, "super_hopper_owner");
    public static final NamespacedKey KEY_ENABLED = new NamespacedKey(Mlc.instance, "super_hopper_enabled");
    public static final NamespacedKey KEY_FILTER_MODE = new NamespacedKey(Mlc.instance, "super_hopper_filter_mode");
    public static final NamespacedKey KEY_FILTER_ITEMS = new NamespacedKey(Mlc.instance, "super_hopper_filter_items");
    public static final NamespacedKey KEY_VOID_OVERFLOW = new NamespacedKey(Mlc.instance, "super_hopper_void_overflow");
    public static final NamespacedKey KEY_IGNORE_PLAYER_DROP = new NamespacedKey(Mlc.instance, "super_hopper_ignore_player_drop");
    public static final NamespacedKey KEY_OFFSET_X = new NamespacedKey(Mlc.instance, "super_hopper_offset_x");
    public static final NamespacedKey KEY_OFFSET_Y = new NamespacedKey(Mlc.instance, "super_hopper_offset_y");
    public static final NamespacedKey KEY_OFFSET_Z = new NamespacedKey(Mlc.instance, "super_hopper_offset_z");
    public static final NamespacedKey KEY_RADIUS = new NamespacedKey(Mlc.instance, "super_hopper_radius");
    public static final NamespacedKey KEY_HEIGHT = new NamespacedKey(Mlc.instance, "super_hopper_height");
    public static final NamespacedKey KEY_SHULKER_PACK = new NamespacedKey(Mlc.instance, "super_hopper_shulker_pack");
    public static final NamespacedKey KEY_PACK_BUFFER = new NamespacedKey(Mlc.instance, "super_hopper_pack_buffer");

    private SuperHopperData() {
    }

    public enum FilterMode {
        OFF("关闭过滤 · 全部收取", "吸收范围内的全部掉落物"),
        WHITELIST("白名单 · 仅收指定", "只吸收列表内的物品，重叠时优先收取"),
        BLACKLIST_IGNORE("黑名单 · 忽略不吸", "跳过列表内的物品，留给地面或其他漏斗"),
        BLACKLIST_VOID("黑名单 · 粉碎销毁", "直接粉碎销毁列表内的掉落物");

        private final String displayName;
        private final String description;

        FilterMode(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String displayName() {
            return displayName;
        }

        public String description() {
            return description;
        }

        public FilterMode next() {
            FilterMode[] values = values();
            return values[(ordinal() + 1) % values.length];
        }

        public static FilterMode fromString(String raw) {
            if (raw == null || raw.isEmpty()) return OFF;
            try {
                return valueOf(raw);
            } catch (IllegalArgumentException ignored) {
                return OFF;
            }
        }
    }

    public record BlockPos(UUID worldUid, int x, int y, int z) {
        public long ownChunkKey() {
            return chunkKey(x >> 4, z >> 4);
        }
    }

    public static final class Entry {
        public final BlockPos pos;
        public final String worldName;
        public final UUID ownerUuid;
        public boolean enabled;
        public FilterMode filterMode;
        public final EnumSet<Material> filterMaterials;
        public boolean voidOverflow;
        public boolean ignorePlayerDrop;
        public boolean shulkerPackMode;
        public BlockFace facing;
        public int radius;
        public int offsetX;
        public int offsetY;
        public int offsetZ;
        public long[] registeredChunks = new long[0];
        public final EnumMap<Material, Long> fullCooldownUntil = new EnumMap<>(Material.class);
        public final EnumMap<Material, Integer> packBuffer = new EnumMap<>(Material.class);
        public boolean bufferDirty;
        public long lastSweepMillis;

        public Entry(BlockPos pos, String worldName, UUID ownerUuid, boolean enabled,
                     FilterMode filterMode, EnumSet<Material> filterMaterials,
                     boolean voidOverflow, boolean ignorePlayerDrop, boolean shulkerPackMode,
                     int radius, int offsetX, int offsetY, int offsetZ) {
            this.pos = pos;
            this.worldName = worldName;
            this.ownerUuid = ownerUuid;
            this.enabled = enabled;
            this.filterMode = filterMode;
            this.filterMaterials = filterMaterials;
            this.voidOverflow = voidOverflow;
            this.ignorePlayerDrop = ignorePlayerDrop;
            this.shulkerPackMode = shulkerPackMode;
            this.radius = clampRadius(radius);
            this.offsetX = clampOffset(offsetX);
            this.offsetY = clampOffset(offsetY);
            this.offsetZ = clampOffset(offsetZ);
        }

        public int centerX() {
            return pos.x() + offsetX;
        }

        public int centerY() {
            return pos.y() + offsetY;
        }

        public int centerZ() {
            return pos.z() + offsetZ;
        }

        public boolean contains(int ix, int iy, int iz) {
            return Math.abs(ix - centerX()) <= radius
                    && Math.abs(iz - centerZ()) <= radius
                    && Math.abs(iy - centerY()) <= radius;
        }

        public double distanceSquared(double ix, double iy, double iz) {
            double dx = (centerX() + 0.5) - ix;
            double dy = (centerY() + 0.5) - iy;
            double dz = (centerZ() + 0.5) - iz;
            return dx * dx + dy * dy + dz * dz;
        }

        public boolean isCoolingDown(Material material, long now) {
            Long until = fullCooldownUntil.get(material);
            return until != null && now < until;
        }

        public void markFull(Material material, long now) {
            fullCooldownUntil.put(material, now + FULL_COOLDOWN_MS);
        }

        public void clearCooldowns() {
            fullCooldownUntil.clear();
        }
    }

    public static long chunkKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    public static boolean isSuperHopperItem(ItemStack item) {
        if (item == null || item.getType() != Material.HOPPER) return false;
        return item.getPersistentDataContainer().has(KEY_MARKER, PersistentDataType.BYTE);
    }

    public static boolean isSuperHopperBlock(PersistentDataContainer pdc) {
        return pdc != null && pdc.has(KEY_MARKER, PersistentDataType.BYTE);
    }

    public static boolean isVanillaEmptyShulkerBox(ItemStack item) {
        if (item == null || item.getType().isAir() || !Tag.SHULKER_BOXES.isTagged(item.getType())) {
            return false;
        }
        if (!item.hasItemMeta()) {
            return true;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return true;
        }
        if (meta.hasItemModel() || !meta.getPersistentDataContainer().isEmpty() || meta.hasEnchants()) {
            return false;
        }
        if (meta instanceof BlockStateMeta bsm && bsm.hasBlockState()) {
            return bsm.getBlockState() instanceof ShulkerBox box && box.getInventory().isEmpty();
        }
        return true;
    }

    public static boolean isPlainStackable(ItemStack item) {
        return item != null
                && !item.getType().isAir()
                && item.getMaxStackSize() > 1
                && !Tag.SHULKER_BOXES.isTagged(item.getType())
                && !item.hasItemMeta();
    }

    public static int countEmptyShulkerBoxes(Inventory hopperInv) {
        if (hopperInv == null) return 0;
        int total = 0;
        for (ItemStack item : hopperInv.getContents()) {
            if (isVanillaEmptyShulkerBox(item)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    public static boolean hasNonEmptyShulkerItems(Inventory hopperInv) {
        if (hopperInv == null) return false;
        for (ItemStack item : hopperInv.getContents()) {
            if (item != null && !item.getType().isAir() && !isVanillaEmptyShulkerBox(item)) {
                return true;
            }
        }
        return false;
    }

    public static Entry createDefault(BlockPos pos, String worldName, UUID ownerUuid) {
        return new Entry(
                pos,
                worldName,
                ownerUuid,
                true,
                FilterMode.OFF,
                EnumSet.noneOf(Material.class),
                true,
                true,
                false,
                DEFAULT_RADIUS,
                0,
                0,
                0
        );
    }

    public static Entry readFrom(Hopper hopper) {
        PersistentDataContainer pdc = hopper.getPersistentDataContainer();
        if (!isSuperHopperBlock(pdc)) return null;

        UUID owner = null;
        String ownerRaw = pdc.get(KEY_OWNER, PersistentDataType.STRING);
        if (ownerRaw != null && !ownerRaw.isEmpty()) {
            try {
                owner = UUID.fromString(ownerRaw);
            } catch (IllegalArgumentException ignored) {
            }
        }

        boolean enabled = pdc.getOrDefault(KEY_ENABLED, PersistentDataType.BYTE, (byte) 1) == 1;
        FilterMode mode = FilterMode.fromString(pdc.get(KEY_FILTER_MODE, PersistentDataType.STRING));
        EnumSet<Material> filters = decodeMaterials(pdc.get(KEY_FILTER_ITEMS, PersistentDataType.STRING));
        boolean voidOverflow = pdc.getOrDefault(KEY_VOID_OVERFLOW, PersistentDataType.BYTE, (byte) 1) == 1;
        boolean ignorePlayerDrop = pdc.getOrDefault(KEY_IGNORE_PLAYER_DROP, PersistentDataType.BYTE, (byte) 1) == 1;
        boolean shulkerPackMode = pdc.getOrDefault(KEY_SHULKER_PACK, PersistentDataType.BYTE, (byte) 0) == 1;
        int radius = pdc.getOrDefault(KEY_RADIUS, PersistentDataType.INTEGER, DEFAULT_RADIUS);
        int offsetX = pdc.getOrDefault(KEY_OFFSET_X, PersistentDataType.INTEGER, 0);
        int offsetY = pdc.getOrDefault(KEY_OFFSET_Y, PersistentDataType.INTEGER, 0);
        int offsetZ = pdc.getOrDefault(KEY_OFFSET_Z, PersistentDataType.INTEGER, 0);

        BlockPos pos = new BlockPos(hopper.getWorld().getUID(), hopper.getX(), hopper.getY(), hopper.getZ());
        Entry entry = new Entry(pos, hopper.getWorld().getName(), owner, enabled, mode, filters,
                voidOverflow, ignorePlayerDrop, shulkerPackMode, radius, offsetX, offsetY, offsetZ);
        if (hopper.getBlockData() instanceof org.bukkit.block.data.type.Hopper hopperData) {
            entry.facing = hopperData.getFacing();
        }
        decodePackBuffer(pdc.get(KEY_PACK_BUFFER, PersistentDataType.STRING), entry.packBuffer);
        entry.bufferDirty = false;
        return entry;
    }

    public static void writeTo(Hopper hopper, Entry entry) {
        PersistentDataContainer pdc = hopper.getPersistentDataContainer();
        pdc.set(KEY_MARKER, PersistentDataType.BYTE, (byte) 1);
        if (entry.ownerUuid != null) {
            pdc.set(KEY_OWNER, PersistentDataType.STRING, entry.ownerUuid.toString());
        } else {
            pdc.remove(KEY_OWNER);
        }
        pdc.set(KEY_ENABLED, PersistentDataType.BYTE, (byte) (entry.enabled ? 1 : 0));
        pdc.set(KEY_FILTER_MODE, PersistentDataType.STRING, entry.filterMode.name());
        pdc.set(KEY_FILTER_ITEMS, PersistentDataType.STRING, encodeMaterials(entry.filterMaterials));
        pdc.set(KEY_VOID_OVERFLOW, PersistentDataType.BYTE, (byte) (entry.voidOverflow ? 1 : 0));
        pdc.set(KEY_IGNORE_PLAYER_DROP, PersistentDataType.BYTE, (byte) (entry.ignorePlayerDrop ? 1 : 0));
        pdc.set(KEY_SHULKER_PACK, PersistentDataType.BYTE, (byte) (entry.shulkerPackMode ? 1 : 0));
        if (entry.packBuffer.isEmpty()) {
            pdc.remove(KEY_PACK_BUFFER);
        } else {
            pdc.set(KEY_PACK_BUFFER, PersistentDataType.STRING, encodePackBuffer(entry.packBuffer));
        }
        pdc.set(KEY_RADIUS, PersistentDataType.INTEGER, entry.radius);
        pdc.set(KEY_OFFSET_X, PersistentDataType.INTEGER, entry.offsetX);
        pdc.set(KEY_OFFSET_Y, PersistentDataType.INTEGER, entry.offsetY);
        pdc.set(KEY_OFFSET_Z, PersistentDataType.INTEGER, entry.offsetZ);
        pdc.remove(KEY_HEIGHT);
        hopper.update(false, false);
        entry.bufferDirty = false;
    }

    public static int nextRadius(int current) {
        return SuperHopperManager.nextOption(current, RADIUS_OPTIONS);
    }

    public static int clampRadius(int value) {
        for (int opt : RADIUS_OPTIONS) {
            if (opt == value) return value;
        }
        return DEFAULT_RADIUS;
    }

    public static int clampOffset(int value) {
        return Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, value));
    }

    private static String encodeMaterials(EnumSet<Material> materials) {
        if (materials.isEmpty()) return "";
        StringJoiner joiner = new StringJoiner(",");
        for (Material m : materials) {
            joiner.add(m.name());
        }
        return joiner.toString();
    }

    private static EnumSet<Material> decodeMaterials(String raw) {
        EnumSet<Material> set = EnumSet.noneOf(Material.class);
        if (raw == null || raw.isEmpty()) return set;
        for (String part : raw.split(",")) {
            if (part.isEmpty()) continue;
            Material m = Material.matchMaterial(part);
            if (m != null && m.isItem() && !m.isAir()) {
                set.add(m);
                if (set.size() >= MAX_FILTER_MATERIALS) break;
            }
        }
        return set;
    }

    private static String encodePackBuffer(EnumMap<Material, Integer> buffer) {
        StringJoiner joiner = new StringJoiner(",");
        for (var entry : buffer.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                joiner.add(entry.getKey().name() + ":" + entry.getValue());
            }
        }
        return joiner.toString();
    }

    private static void decodePackBuffer(String raw, EnumMap<Material, Integer> target) {
        target.clear();
        if (raw == null || raw.isEmpty()) return;
        for (String part : raw.split(",")) {
            int sep = part.indexOf(':');
            if (sep <= 0 || sep >= part.length() - 1) continue;
            Material m = Material.matchMaterial(part.substring(0, sep));
            if (m == null || !m.isItem() || m.isAir() || m.getMaxStackSize() <= 1 || Tag.SHULKER_BOXES.isTagged(m)) {
                continue;
            }
            try {
                int count = Integer.parseInt(part.substring(sep + 1));
                if (count > 0) {
                    target.put(m, count);
                    if (target.size() >= MAX_BUFFER_TYPES) break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }
}
