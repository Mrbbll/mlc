package com.mlc.mlc.mlcmain.cosmetics;

import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.AuraCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.BackCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.SlotType;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.TrailCosmetic;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家时装穿戴、染色与解锁权限存储（持久化在玩家 PDC 中）。
 */
public final class CosmeticStore {
    private static final NamespacedKey BACK_KEY = new NamespacedKey("mlc", "cosmetic_back");
    private static final NamespacedKey BACK_COLOR_KEY = new NamespacedKey("mlc", "cosmetic_back_color");
    private static final NamespacedKey AURA_KEY = new NamespacedKey("mlc", "cosmetic_aura");
    private static final NamespacedKey TRAIL_KEY = new NamespacedKey("mlc", "cosmetic_trail");
    private static final NamespacedKey SELF_BACK_KEY = new NamespacedKey("mlc", "cosmetic_self_back");
    private static final NamespacedKey UNLOCKED_BACKS_KEY = new NamespacedKey("mlc", "cosmetic_unlocked_backs");
    private static final NamespacedKey UNLOCKED_AURAS_KEY = new NamespacedKey("mlc", "cosmetic_unlocked_auras");
    private static final NamespacedKey UNLOCKED_TRAILS_KEY = new NamespacedKey("mlc", "cosmetic_unlocked_trails");

    public static final class Profile {
        String backId;
        int backColor = 0xFFFFFF;
        String auraId;
        String trailId;
        boolean selfBackVisible = true;
        final Set<String> unlockedBacks = new LinkedHashSet<>();
        final Set<String> unlockedAuras = new LinkedHashSet<>();
        final Set<String> unlockedTrails = new LinkedHashSet<>();

        public String backId() {
            return backId;
        }

        public Color effectiveBackColor() {
            return Color.fromRGB(backColor & 0xFFFFFF);
        }

        public String auraId() {
            return auraId;
        }

        public String trailId() {
            return trailId;
        }

        public boolean selfBackVisible() {
            return selfBackVisible;
        }

        public Color colorFor(SlotType slot) {
            return slot == SlotType.BACK ? effectiveBackColor() : Color.WHITE;
        }

        public boolean hasAny() {
            return backId != null || auraId != null || trailId != null;
        }

        Set<String> mutableUnlocked(SlotType slot) {
            return switch (slot) {
                case BACK -> unlockedBacks;
                case AURA -> unlockedAuras;
                case TRAIL -> unlockedTrails;
            };
        }
    }

    private static final Map<UUID, Profile> PROFILES = new ConcurrentHashMap<>();

    private CosmeticStore() {
    }

    public static Profile get(Player player) {
        return PROFILES.computeIfAbsent(player.getUniqueId(), ignored -> loadFromPdc(player));
    }

    public static void unload(UUID playerId) {
        PROFILES.remove(playerId);
    }

    public static void clearAllCache() {
        PROFILES.clear();
    }

    public static boolean hasAllAccess(Player player) {
        return player != null && (player.isOp()
                || player.hasPermission("mlc.op")
                || player.hasPermission("mlc.cosmetic.admin")
                || player.hasPermission("mlc.cosmetic.*"));
    }

    public static boolean isUnlocked(Player player, SlotType slot, String id) {
        if (player == null || slot == null || id == null || id.isBlank()) return false;
        if (hasAllAccess(player)) return true;
        String slotKey = slot.key();
        if (player.hasPermission("mlc.cosmetic." + slotKey + ".*")) return true;
        if (player.hasPermission("mlc.cosmetic." + slotKey + "." + id.replace('/', '.'))) return true;
        return get(player).mutableUnlocked(slot).contains(id);
    }

