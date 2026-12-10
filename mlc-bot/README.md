# mlc-bot

Paper **26.3 / Java 25** 的内部功能模块，随 mlc-core 的 Shadow JAR 打包。服务器无需另装 Citizens 或 PracticeBot。

## 内部职责

`MlcBot` 负责装配与生命周期；`service()` 和 `aiPlayers()` 是供其他模块使用的入口。内部按数据和功能管理划分：

| 板块 | 职责 | 主要代码 |
| --- | --- | --- |
| 数据 | NPC 定义及 YAML 存储、AI 配置与 SQLite 记忆、营地生成标记 | `data/NpcData`、`NpcRepository`、`AiMemoryRepository`、`AiConfigRepository`、`CampSpawnRepository` 及其实现 |
| 命令和路由管理 | 命令解析、权限、补全、菜单和玩家临时路线 | `management/command/` |
| PvP 管理 | 战斗初始化、战斗事件、图腾供应、寻敌与野外营地生成 | `management/pvp/`；战斗策略在 `combat/`、`practice/` |
| NPC 管理 | 持久 NPC 生命周期、外观、交互及客户端显示 | `management/npc/` |
| 假人管理 | 共享实体生命周期、生成与清理、玩家操作 | `management/bot/`；原生实体在 `nms/`，导航在 `navigation/` |
| AI 管理 | 对话、感知、行动、合成和异步记忆调用 | `management/ai/`；对外接口在 `aiplayer/api/` |

数据接口由入口注入 NPC、AI 和营地管理器，命令通过各功能的操作接口调用管理器。假人管理器集中负责实体所有权和清理，PvP 管理器处理战斗策略与事件，AI 通过 `AiBotEntities` 使用需要的实体操作。NPC 与 AI 的存档格式和文件位置不变。

## 使用

默认仅 OP 拥有 `mlc.bot` 权限，也可通过权限插件授予玩家。

```text
/mlcbot spawn normal normal
/mlcbot spawn cpvp hard
/mlcbot spawn anchor pro
/mlcbot spawn mace hard
/mlcbot spawn advanced expert
/mlcbot spawn dummy easy
/mlcbot remove
```

| 类型 | 行为 |
| --- | --- |
| `normal` / `sword` | 原版近战控制器：侧移、W-tap、S-tap、跳跃暴击、切斧破盾、受击退让和水中移动，按强度开启相应功能 |
| `cpvp` / `crystal` | 原版水晶放置/击破、黑曜石布局、剑术补刀、珍珠追击/撤退/落点预测、金苹果回血、空中与水中处理 |
| `anchor` / `cpvp-anchor` | CPVP 加原版高级锚策略：选址、自伤和收益评估、遮挡萤石、放置、充能、引爆、近距离压制及防守调度 |
| `mace` / `cpvp-mace` | CPVP 加原版重锤策略：下降换锤、剑/锤切换、珍珠衔接及空中攻击窗口判断 |
| `advanced` / `full` / `cpvp-full` | 同时启用水晶、锚、重锤、珍珠、回血、侧移和原版软障碍拆除策略，由原状态机根据战况选择动作 |
| `dummy` | 可受伤、不主动攻击的练习靶子 |

锚和重锤是原插件 CPVP 的策略开关，上表新增的是固定预设。因此 `mace` 也会使用水晶，`anchor` 也会按收益选择水晶；不是纯锤或纯锚机器人。锚按原版逻辑仅在可以爆炸的维度使用，下界不会引爆。

强度映射：`easy` / `1` → **EASY**，`normal` / `medium` / `2` → **MEDIUM**，`hard` / `3` → **HARD**，`expert` / `pro` / `4` → **PRO**。CPVP 使用原版时序表、犹豫概率、水晶失误间隔和非紧急珍珠克制参数。NORMAL 使用原版 aggression、移动、暴击概率和暴击速度参数组合；攻击距离统一为 NORMAL 的 3 格。NORMAL 保留 PracticeBot 的伤害和击退计算（包括 aggression 伤害倍率），CPVP 剑/锤、水晶和锚使用服务器实体攻击/爆炸机制。dummy 不使用强度。

