package com.mlc.mlcbot.management.ai;

import java.util.regex.Pattern;

/** Only unambiguous, standalone requests bypass language inference. */
record AiMiningOrder(String resource, int count, boolean deliver) {
    private static final Pattern ORDER = Pattern.compile(
            "^(?:请)?(?:你)?(?:帮我)?(?:去)?(?:往下)?(?:挖|采集)(?:一下|点|一些)?\\s*"
            + "(?:([1-9][0-9]?)\\s*(?:个|块|颗)?)?\\s*(钻石|铁|金|铜|煤炭?|青金石|红石|绿宝石)矿?(?:石)?(?:[，, ]*(交给我|给我|带回来给我))?[吧啊呀]?[。！!]*$");

    static AiMiningOrder parse(String text, String name) {
        String command = text.strip().replaceFirst("(?i)^@?" + Pattern.quote(name) + "[,，:：\\s]*", "");
        var match = ORDER.matcher(command);
        if (!match.matches()) return null;
        int count = match.group(1) == null ? 1 : Integer.parseInt(match.group(1));
        String key = switch (match.group(2)) {
            case "钻石" -> "DIAMOND_ORE";
            case "铁" -> "IRON_ORE";
            case "金" -> "GOLD_ORE";
            case "铜" -> "COPPER_ORE";
            case "煤", "煤炭" -> "COAL_ORE";
            case "青金石" -> "LAPIS_ORE";
            case "红石" -> "REDSTONE_ORE";
            case "绿宝石" -> "EMERALD_ORE";
            default -> throw new IllegalStateException();
        };
        return new AiMiningOrder(key, count, match.group(3) != null);
    }

    static org.bukkit.Material drop(String resource) {
        return org.bukkit.Material.valueOf(switch (resource) {
            case "IRON_ORE" -> "RAW_IRON";
            case "COPPER_ORE" -> "RAW_COPPER";
            case "GOLD_ORE" -> "RAW_GOLD";
            case "LAPIS_ORE" -> "LAPIS_LAZULI";
            default -> resource.replace("_ORE","");
        });
    }

    static String failure(String code) {
        return switch (code) {
            case "TUNNEL_NEEDS_PICKAXE" -> "缺少能采这种矿的镐，钻石矿需要铁镐、钻石镐或下界合金镐。";
            case "TUNNEL_NO_SAFE_ROUTE" -> "附近没有安全的矿道入口，请带我到空旷的泥土或石头地面。";
            case "TUNNEL_BREAK_DENIED", "BREAK_DENIED", "BREAK_CANCELLED" -> "方块破坏被拒绝，请检查领地保护。";
            case "TUNNEL_LOW_VITALS" -> "生命值或饥饿值过低。";
            case "TUNNEL_SEARCH_LIMIT" -> "已达到本轮探矿步数上限。";
            case "INVENTORY_FULL", "INVENTORY_FULL_OR_NO_DROPS" -> "背包空间不足或无法获得掉落物。";
            case "TUNNEL_UNSTABLE", "TUNNEL_UNSAFE" -> "需要先在安全的干燥地面站稳。";
            case "TUNNEL_DISABLED" -> "服务器已关闭自动开矿道，附近也没有可见目标。";
            case "STAY" -> "正在原地待命，请先解除待命。";
            default -> "执行中止（" + code + "）。";
        };
    }
}
