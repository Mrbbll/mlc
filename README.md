# MLC

MLC 是面向 Paper **26.3** 的 Minecraft 综合插件，使用 **Java 25** 构建。项目采用“一个主插件 + 多个功能库模块”的结构，服务器只需安装最终生成的一个 JAR。

## 功能

- **经济与商店**：内置 SQLite Vault 经济实现，提供纸币/钱袋合成配方、建筑商店（`/shop`）、回购商店、钱包菜单、怪物掉钱与每日签到（`/signin`）。
- **领地保护（`mlc-domain`）**：领地创建、权限 Flags、环境与实体保护、PlaceholderAPI 占位符以及 BlueMap 领地标记。
- **传送石碑（`mlc-waystone`）**：基于磁石与信标结构的传送点管理、GUI 传送、纯客户端发包光柱以及 BlueMap 地图标记。
- **总力战与战斗属性**：按活动期开放的限时 Boss 挑战玩法（`/ta` 菜单、每日 3 张挑战票、独立挑战场地、装备黑名单与跨出战禁用、多难度与 SQLite 成绩持久化、四类攻击/装甲克制与暴击倍率、管理员 `/ta give` 赠票，并配套 HTTP 成绩与排行榜接口）。
- **聊天格式（`mlc-styte`）**：通过 Vault Chat 与 MiniMessage 格式化聊天消息并支持聊天特效，配合 `/item` 展示手持物品。
- **玩家传送与便利工具**：支持 `/tpa`、`/tpahere`、`/tpaccept`、`/back`、`/rtp`、`/home`、`/sethome`、功能菜单（`/menu`）、配方查询（`/recipe`）、玩家邮件（`/mail`）、便携背包与染色、抽奖箱、气球、右键收获、钓鱼特效、生物搬运、伤害跳字、MOTD、睡眠投票与快捷操作对话框。
- **自定义魔咒与附魔机制**：在 Paper Bootstrap 阶段注入「连锁挖掘」及升级玩法负面魔咒「易损」「脆弱」，包含附魔升级界面、铁砧消耗与村民交易调整。
- **地图与资源包集成**：内置 Xaero Minimap / World Map 玩家追踪同步（检测到独立 `XaeroTracker` 时自动跳过）以及 MCPacks 自动压缩上传与资源包分发（`/respack`）。
- **内置 HTTP 排行榜 API**：提供在线时长榜、经济榜以及总力战历史成绩与排行榜 JSON 接口。
- **PvP 机器人（`mlc-bot`，当前未启用）**：内置无需 Citizens/PracticeBot 的练习机器人模块（近战、CPVP、锚、重锤、高级模式、练习靶与野外废弃营地生成），当前随 JAR 打包但未在主类 `Mlc.onEnable()` 中启用。模块详情见 [mlc-bot README](mlc-bot/README.md)。

## 可选的 Java 版客户端

在 Minecraft 26.3 客户端安装 Fabric Loader 0.20.1，将 适用于 26.3 的 Fabric API（最低 0.168.0）和 `target/mlc-client-版本号.jar` 一起放入客户端的 `mods/`。服务端只安装 `mlc-版本号.jar`，请勿将整个 target 目录复制到 plugins。

双端使用 `mlc:bridge`。客户端在进服且服务器公布通道后发送一次 Hello，服务端回复 Ack。旧版单字节握手不再使用，请同时更新插件和 Mod。未安装 Mod 的玩家仍可正常游玩。

### 俯视跟随与鼠标瞄准

按 **F7** 开关俯视。镜头默认以玩家身体中心为基准逐帧跟随。鼠标光标自由移动，玩家朝向光标下的可选实体或方块。方块射线最长 256 格，使用方块的选取形状，忽略液体和当前临时隐藏的遮挡方块。指向低处时玩家平视，指向高处时可以仰视，鼠标射线仍按实际位置选取目标。指向正上方或脚下极近处时保持水平朝向。未命中、骑乘、打开菜单或窗口失焦时暂停调整朝向。瞄准不会扩大原版交互距离。退出后恢复鼠标控制与进入瞄准前的俯仰角，保留最后的水平朝向。

鼠标指向方块时显示高对比度线框。左键攻击实体，按住左键持续挖掘，右键与实体或方块交互，也可以向命中的方块面放置物品。线框仅预览目标，实际操作受玩家交互距离、遮挡和服务端规则限制。