指令生成的机器人由生成者管理，每人一个，全服最多 32 个，重新生成成功后替换旧机器人。攻击目标每 tick 选择同世界 48 格以内最近的生存模式真人，排除死亡、离线玩家及 NPC；生成者也可以成为目标，但不再是唯一目标。没有合适目标时停止攻击；切换目标时取消旧目标的延迟动作并重置战斗状态。生成者退出、机器人死亡、所在区块/世界卸载及模块卸载时清理；生成者死亡、换世界、改变游戏模式或走远不会阻止机器人攻击其他玩家。

## 野外废弃营地

原版废弃营地（`minecraft:abandoned_camp_*`，覆盖所有生物群系变体）会自动生成一个机器人。模式在 `normal`、`cpvp`、`anchor`、`mace`、`advanced`、`dummy` 中等概率随机，难度在 `easy`、`normal`、`hard`、`expert` 中独立等概率随机。每个营地整体只生成一个，不按帐篷部件数重复生成。

所有区块（包括旧区块）加载后会检查营地，下一 tick 尝试生成，20 tick 后再检查一次。玩家传送或加入后也会检查目的地周围 5×5 个已加载区块，覆盖传送到已加载区块、`/locate` 后传送到旧营地等情况。检测不受玩家游戏模式影响；创造模式玩家仍不会成为攻击目标。只查询已加载的地形，在主线程寻找营地范围内的安全位置，再创建机器人；位置暂不可用或生成失败时，不写入成功标记，后续检测可以重试。营地的成功标记保存在结构 PDC 中，防止跨区块加载、重启或重新加载模块时重复刷怪。以前没有刷过机器人的营地也会在加载或玩家到达时补刷。生成成功会记录世界、坐标、模式和难度日志，找不到安全位置时会记录重试警告。

野外机器人独立于玩家，不替换指令机器人，也不占用指令机器人的 32 个名额；附近玩家退出后仍可攻击其他符合条件的玩家。死亡、所在区块/世界卸载或模块卸载时清理，清理后该营地不再补刷。机器人运行状态不存盘，只有营地的成功标记保存到世界数据中。

## 固定 kits 与世界交互

NORMAL/DUMMY 使用默认下界合金保护 IV 套装、锋利 V 剑、破盾斧，kit 中包含 2 个图腾（副手 1 个、背包 1 个）。CPVP 各预设直接使用 `CpvpInventoryController.java`（原版 `x/bs.java`）的内置装备生成：爆炸保护 IV 裤子、摔落保护 IV 靴子、锋利 V/击退 I 剑、破甲 IV/致密 V 重锤、效率 V 镐、水晶、黑曜石、金苹果及末影珍珠。锚预设的第 4/8 槽分别放锚和萤石，背包布局沿用原版；图腾保持现有 kit 的 65 个（副手 1 个、背包 64 个）。装备不可破坏；CPVP 普通消耗品按原版自动补充。图腾只从实际背包搬到空副手，搬运时扣除背包数量，不再有额外的 99 次虚拟储备，kit 内图腾耗尽后不会补充。装备生成完毕后按实际图腾数记录本次机器人生命周期的复活上限，每次未取消的图腾复活事件扣减一次，额度耗尽后取消再次复活；背包重建、切换目标不会重置额度，服务端或其他监听器没有扣除的多余图腾会在下一 tick 清除。

只在内存加载 JAR 内的固定默认战斗参数，不向服务器生成 config.yml、kits 文件、模板文件或 NPC 存档。机器人死亡不会掉落装备/经验，也不会触发 MLC 的假人回溯文件与死亡扣血逻辑。

原策略的方块放置、水晶使用、锚充能/引爆通过 Bukkit 放置/交互事件；拆障通过玩家破坏接口及方块破坏事件，禁用机器人拆障掉落和经验。保护插件可以取消这些动作。机器人自己的水晶和锚爆炸允许破坏地形，仍受服务器爆炸事件和领地保护限制。

所有战斗延迟任务均属于当前机器人，移除时取消整个动作链并清除尚存水晶/珍珠。放置和拆除的临时方块记录原状态，清理时仅还原仍符合机器人最后修改状态的已加载方块，避免覆盖玩家后续改动。每个机器人最多记录 256 个修改位置、同时保留 128 个水晶实体；原有多机器人自适应扫描节流继续生效。

## 移植来源与适配范围

直接从用户提供的 `PracticeBot-Source` 提取战斗策略/状态类，保持原算法。`practice/x` 中的 68 个类现已按职责重命名，类顶部标注用途及原文件名；方法与字段仍保留原名。完整对照见 [战斗类命名说明](src/main/java/com/mlc/mlcbot/practice/x/README.md)。主要入口如下：

