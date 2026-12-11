package com.mlc.mlcbot.management.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;

/** Serializes an immutable main-thread snapshot without revealing internal block coordinates. */
final class AiPromptAssembler {
    private AiPromptAssembler() { }

    static String snapshot(AiPerception.Snapshot snapshot, boolean includeCoordinates) {
        return snapshot(snapshot, includeCoordinates, null);
    }

    static String snapshot(AiPerception.Snapshot snapshot, boolean includeCoordinates, JsonObject activePlan) {
        return snapshot(snapshot, includeCoordinates, activePlan, null);
    }

    static String snapshot(AiPerception.Snapshot snapshot, boolean includeCoordinates, JsonObject activePlan, JsonObject automaticCombat) {
        JsonObject root = new JsonObject();
        if (automaticCombat != null) root.add("automatic_combat", automaticCombat);
        if (activePlan != null && !activePlan.isEmpty()) {
            root.add("active_plan", activePlan);
        }
        JsonObject self = new JsonObject();
        self.addProperty("name", snapshot.name());
        self.addProperty("hp", String.format(Locale.ROOT, "%.1f/%.1f", snapshot.health(), snapshot.maxHealth()));
        self.addProperty("hunger", snapshot.hunger() + "/20");
        self.addProperty("held_item", snapshot.heldItem());
        self.addProperty("off_hand_item", snapshot.offHandItem());
        self.addProperty("world", snapshot.world());
        self.addProperty("height_y", snapshot.height());
        self.addProperty("yaw_degrees", snapshot.yaw());
        self.addProperty("pitch_degrees", snapshot.pitch());
        self.addProperty("facing", compass(snapshot.yaw()));
        if (includeCoordinates) {
            self.addProperty("x", snapshot.x());
            self.addProperty("z", snapshot.z());
        }
        self.addProperty("empty_inventory_slots", snapshot.emptySlots());
        self.addProperty("remaining_air", snapshot.air());
        self.addProperty("on_fire", snapshot.onFire());
        self.addProperty("drop_ahead", snapshot.dropAhead());
        self.add("armor", new Gson().toJsonTree(snapshot.equipment()));
        self.add("tools", new Gson().toJsonTree(snapshot.tools()));
        self.add("inventory_summary", new Gson().toJsonTree(snapshot.inventory()));
        self.addProperty("biome", snapshot.biome());
        self.addProperty("time_of_day", snapshot.time());
        self.addProperty("weather", snapshot.storm() ? "RAIN" : "CLEAR");
        self.addProperty("current_task", snapshot.task());
        root.add("self", self);

        JsonObject surroundings = new JsonObject();
        JsonArray players = new JsonArray(), threats = new JsonArray(), other = new JsonArray();
        for (AiPerception.Seen entity : snapshot.entities()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", entity.id());
            entry.addProperty("name", entity.name());
            entry.addProperty("type", entity.kind());
            entry.addProperty("distance_m", entity.distance());
            entry.addProperty("direction", entity.direction());
            if (!entity.held().isEmpty()) entry.addProperty("held", entity.held());
            if (entity.kind().equals("PLAYER")) {
                entry.addProperty("is_admin", entity.admin());
                players.add(entry);
            } else if (entity.hostile()) threats.add(entry);
            else other.add(entry);
        }
        JsonArray blocks = new JsonArray();
        List<AiPerception.BlockSeen> blockList = snapshot.blocks();
        java.util.Map<String, Integer> closestFacilities = new java.util.LinkedHashMap<>();
        for (int i = 0; i < blockList.size(); i++) {
            AiPerception.BlockSeen candidate = blockList.get(i);
            if (!isFacility(candidate.material())) continue;
            Integer previous = closestFacilities.get(candidate.material());
            if (previous == null || candidate.distance() < blockList.get(previous).distance()) closestFacilities.put(candidate.material(), i);
        }
        for (int i = 0; i < blockList.size(); i++) {
            AiPerception.BlockSeen block = blockList.get(i);
            if (java.util.Objects.equals(closestFacilities.get(block.material()), i)) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("id", "b" + i);
            entry.addProperty("type", block.material());
            entry.addProperty("visible", block.visible());
            entry.addProperty("underwater", block.underwater());
            entry.addProperty("distance_m", block.distance());
            entry.addProperty("direction", block.direction());
            if (includeCoordinates) {
                entry.addProperty("x", block.x());
                entry.addProperty("y", block.y());
                entry.addProperty("z", block.z());
            }
            blocks.add(entry);
        }
        surroundings.add("visible_players", players);
        surroundings.add("nearby_threats", threats);
        surroundings.add("other_entities", other);
        surroundings.add("notable_blocks", blocks);
        surroundings.addProperty("overhead", snapshot.overheadBlocked() ? "OBSTRUCTED" : "OPEN_SKY");
        JsonArray facilities = new JsonArray();
        List<Integer> facilityIndices = new ArrayList<>(closestFacilities.values());
        facilityIndices.sort(java.util.Comparator.comparingDouble(index -> blockList.get(index).distance()));
        for (int i : facilityIndices) {
            AiPerception.BlockSeen block = blockList.get(i);
            JsonObject facility = new JsonObject();
            facility.addProperty("id", "b" + i); facility.addProperty("type", block.material());
            facility.addProperty("distance_m", block.distance()); facility.addProperty("direction", block.direction());
            facility.addProperty("visible", block.visible()); facility.addProperty("underwater", block.underwater()); facilities.add(facility);
        }
        surroundings.add("nearby_facilities", facilities);
        root.add("surroundings", surroundings);
        return root.toString();
    }
    private static String compass(float yaw) {
        String[] directions = {"SOUTH", "SOUTH_WEST", "WEST", "NORTH_WEST", "NORTH", "NORTH_EAST", "EAST", "SOUTH_EAST"};
        return directions[Math.floorMod((int) Math.floor((yaw + 22.5) / 45.0), 8)];
    }
    private static boolean isFacility(String type) {
        return java.util.Set.of("CRAFTING_TABLE", "FURNACE", "BLAST_FURNACE", "SMOKER", "CHEST", "TRAPPED_CHEST", "BARREL").contains(type);
    }
}
