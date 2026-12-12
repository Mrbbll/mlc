package com.mlc.mlcbot.management.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Set;

/**
 * OpenAI-compatible function-calling tool definitions for AI players,
 * including both primitive actions and Mindcraft-style high-level goal skills.
 */
final class AiToolSchemas {

    static final Set<String> ALL_TOOLS = Set.of(
            "chat_reply",
            "move_to_target",
            "turn",
            "build_shelter",
            "interact_block",
            "craft_goal",
            "gather_resource",
            "dig_tunnel",
            "descend_pillar",
            "smelt_item",
            "inspect_furnace",
            "container_action",
            "sleep_in_bed",
            "give_item",
            "equip_best_gear",
            "set_mode",
            "combat_response",
            "perform_gesture",
            "remember_landmark",
            "forget_landmark",
            "cancel_task",
            "organize_inventory",
            "set_goal");

    static final Set<String> SURFACING_BLOCKED_TOOLS = Set.of(
            "cancel_task",
            "move_to_target",
            "turn",
            "build_shelter",
            "interact_block",
            "craft_goal",
            "gather_resource",
            "dig_tunnel",
            "descend_pillar",
            "smelt_item",
            "inspect_furnace",
            "container_action",
            "sleep_in_bed",
            "give_item",
            "combat_response",
            "set_goal",
            "organize_inventory");

    static boolean allowedDuringScript(String tool, boolean human) {
        return switch (tool) {
            case "chat_reply", "remember_landmark", "forget_landmark" -> true;
            case "cancel_task" -> human;
            default -> false;
        };
    }

    private AiToolSchemas() {}