| 原源码 | 当前类名 | 模块中的作用 |
| --- | --- | --- |
| `BotTrait`、`x/u` 的战斗前置 tick | `BotTrait`、`CombatBrain` | 战斗状态、受击历史、暴击阶段与落地状态；去除持久化和编辑器生命周期 |
| `x/v`、`x/x`、`x/y` | `MeleeCombatController`、`MeleeMovementController`、`ShieldController` | NORMAL 近战、地形/水中移动、破盾及盾牌控制 |
| `x/av`、`x/au` | `CpvpCombatController`、`CpvpCombatLoop` | CPVP 策略门面与主状态机 |
| `x/as`、`x/an`、`x/ao`、`x/ar` | `AnchorCombatController`、`AnchorCombatEvaluator`、`AnchorActionExecutor`、`AnchorCombatPlanner` | 高级锚计划、评估、动作链和恢复 |
| `x/bv`、`x/f1` | `SwordMaceController`、`AerialMaceController` | 剑/重锤、空中状态与珍珠衔接 |
| `x/g0`、`x/g1` | `PearlCombatController`、`PearlTrajectoryPredictor` | 珍珠决策、弹道与落点预测 |
| `x/bo`、`x/bh`、`x/bf`、`x/ba` | `CrystalActionExecutor`、`ObsidianPlacementController`、`CrystalCombatController`、`CrystalCombatPlanner` | 黑曜石、水晶、拆障、爆炸收益与战斗计划 |
| `x/br`、`x/bs`、`x/ae`、`x/ag` | `GoldenAppleController`、`CpvpInventoryController`、`CpvpSettings`、`CpvpDifficultyPreset` | 回血、原版固定 kits、难度和行为参数 |

本地源码的顶层类型只有 NORMAL、CPVP、DUMMY，模板资源也围绕这三类。未找到 UHC、矿车、弓箭或风弹的独立控制器，因此没有将宣传内容当作已实现模式。GUI、模板编辑、管理员命令、独立插件初始化和外部配置系统不在本模块移植范围。

NPC 与导航沿用此前的 Citizens 提取实现：

- `nms/EmptyChannel`、`nms/EmptyPacketListener` 直接来自本地 Citizens2；空连接与 `BotPlayer` 按其 26.3 HumanController/EntityHumanNPC 流程适配。
- `practice/bridge/` 提供原策略所需 NPC、FollowTrait、Navigator 接口，连接现有内置假人和 A*；不是外部 Citizens 插件依赖。FollowTrait 保留导航取消后的重新跟随行为。
- `navigation/BotNavigator` 按 Citizens 分 tick A* 结构裁剪，每 tick 最多 96 个节点，总上限 2048、水平范围 24 格，只查询已加载区块。主要适用于完整方块地形，支持一格跳跃、最多三格下降；不包含 Citizens 所有楼梯、门和异步导航特性。

`combat/CombatBrain` 负责入口和前置状态，`combat/PracticeProfiles` 负责指令预设，`combat/CombatRuntime` 负责世界保护事件、任务归属和清理。原策略放置/爆炸出口经过这些适配，故世界破坏与持久化行为和独立原插件存在差别。

`nms/EntityGroundState` 从当前 Paper 26.3 的实体句柄读取着地标记，替代弃用的 `Player.isOnGround()`，沿用 CraftEntity 使用的原生标记。机器人身份由 `BotIdentity` 使用 PDC 的 `mlc:bot` 标记识别；标记在生成前写入，死亡和传送监听也使用同一入口，不依赖旧的 `FixedMetadataValue`。内置 NPC 注册表仍兼容外部插件已有的 `NPC` 元数据标记。

Citizens 的 OSL-3.0 许可证随 JAR 保存于 `META-INF/mlc-bot/CITIZENS-LICENSE.txt`。Citizens 衍生部分遵循该许可证；PracticeBot 策略来源为用户提供的本地源码，未找到单独的许可证文件。

## 构建与验证

```powershell
.\gradlew.bat :mlc-bot:test :mlc-core:build
```

Paperweight 2.0.0-beta.24 需要 Gradle 9.7.1，wrapper 已同步。Paper 开发包仅用于编译，服务器 NMS/CraftBukkit 类不会打进最终 JAR。

