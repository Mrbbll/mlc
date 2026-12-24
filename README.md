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

在 Minecraft 26.3 客户端安装 Fabric Loader 0.20.1，将 Fabric API 0.170.0+26.3 和 `target/mlc-client-版本号.jar` 一起放入客户端的 `mods/`。服务端只安装 `mlc-版本号.jar`，请勿将整个 target 目录复制到 plugins。

客户端注册 `mlc:hello` 后，服务端发送一个字节的协议版本。版本一致时客户端回复相同的字节并显示连接提示，服务端收到回复后记录日志。未安装 Mod 或协议不匹配时保留原有玩法。服务端可通过 `Mlc.clientHandshake()` 实例方法取得握手服务，调用 `isConnected(player)` 查询当前连接状态。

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

## 许可

MLC 项目许可为 GPL-3.0。`mlc-bot` 中的 Citizens 衍生部分遵循 OSL-3.0，相关许可证随 JAR 一同发布。