按住 **鼠标中键** 即可临时调整镜头。滚轮向上拉近、向下拉远，右键拖动绕轴心旋转，左键拖动在水平面平移镜头和轴心。松开中键恢复瞄准，直接按 End 保存或按 Home 复位。调整期间暂停攻击和使用，滚轮不切换快捷栏。可在按键绑定中修改「按住调整镜头」。原版中键选取物品在正常视角保持可用。

在单人世界或任意服务器可用本地调试命令。服务端控制需完成握手，执行者需有 `mlc.op` 权限。

```text
/mlccam fixed ~ ~ ~ 60 0 22 35 400
/mlccam status
/mlccam normal 350
/mlc cam fixed Steve ~ ~ ~ 60 0 22 35 400
/mlc cam normal Steve 350
```

将 Steve 换成在线玩家名。为兼容原有协议，fixed 命令保留三个坐标参数，可填 `~ ~ ~`。跟随模式忽略固定坐标，始终使用玩家位置加构图偏移。后五项可从右向左省略，依次为俯角、偏航角、距离、视野角、过渡毫秒数，示例采用默认值。使用 `/mlccam normal 0` 立即恢复。握手成功时 status 显示 ACCEPTED。切维度、死亡或退服会复位镜头。

### 屏幕方向移动与镜头调整

俯视时，W、A、S、D 分别指向屏幕上、左、下、右，使用当前渲染镜头的水平角。斜向、潜行、使用物品时保留原版输入幅度。切回正常视角后恢复原版操作，骑乘时保留载具操作。

可在「选项 → 控制 → 按键绑定 → MLC 俯视镜头」修改默认键位。

| 按键 | 功能 |
|---|---|
| F7 | 开关俯视跟随 |
| 按住鼠标中键 | 滚轮缩放、右键旋转、左键平移 |
| Home | 恢复本次指令给定的镜头 |
| End | 保存相对偏移，供下次进入时使用 |

首次进入俯视时自动创建客户端游戏实例目录下的 `config/mlc-camera.json`。从正常模式进入俯视时重新读取。俯视中再次执行 fixed 指令直接采用新参数。位置偏移 `offsetX/Y/Z` 使用世界坐标轴，旋转偏移 `yawOffset/pitchOffset`、距离偏移 `distanceOffset` 和视野偏移 `fovOffset` 叠加在指令参数上。保存后换场地仍以玩家为基准。依次按 Home、End 可清除已保存的偏移。

旧版按键速度字段会被忽略，下次保存时移除。配置无效时使用默认值并提示。未按 End 的临时调整不会写入配置。

### 俯视遮挡处理

俯视时，客户端合并两个隐藏区域。头顶区域以玩家所在格为中心，默认在 X、Z 方向各延伸 2 格，从头顶上方的第一整层方块一直到世界高度上限，共 5×5 格。即使其中的方块没有直接挡住镜头，也会隐藏。

视线区域是从玩家上半身向镜头展开的圆锥，默认完整开角 45°，即中轴两侧各 22.5°，在镜头处截止。以方块中心是否落在锥内判断。顶面不超过脚底上方 1 格的低矮物体保持可见。移动、转动镜头或退出俯视时，受影响区块会刷新。

在客户端 `config/mlc-camera.json` 中设置 `overheadRadius`（整数 0～8，默认 2，0 表示只隐藏正上方一列）和 `occlusionConeAngle`（5～90 度，默认 45）。旧版 `occlusionWidth` 不再生效。缺少新字段时使用默认值，按 End 保存可写入新字段。按 F7 退出再进入即可重新读取配置。

玩家和镜头静止时跳过重复扫描。地形渲染使用当前几何范围判断新方块，不缓存旧世界的方块内容。连续移动时每 100 毫秒最多提交一批变化，小于 0.125 格的微动稳定 75 毫秒后处理。相邻刷新请求合并为连续区块段范围，退出俯视时立即提交恢复请求。

镜头距离保留 4 格下限，取消 80 格上限及原先 160 格的遮挡检测截止距离。只检查实际加载的区块。远景显示仍取决于游戏视距，光标射线仍为 256 格。使用服务端指令设置超过 80 格的距离时，服务端插件和客户端都需要更新。

仅改变客户端渲染和光标选取，不改动世界方块、碰撞或光照数据。玩家到目标之间的交互距离和遮挡检查照常生效。镜头保留原版透视投影，原版和 Sodium 使用各自的区块渲染适配。测试光影时请检查角色阴影、屋顶边缘和远景地形。