24 项自动测试覆盖绕墙导航、动态障碍重规划、搜索预算、原版难度时序与失误参数、机器人之间参数隔离、爆炸自伤取舍、珍珠重力/阻力积分和弹道边界，以及 NPC 注册前的机器人识别、真人目标筛选和外部 NPC 兼容。回归测试覆盖 CPVP、锚、重锤和高级模式共用的悬空目标水晶底座搜索，防止将候选高度的 LinkedHashSet 强制转换为 List；图腾测试验证 kit 耗尽、堆叠搬运、副手保护、服务端不扣物品时仍限制复活次数、原版扣物品时不重复扣除，以及背包刷新不能重置复活额度。寻敌测试验证最近生存玩家、模式切换、距离边界及无有效目标的情况。已通过完整 Gradle 构建。

尚未运行实际 Paper 服务器实测。上线前仍需检查假人显示、追击和伤害、锚的完整充能/引爆链、重锤下降与珍珠落地衔接、领地保护取消以及退出/死亡/切换模式后的清理；编译和单元测试不能验证这些游戏内行为。


## AI 对话假人（初步实现）

AI 玩家作为无主人的独立游戏角色运行，可与所有玩家自然互动，并能识别管理员身份（OP 或拥有 `mlc.op` 权限，在感知与事件中标记为 `is_admin` / `role=ADMIN`）。AI 决策可在一次模型响应中组合一条聊天、一个主要动作和一个手势；聊天及普通手势不再主动停止移动或采集。`cancel_task` 可停止普通任务，紧急上浮和逃跑不可由该工具取消。攻击其他玩家的模型动作限制为最近攻击过 AI 的目标；`start_survival_task` 支持 `CHOP_WOOD`、`MINE_STONE`、`PLACE_TABLE`、`CRAFT`、`EAT`、`BUILD_SHELTER`。

`set_goal` 可提交最多六步移动或生存动作；每一步完成后重新感知再启动下一步。普通失败会终止计划，紧急战斗或上浮造成的中断最多尝试恢复一次，计划最长保留十分钟。计划是运行时状态，重启后不会自动恢复。

`organize_inventory` 只合并 AI 自己背包中的相同物品，不丢弃或转移物品。采集时会考虑现有物品堆的剩余容量，并在挖掉方块后短时间移动拾取掉落物。简易庇护所在开始前检查材料、区块、边界和实体占位；中断后可在原位置继续放置已记录的剩余部分，已放置方块不会自动回收。

感知快照补充了高度、副手物品、装备与工具耐久、空背包格、空气和火焰状态，并在原有远景射线外扫描附近已加载区块（包含熔炉、水源与农作物）。近距离方块标记是否可见并分配短 ID（开启 `privacy.send-coordinates` 时附带坐标），实际操作仍重新检查。任务完成时记录任务 ID、动作、发起人和结果；预测掉落无法装入背包时暂停采集。

长期记忆使用 AI 名称派生稳定身份，不能同时启动两个同名角色。旧版本按其他名称存储的记忆不会自动归属：管理员可使用 `/aibot migrate <当前AI名称> <旧名称>` 显式复制到尚无社交或其他地标记忆的新角色；旧数据保留，且一个旧名称只能迁移一次。迁移前建议备份数据库。

`privacy.store-chat-in-memory` 默认关闭本地聊天片段存储（开启后会同步写入并供模型读取最近互动片段）；`privacy.send-coordinates` 控制是否把水平坐标、可见方块坐标和地标坐标发送给模型，`privacy.send-social-memory` 控制是否发送社交记忆。开启对话模型时，当前聊天内容仍会发送到配置的服务端点。

`privacy.event-retention-days` 设置本地互动片段的保留天数；默认 0 表示不按时间清理。启用时在模块初始化和配置重载时清理过期片段，不删除社交摘要或地标。

管理员可用 `/aibot forget <当前AI名称> <玩家UUID>` 清除该 AI 对指定玩家的长期社交记录和聊天片段，并清空该 AI 当前的短期文本记忆。新互动仍可能创建新记录；旧名称备份数据不会被该命令删除。