    public static Set<String> storedUnlocked(Player player, SlotType slot) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(get(player).mutableUnlocked(slot)));
    }

    public static boolean grant(Player player, SlotType slot, String id) {
        if (player == null || slot == null || !CosmeticCatalog.exists(slot, id)) return false;
        Profile profile = get(player);
        boolean added = profile.mutableUnlocked(slot).add(id);
        if (added) saveSet(player, unlockKeyFor(slot), profile.mutableUnlocked(slot));
        return added;
    }

    public static int grantAll(Player player, SlotType slot) {
        if (player == null || slot == null) return 0;
        Profile profile = get(player);
        Set<String> set = profile.mutableUnlocked(slot);
        int added = 0;
        for (String id : CosmeticCatalog.idsFor(slot)) {
            if (set.add(id)) added++;
        }
        if (added > 0) saveSet(player, unlockKeyFor(slot), set);
        return added;
    }

    public static boolean revoke(Player player, SlotType slot, String id) {
        if (player == null || slot == null || id == null) return false;
        Profile profile = get(player);
        boolean removed = profile.mutableUnlocked(slot).remove(id);
        if (removed) saveSet(player, unlockKeyFor(slot), profile.mutableUnlocked(slot));
        clearEquippedIfMatches(player, profile, slot, id);
        return removed;
    }

    public static int revokeAll(Player player, SlotType slot) {
        if (player == null || slot == null) return 0;
        Profile profile = get(player);
        Set<String> set = profile.mutableUnlocked(slot);
        int removed = set.size();
        if (removed > 0) {
            set.clear();
            saveSet(player, unlockKeyFor(slot), set);
        }
        clearEquippedIfLocked(player, profile, slot);
        return removed;
    }

    public static void setBack(Player player, BackCosmetic back) {
        Profile profile = get(player);
        profile.backId = back != null ? back.id() : null;
        saveString(player, BACK_KEY, profile.backId);
    }

    public static void setAura(Player player, AuraCosmetic aura) {
        Profile profile = get(player);
        profile.auraId = aura != null ? aura.id() : null;
        saveString(player, AURA_KEY, profile.auraId);
    }

    public static void setTrail(Player player, TrailCosmetic trail) {
        Profile profile = get(player);
        profile.trailId = trail != null ? trail.id() : null;
        saveString(player, TRAIL_KEY, profile.trailId);
    }

    public static void setColor(Player player, SlotType slot, Color color) {
        if (slot != SlotType.BACK) return;
        Profile profile = get(player);
        int rgb = color != null ? (color.asRGB() & 0xFFFFFF) : -1;
        profile.backColor = rgb >= 0 ? rgb : 0xFFFFFF;
        saveInt(player, BACK_COLOR_KEY, profile.backColor);
    }

    public static void toggleSelfBackVisible(Player player) {
        Profile profile = get(player);
        profile.selfBackVisible = !profile.selfBackVisible;
        player.getPersistentDataContainer().set(SELF_BACK_KEY, PersistentDataType.BYTE, (byte) (profile.selfBackVisible ? 1 : 0));
    }

    private static void clearEquippedIfMatches(Player player, Profile profile, SlotType slot, String id) {
        if (isUnlocked(player, slot, id)) return;
        switch (slot) {
            case BACK -> {
                if (id.equals(profile.backId)) setBack(player, null);
            }
            case AURA -> {
                if (id.equals(profile.auraId)) setAura(player, null);
            }
            case TRAIL -> {
                if (id.equals(profile.trailId)) setTrail(player, null);
            }
        }
    }

    private static void clearEquippedIfLocked(Player player, Profile profile, SlotType slot) {
        switch (slot) {
            case BACK -> {
                if (profile.backId != null && !isUnlocked(player, SlotType.BACK, profile.backId)) setBack(player, null);
            }
            case AURA -> {
                if (profile.auraId != null && !isUnlocked(player, SlotType.AURA, profile.auraId)) setAura(player, null);
            }
            case TRAIL -> {
                if (profile.trailId != null && !isUnlocked(player, SlotType.TRAIL, profile.trailId)) setTrail(player, null);
            }
        }
    }

    private static Profile loadFromPdc(Player player) {
        Profile profile = new Profile();
        PersistentDataContainer pdc = player.getPersistentDataContainer();

        loadSet(pdc, UNLOCKED_BACKS_KEY, SlotType.BACK, profile.unlockedBacks);
        loadSet(pdc, UNLOCKED_AURAS_KEY, SlotType.AURA, profile.unlockedAuras);
        loadSet(pdc, UNLOCKED_TRAILS_KEY, SlotType.TRAIL, profile.unlockedTrails);

        String backId = pdc.get(BACK_KEY, PersistentDataType.STRING);
        profile.backId = CosmeticCatalog.findBack(backId) != null ? backId : null;
        Integer backColor = pdc.get(BACK_COLOR_KEY, PersistentDataType.INTEGER);
        if (backColor != null) profile.backColor = backColor & 0xFFFFFF;

        String auraId = pdc.get(AURA_KEY, PersistentDataType.STRING);
        profile.auraId = CosmeticCatalog.findAura(auraId) != null ? auraId : null;

        String trailId = pdc.get(TRAIL_KEY, PersistentDataType.STRING);
        profile.trailId = CosmeticCatalog.findTrail(trailId) != null ? trailId : null;

        Byte selfBack = pdc.get(SELF_BACK_KEY, PersistentDataType.BYTE);
        profile.selfBackVisible = selfBack == null || selfBack != 0;
        return profile;
    }

    private static NamespacedKey unlockKeyFor(SlotType slot) {
        return switch (slot) {
            case BACK -> UNLOCKED_BACKS_KEY;
            case AURA -> UNLOCKED_AURAS_KEY;
            case TRAIL -> UNLOCKED_TRAILS_KEY;
        };
    }

    private static void loadSet(PersistentDataContainer pdc, NamespacedKey key, SlotType slot, Set<String> out) {
        String raw = pdc.get(key, PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) return;
        for (String token : raw.split("\n")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty() && CosmeticCatalog.exists(slot, trimmed)) {
                out.add(trimmed);
            }
        }
    }

    private static void saveSet(Player player, NamespacedKey key, Collection<String> ids) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (ids == null || ids.isEmpty()) pdc.remove(key);
        else pdc.set(key, PersistentDataType.STRING, String.join("\n", ids));
    }

    private static void saveString(Player player, NamespacedKey key, String value) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (value == null) pdc.remove(key);
        else pdc.set(key, PersistentDataType.STRING, value);
    }

    private static void saveInt(Player player, NamespacedKey key, int value) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (value < 0) pdc.remove(key);
        else pdc.set(key, PersistentDataType.INTEGER, value);
    }
}