## 运行依赖

| 依赖 | 是否必需 | 用途 |
| --- | --- | --- |
| Paper 26.3 | 必需 | Minecraft 服务端 |
| Java 25 | 必需 | 运行服务端及构建项目 |
| Vault | 必需 | 经济和聊天服务接口 |
| PlaceholderAPI | 必需 | 占位符功能与在线时长统计采集 |
| FastAsyncWorldEdit | 必需 | 总力战挑战场地原理图加载与复制 |
| BlueMap | 可选 | 领地和传送点地图标记 |
| BetterModel | 可选 | 总力战自定义 Boss 模型渲染 |

PacketEvents、HikariCP、SQLite JDBC、Gson 和 Adventure 依赖会随 MLC 一起打包。安装服务器插件时不需要单独安装这些库。

## 项目结构

```text
mlc/
├── build.gradle.kts           # 公共构建配置、版本号自增和统一依赖
├── settings.gradle.kts        # Gradle 项目注册
├── version.properties         # 插件版本号
├── gradle/libs.versions.toml  # 依赖版本目录
├── mlc-core/                  # 主插件、Bootstrap 引导、总力战、Web API 和核心功能
├── mlc-domain/                # 领地功能库
├── mlc-waystone/              # 传送石碑功能库
├── mlc-styte/                 # 聊天格式功能库
├── mlc-bot/                   # 内置 PvP 机器人功能库（当前未在主类启用）
├── mlc-network/               # 服务端网络模块
├── mlc-common/                # 双端共享协议，纯 Java
├── mlc-client/                # 可选 Fabric 客户端
└── target/                    # 服务端插件和客户端 Mod
```

`mlc-domain`、`mlc-waystone`、`mlc-styte` 和 `mlc-bot` 都作为功能库打包进 `mlc-core` 的 Shadow JAR，由主插件按需在启动时初始化，不是需要分别安装的独立 Paper 插件。详细模块开发说明见 [AGENTS.md](AGENTS.md)。

## 构建与测试

先安装并配置 JDK 25，然后在 Windows PowerShell 中运行：

```powershell
.\gradlew.bat projects
.\gradlew.bat test
.\gradlew.bat :mlc-core:build
.\gradlew.bat :mlc-client:build
.\gradlew.bat build
```

在根目录执行 `.\gradlew.bat build` 会同时生成同版本的服务端和客户端 JAR。根构建脚本会在 Gradle 配置时递增 `version.properties` 中的补丁版本，因此运行 Gradle 命令后该文件会发生变化。

## 安装

将 `target/mlc-版本号.jar` 放入 Paper 26.3 服务端的 `plugins/` 目录，并确保已安装 **Vault**、**PlaceholderAPI** 和 **FastAsyncWorldEdit**。**BlueMap** 与 **BetterModel** 为可选依赖，未安装时对应的可选集成不会启用。

## HTTP API

MLC 内置只读 HTTP API，默认监听 `127.0.0.1:8090`。可在 `plugins/mlc/config.yml` 的 `web` 下设置 `enabled`、`bind-address` 和 `port`，修改后重启生效。穿透客户端与服务端同机时，可将公网 TCP 端口映射到 `127.0.0.1:8090`。所有接口仅支持 `GET`，其他 HTTP 方法返回 `405 METHOD_NOT_ALLOWED`，错误响应统一包含 `error.code` 和 `error.message`。

### 在线时长排行榜 API

1. 在游戏内执行 `/papi ecloud download Statistic` 和 `/papi reload`，再用 `/papi parse me %statistic_seconds_played%` 确认变量返回累计秒数。
2. 本地可用以下命令检查接口（网站通过同源入口转发 API 时，浏览器可使用相对路径调用）：

```powershell
curl.exe -i "http://127.0.0.1:8090/api/v1/leaderboard/playtime?limit=10&period=all"
```

- `limit` 默认 `100`、范围 `1–500`；`period` 默认 `all` 且仅接受 `all`。无效条数返回 `400 INVALID_LIMIT`，不支持的周期返回 `400 UNSUPPORTED_PERIOD`。
- 成功响应包含快照时间 `updatedAt`、全量有效玩家数 `totalPlayers` 和截断后的 `players`（每项含 `uuid`、`name` 与整数 `seconds`），并带最长 5 分钟的 HTTP 缓存头（`Cache-Control: public, max-age=300`）。
- MLC 约每分钟分批读取在线和离线玩家的 PAPI 累计秒数，按时长降序、同秒按名称升序生成快照。首次采集完成前或 Statistic 扩展不可用时返回 `500 INTERNAL_ERROR`。时长口径与存盘由 Statistic 扩展底层的 Minecraft 统计决定，包含挂机时间。