AI 玩家没有主人，生成者退出游戏不会自动移除 AI。默认附近 32 格没有真实玩家持续 300 秒后暂停 AI 决策与当前动作并释放区块加载；有玩家接近、聊天或受到伤害时唤醒并恢复区块加载。`lifecycle.remove-after-seconds` 可设置无人附近后自动移除，设为 0 时关闭。计划有超时，重启后不恢复。

`llm.max-concurrent-requests` 限制模块内同时运行的模型请求，默认 4；`llm.allow-insecure-http` 可在受控内网/本地调试时允许 HTTP 端点；`llm.tool-choice` 默认 `required`（若所用兼容接口不支持可改为 `auto`，并在模型未返回工具调用时将普通文本回复回退为聊天输出）；全局共享每分钟限流与异常熔断状态，状态命令显示全局请求数、当前并发数和失败计数。

`behavior.*` 可配置 AI 默认后台反射行为开关（`auto-eat`、`collect-drops`、`self-defense`、`stay`），这些反射动作会在不销毁长期目标的前提下暂停并在完成后自动恢复当前计划；`multi-agent.*` 控制多个 AI 之间的近距离对话开关、半径、冷却时间（默认 6000ms）与最大连续 AI 互聊轮次上限（默认 3 轮，真人发言后重置）。此外支持在 `plugins/mlc/ai-profiles/<AI名称>.yml` 下为单个 AI 单独覆盖 `persona.style`、`llm.*` 与 `modes.*` 配置（执行 `/aibot reload` 可一并热重载）。

面对符合 PvP 目标条件的真人玩家时，AI 会尝试使用 `ADVANCED + EXPERT` 战斗控制器；该模式使用生存背包，不发放练习装备。非玩家生物继续使用本地战斗逻辑。战斗结束会释放控制器与延迟动作；具体服务器的物品消耗、保护插件与战斗效果仍需实服核验。


启动后编辑插件数据目录中的 `ai-player.yml`，设置 OpenAI 兼容的地址（支持填写 `https://.../v1` 基础地址或完整 `.../chat/completions` 地址）、模型和 `llm.api-key`（也可留空改为在环境变量 `MLC_AI_API_KEY` 中设置密钥），然后执行 `/aibot reload` 或重启服务器生效。AI 玩家的创建与管理已独立为 `/aibot` 指令（需要 `mlc.op` 权限，支持玩家与控制台）：可使用 `/aibot spawn <名称> [玩家 | 世界 x y z]` 生成、`/aibot list` 查看、`/aibot tp <名称>` 传送、`/aibot remove <名称|all>` 移除、`/aibot reload` 热重载、`/aibot status` 查看状态；环境变量变更仍需重启服务器进程。其他模块可通过 `MlcBot.aiPlayers()` 取得运行时服务，在主线程创建、列出或移除 AI 玩家。生成后的游戏内名称直接使用传入名称（不再附加 `_bot` 后缀，也不计入玩家个人 3 个假人上限）。

当前支持附近或点名聊天、多 AI 互聊与防刷屏限流、对话聚合、结构化计划草稿本（`active_plan`）、定期记忆摘要压缩、请求限流与超时熔断。发言通过 Paper 聊天事件和现有聊天格式链处理，模型不能发送命令。模型除可使用基础移动、战斗、建造、手势动作外，还提供高阶技能工具：`craft_goal`（基于 Bukkit 配方树自动递归完成“砍树->木板->工作台->放置->合成/熔炼”全链条并核验数量）、`gather_resource`（按数量持续挖矿/砍树并自动清理挡路树叶与切换矿脉/树木）、`smelt_item`（查找/放置熔炉并装填燃料与收取成品）、`container_action`（箱子/木桶存物或取物）、`sleep_in_bed`（夜晚或雷暴找床/放床睡觉并设置重生点）、`give_item`（走到玩家旁投掷指定数量物品）、`equip_best_gear`（自动穿戴最强装备与副手盾牌/图腾）及 `set_mode`（动态开关反射模式）。寻路器支持开门/栅栏门、底半砖、楼梯与水面游泳，建造庇护所若自身占位会自动让步微调并在建成时尝试插火把。社交互动、摘要与地标使用 SQLite 异步存储在 `ai-player-memory.db`。需要服务端支持 function calling；密钥未配置时不会请求模型。

当前注意事项：假人引擎仍仅适配本项目的 Paper 26.3 和 Java 25；Folia 调度与大型建筑蓝图尚未实现，实服表现与第三方保护插件联动效果请以实际服务器核验为准。
