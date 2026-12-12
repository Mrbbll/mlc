package com.mlc.mlcbot.management.ai;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** Only ordinary, unmodified stacks may be spent by autonomous actions. */
final class AiItemPolicy {
    private AiItemPolicy() {}

    static boolean ordinary(ItemStack stack) {
        return stack != null && stack.getAmount() > 0 && !stack.hasItemMeta() && stack.getType() != Material.AIR;
    }

    record Transfer(boolean deposit, Material filter, int count) {
        Transfer {
            if (!deposit && filter == null) throw new IllegalArgumentException("item");
            if (count < 1 || count > 576) throw new IllegalArgumentException("count");
        }

        static Transfer from(com.google.gson.JsonObject args) {
            String action = requiredString(args, "action").toUpperCase(java.util.Locale.ROOT);
            String item = args.has("item") ? requiredString(args, "item") : "";
            int count = 16;
            if (args.has("count")) {
                var value = args.get("count");
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
                    throw new IllegalArgumentException("count");
                try { count = value.getAsBigDecimal().intValueExact(); }
                catch (ArithmeticException ex) { throw new IllegalArgumentException("count", ex); }
            }
            return parse(action, item, count);
        }

        private static String requiredString(com.google.gson.JsonObject args, String key) {
            var value = args.get(key);
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                    || value.getAsString().isBlank()) throw new IllegalArgumentException(key);
            return value.getAsString().strip();
        }

        static Transfer parse(String action, String item, int count) {
            boolean deposit = switch (action) {
                case "DEPOSIT" -> true;
                case "WITHDRAW" -> false;
                default -> throw new IllegalArgumentException("action");
            };
            Material filter = item.isEmpty() ? null : requireItem(item);
            return new Transfer(deposit, filter, count);
        }
    }

    static Material requireItem(String name) {
        // Preserve concrete vanilla names such as STONE, which the gathering planner aliases to COBBLESTONE.
        Material material = Material.matchMaterial(name);
        if (material == null) material = AiDependencyPlanner.matchMaterialOrAlias(name);
        if (material == null || material.isAir() || !material.isItem()) throw new IllegalArgumentException("item");
        return material;
    }
}