### 经济排行榜 API

`GET /api/v1/leaderboard/economy?limit=10` 与在线时长榜使用同一端口、查询参数和错误格式，按当前账户余额降序、同余额按名称升序排列，约每分钟从 MLC 自身的经济数据库刷新一次，已存档的离线账户也参与排名。

```json
{
  "updatedAt": "2026-11-22T10:00:00Z",
  "totalPlayers": 42,
  "players": [
    {"uuid": "8667ba71-b85a-4004-af54-457a9734eed7", "name": "Steve", "balance": 1250.75}
  ]
}
```

`balance` 是 JSON 数字，表示账户当前余额；`totalPlayers` 是有效账户总数，不受 `limit` 影响；无存档名称时 `name` 返回 UUID。经济榜直接读取数据库，独立于 PAPI Statistic 扩展。

### 总力战成绩与排行榜 API

- **历史成绩分页查询**：`GET /api/v1/totalassault/scores`
  - 可选查询参数：`player`（玩家 UUID）、`activity`（活动 ID，长度不超过 128）、`limit`（默认 `20`，范围 `1–100`）、`offset`（默认 `0`，不小于 0）。
  - 返回 `updatedAt`、`totalPlayers`（匹配总记录数）与 `players`（成绩条目数组），响应头为 `Cache-Control: no-store`。参数无效返回 `400 INVALID_PARAMETERS`，总力战数据不可用返回 `503 UNAVAILABLE`。
- **总力战排行榜**：`GET /api/v1/totalassault/leaderboard`
  - 返回 `updatedAt`、`currentActivityId`、`activities`（活动列表）以及 `players`（各活动玩家最佳成绩，包含分数、难度、战斗用时与每次出战的装备快照详情），响应头为 `Cache-Control: no-store`。数据不可用时返回 `503 UNAVAILABLE`。

## Xaero 地图玩家追踪

可在 `plugins/mlc/config.yml` 的 `xaero-map` 下配置 `enabled`、`only-sync-same-world`、`sync-interval-ticks` 与 `send-level-id`，修改后重启生效。如果服务器已安装独立的 `XaeroTracker` 插件，MLC 会自动跳过内置追踪。

## 资源包托管

将资源包文件放在服务器的 `plugins/respack/` 目录中，确保 `pack.mcmeta` 和 `assets/` 直接位于该目录下。插件启动时会异步压缩并上传到 MCPacks，成功后自动发送给在线玩家，之后加入的玩家也会收到资源包。资源包沿用强制接受设置。

管理员可以执行 `/respack` 重新压缩、上传并向在线玩家分发；`/mlcreload` 也会触发上传。这两个命令需要 `mlc.op` 权限（默认 OP）。上传失败时保留上一次成功的资源包信息，缓存在 `plugins/mlc/resource-pack-cache.yml`。首次上传前没有缓存时，上传完成后才会发送资源包。

MCPacks 要求 ZIP 根目录包含有效的 `pack.mcmeta`，且不能包含可执行文件；服务的上传上限为 250 MiB。旧配置项 `resourcepack` 不再使用。

## Blockbench 模型

[总力战模型目录](blockbench/totalassault/) 收录第七圣徒、黄金神殿蛛王、幼蛛和极冠飞龙的可编辑工程。模型随代码进行版本管理，独立于插件 JAR。

## 许可

**未经书面授权，禁止商业使用。** 本版本中有权按此条款授权的 MLC 原创内容适用 [MLC 非商业使用许可协议](LICENSE)，包括代码和 Blockbench 模型。允许非商业使用、修改和免费分发，分发时须保留署名、来源和许可，并标注修改。

历史版本曾附带[木兰宽松许可证第 2 版](LICENSES/MulanPSL-2.0.txt)，旧 README 另有 GPL-3.0 声明。新协议不撤销已有授权。第三方内容遵循各自许可，包括 mlc-bot 的 [Citizens 衍生部分](mlc-bot/src/main/resources/META-INF/mlc-bot/CITIZENS-LICENSE.txt) 和 [Baritone 相关部分](mlc-bot/src/main/resources/META-INF/mlc-bot/BARITONE-NOTICE.txt)。