    static JsonArray buildTools() { return buildTools(true); }
    static JsonArray buildTools(boolean includeCoordinates) {
        JsonArray tools = new JsonArray();
        add(tools, "chat_reply",
                "回复游戏聊天；多人对话时可填写 event_id 指定回复对象",
                "{\"type\":\"object\",\"properties\":{\"messages\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},\"reply_to_event_id\":{\"type\":\"string\"},\"emotion\":{\"type\":\"string\"},\"impression\":{\"type\":\"string\"},\"affinity_delta\":{\"type\":\"integer\"}},\"required\":[\"messages\"]}");
        add(tools, "craft_goal",
                "【推荐】自动递归规划并完成合成目标（自动解决缺木头/木板/木棍/制作工作台/放置工作台/熔炼等全部前置步骤）",
                "{\"type\":\"object\",\"properties\":{\"item\":{\"type\":\"string\",\"description\":\"目标物品英文ID，例如 WOODEN_SWORD, STONE_PICKAXE, FURNACE, TORCH\"},\"count\":{\"type\":\"integer\",\"description\":\"需要制作的数量，默认 1\"}},\"required\":[\"item\"]}");
        add(tools, "descend_pillar",
                "从脚下的单格柱顶逐格拆柱下到地面。需要确认整根柱子有支撑和安全出口，不能用于挖井。",
                "{\"type\":\"object\",\"properties\":{}}");
        add(tools, "dig_tunnel",
                "从当前位置沿面朝的主要方向修建下行阶梯矿道，遇危险绕行或停止。仅在明确要求开挖矿道时用；采矿请用 gather_resource。",
                "{\"type\":\"object\",\"properties\":{\"length\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":160,\"description\":\"前进格数，默认8，受服务器上限约束\"}}}");
        add(tools, "gather_resource",
                "【推荐】持续收集指定数量的资源（会自动寻找多棵树或矿脉直至集齐，并清理挡路树叶，矿石不可见时会自主规划阶梯矿道探矿）",
                "{\"type\":\"object\",\"properties\":{\"resource\":{\"type\":\"string\",\"description\":\"资源类型，如 LOG, STONE, COAL_ORE, IRON_ORE, GOLD_ORE, DIAMOND_ORE, SAND, DIRT\"},\"count\":{\"type\":\"integer\",\"description\":\"目标收集数量，默认 4\"}},\"required\":[\"resource\"]}");
        add(tools, "smelt_item",
                "使用或放置熔炉熔炼物品并自动取出成品",
                "{\"type\":\"object\",\"properties\":{\"item\":{\"type\":\"string\",\"description\":\"原料或成品英文名，如 RAW_IRON, IRON_INGOT, SAND, BEEF\"},\"fuel\":{\"type\":\"string\",\"description\":\"燃料，如 COAL, CHARCOAL, OAK_PLANKS（可省略）\"},\"count\":{\"type\":\"integer\",\"description\":\"熔炼数量，默认 1\"}},\"required\":[\"item\"]}");
        add(tools, "inspect_furnace", "查看附近可见熔炉的原料、燃料、成品和燃烧状态；可用方块短 ID 指定。",
                "{\"type\":\"object\",\"properties\":{\"identifier\":{\"type\":\"string\"}}}");
        add(tools, "container_action",
                "向附近箱子/木桶存入(DEPOSIT)或取出(WITHDRAW)物品",
                "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"enum\":[\"DEPOSIT\",\"WITHDRAW\"]},\"item\":{\"type\":\"string\",\"description\":\"取物必须填写有效物品英文名，存物时可省略以自动存入多余杂物\"},\"count\":{\"type\":\"integer\",\"description\":\"数量，默认 16\"}},\"required\":[\"action\"]}");
        add(tools, "sleep_in_bed",
                "在夜晚或雷暴时使用附近或背包里的床睡觉并设置重生点",
                "{\"type\":\"object\",\"properties\":{}}");
        add(tools, "give_item",
                "将物品交给指定玩家；drop_here=true 时在当前位置丢弃",
                "{\"type\":\"object\",\"properties\":{\"player\":{\"type\":\"string\",\"description\":\"目标玩家名称\"},\"drop_here\":{\"type\":\"boolean\"},\"item\":{\"type\":\"string\",\"description\":\"物品英文ID\"},\"count\":{\"type\":\"integer\",\"description\":\"赠送数量，默认 1\"}},\"required\":[\"item\"]}");
        add(tools, "equip_best_gear",
                "立即从背包中穿戴最佳盔甲、副手盾牌/图腾并切换最强武器",
                "{\"type\":\"object\",\"properties\":{}}");
        add(tools, "set_mode",
                "开关后台自主行为模式（非破坏性中断当前长计划）",
                "{\"type\":\"object\",\"properties\":{\"mode\":{\"type\":\"string\",\"enum\":[\"auto_eat\",\"collect_drops\",\"self_defense\",\"stay\"]},\"enabled\":{\"type\":\"boolean\"}},\"required\":[\"mode\",\"enabled\"]}");
        add(tools, "turn", "相对当前视线转向；yaw_delta 正数向右，pitch_delta 正数向下。转向后重新观察前方 180 度。",
                "{\"type\":\"object\",\"properties\":{\"yaw_delta\":{\"type\":\"number\",\"minimum\":-180,\"maximum\":180},\"pitch_delta\":{\"type\":\"number\",\"minimum\":-180,\"maximum\":180}}}");
        add(tools, "move_to_target",
                "移动到玩家、方块（可用方块 id 如 b0、材料名或坐标）或地标；PLAYER 设置 follow=true 持续跟随",
                "{\"type\":\"object\",\"properties\":{\"target_type\":{\"type\":\"string\",\"enum\":[\"PLAYER\",\"BLOCK\",\"COORDS\",\"LANDMARK\"]},\"identifier\":{\"type\":\"string\"},\"follow\":{\"type\":\"boolean\"},\"sprint\":{\"type\":\"boolean\"}},\"required\":[\"identifier\"]}");
        add(tools, "build_shelter", "在附近合适位置建造简易庇护所", "{\"type\":\"object\",\"properties\":{}}");
        add(tools, "interact_block", "使用可见且触手可及的门、栅栏门、拉杆或按钮（identifier 是方块短 ID）",
                "{\"type\":\"object\",\"properties\":{\"identifier\":{\"type\":\"string\"}},\"required\":[\"identifier\"]}");
        add(tools, "combat_response",
                "对目标实体战斗、逃跑或举盾防御",
                "{\"type\":\"object\",\"properties\":{\"stance\":{\"type\":\"string\",\"enum\":[\"FIGHT\",\"FLEE\",\"SHIELD\"]},\"target_name\":{\"type\":\"string\"}},\"required\":[\"stance\"]}");
        add(tools, "perform_gesture",
                "点头、摇头或挥手",
                "{\"type\":\"object\",\"properties\":{\"gesture\":{\"type\":\"string\",\"enum\":[\"NOD\",\"SHAKE_HEAD\",\"WAVE\"]}},\"required\":[\"gesture\"]}");
        add(tools, "remember_landmark",
                "将当前位置保存为地标",
                "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\"}},\"required\":[\"label\"]}");
        add(tools, "forget_landmark",
                "忘记一个地标",
                "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\"}},\"required\":[\"label\"]}");
        add(tools, "cancel_task",
                "停止当前所有身体任务与计划",
                "{\"type\":\"object\",\"properties\":{}}");
        add(tools, "organize_inventory",
                "整理自己的背包，合并相同物品",
                "{\"type\":\"object\",\"properties\":{}}");
        add(tools, "set_goal",
                "创建多步连续计划并按顺序执行；可混合使用 craft_goal / gather_resource / combat_response 等工具",
                "{\"type\":\"object\",\"properties\":{\"description\":{\"type\":\"string\"},\"steps\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{\"tool\":{\"type\":\"string\"},\"arguments\":{\"type\":\"object\"}},\"required\":[\"tool\"]}}},\"required\":[\"steps\"]}");
        if (!includeCoordinates) {
            for (var entry : tools) {
                JsonObject function = entry.getAsJsonObject().getAsJsonObject("function");
                if (!"move_to_target".equals(function.get("name").getAsString())) continue;
                function.addProperty("description", "移动到可见玩家、方块短 ID 或已保存地标；禁止坐标。");
                JsonObject properties = function.getAsJsonObject("parameters").getAsJsonObject("properties");
                JsonArray types = new JsonArray();
                types.add("PLAYER"); types.add("BLOCK"); types.add("LANDMARK");
                properties.getAsJsonObject("target_type").add("enum", types);
            }
        }
        return tools;
    }

    private static void add(JsonArray tools, String name, String description, String schema) {
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        JsonObject fn = new JsonObject();
        fn.addProperty("name", name);
        fn.addProperty("description", description);
        fn.add("parameters", JsonParser.parseString(schema));
        tool.add("function", fn);
        tools.add(tool);
    }
}
