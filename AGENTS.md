# MLC 模块开发说明

本文说明当前项目的 Gradle 多模块结构、模块之间的依赖关系、插件加载与初始化流程，以及如何新增功能模块。

个人农场的命令、权限、季节钓鱼与资源包约定见 [农场系统说明](mlc-core/FARM_SYSTEM.md)。

## 1. 项目结构

```text
mlc/
├── build.gradle.kts              # 根项目和所有子项目的公共配置、版本号自增
├── settings.gradle.kts           # Gradle 模块注册
├── version.properties            # 自动递增的插件版本号
├── gradle/libs.versions.toml     # 依赖和插件版本目录
├── mlc-core/                     # 主插件、Bootstrap 引导、总力战、Web API 和核心生存功能
├── mlc-domain/                   # 领地保护功能库
├── mlc-waystone/                 # 传送石碑功能库（含发包光柱）
├── mlc-styte/                    # 聊天格式与聊天特效功能库
├── mlc-bot/                      # 内置 PvP 机器人功能库（当前未在主类启用）
├── mlc-network/                  # 服务端网络模块
├── mlc-common/                   # 双端共享协议
├── mlc-client/                   # 可选 Fabric 客户端
└── target/                       # 服务端和客户端 JAR
```

`settings.gradle.kts` 当前声明了以下模块：

```kotlin
include(":mlc-core")
include(":mlc-domain")
include(":mlc-waystone")
include(":mlc-styte")
include(":mlc-bot")
include(":mlc-network")
include(":mlc-common", ":mlc-client")
```

其中 IntelliJ 显示的 `*.main` 和 `*.test` 是 Gradle 的 source set 对应的 IDE 模块，不是额外的 Gradle 项目。例如：

```text
mlc.mlc-core.main  -> mlc-core/src/main
mlc.mlc-core.test  -> mlc-core/src/test
```

`.idea` 下的 `.iml` 文件由 IDE/Gradle 同步生成，不建议手工维护。

### `mlc-core` 内部主要包划分

- `com.mlc.mlc`：主类 `Mlc`、Paper 引导器 `MlcBootstrap` / `BootStrapTask`、装配入口 `Task` 与命令桥接 `ExecutorCommand`。
- `com.mlc.mlc.mlcmain`：核心生存功能、Vault 经济、商店/功能菜单、自定义物品与配方、魔咒、资源包上传、Xaero 地图同步、内置 HTTP API（`web/`）等。
- `com.mlc.mlc.totalassault`：总力战玩法（活动配置、票券、挑战世界/场地、装备检查、Boss 适配与注册、SQLite 存储、`/ta` 菜单）。
- `com.mlc.mlc.combat`：总力战战斗属性与伤害倍率计算（四类攻击/装甲克制与暴击/暴击抗性）。

## 2. 根项目的公共配置

项目使用 Gradle Wrapper **9.7.1**。根目录的 `build.gradle.kts` 通过 `subprojects { ... }` 给所有子项目统一配置：

- Java 和 `java-library` 插件
- Java **25** toolchain（`JavaLanguageVersion.of(25)`）
- UTF-8 编码、`-Xlint:deprecation` 与 Java **25** 编译目标（`options.release.set(25)`）
- 仅服务端模块使用 Paper API 依赖（`compileOnly("io.papermc.paper:paper-api:26.3.build.+")`）
- Maven 仓库（Maven Central、PaperMC、PlaceholderAPI、JitPack、BlueMap、CodeMC）
- 项目 group（`com.mlc`）与统一版本号

因此普通子模块一般只需要声明自己的额外依赖，不需要重复声明 Java 插件或 Paper API。

> **注意**：根目录 `build.gradle.kts` 在 Gradle **配置阶段**会自动读取并将 `version.properties` 中的补丁版本加 1 后写回。执行任何 Gradle 命令后该文件都会变更，提交代码前请注意检查。

### 使用 Paper 内部 API 的子模块

`mlc-waystone` 与 `mlc-bot` 应用了 `io.papermc.paperweight.userdev`（`2.0.0-beta.24`）并引入 `paperweight.paperDevBundle("26.3.build.+")`：

- `mlc-waystone` 用于发送纯客户端传送石碑光柱数据包。
- `mlc-bot` 用于实现内嵌假人实体与原生着地状态读取。

Paper 开发包仅用于编译期，服务端内部类不会被打包进最终 JAR。

## 3. 当前模块依赖关系

当前实际的项目依赖方向是：

```text
mlc-core
├── implementation(project(":mlc-domain"))
├── implementation(project(":mlc-waystone"))
├── implementation(project(":mlc-styte"))
└── implementation(project(":mlc-bot"))
```

这些依赖定义在 `mlc-core/build.gradle.kts` 中。这意味着：

- `mlc-core` 可以直接使用其他模块的 Java 类。
- `mlc-domain`、`mlc-waystone`、`mlc-styte`、`mlc-bot` 的代码和资源会被合并进 `mlc-core` 的 Shadow JAR。
- 最终服务器只安装一个 `target/mlc-版本.jar`。
- 这些功能模块不是独立的 Paper 插件，没有自己的 `paper-plugin.yml` / `plugin.yml` 和 `JavaPlugin` 主类。

### `implementation` 和 `compileOnly`

`implementation(...)` 的依赖会参与编译，并通常由 Shadow JAR 打包。

`compileOnly(...)` 只在编译时提供，不会被打包，运行时需要由服务器或其他插件提供。

当前项目中主要依赖如下：

| 依赖 | 配置 | 运行时来源 |
|---|---|---|
| Paper API (`26.3.build.+`) | `compileOnly`（根项目统一配置） | Paper 服务端 |
| Paper Dev Bundle (`26.3.build.+`) | `paperweight.paperDevBundle`（`mlc-waystone`、`mlc-bot`） | Paper 服务端（仅编译期） |
| Vault | `compileOnly` | Vault 插件（必需） |
| PlaceholderAPI | `compileOnly` | PlaceholderAPI 插件（必需） |
| FastAsyncWorldEdit | `compileOnly`（`mlc-core`） | FastAsyncWorldEdit 插件（必需，总力战场地使用） |
| BlueMap | `compileOnly`（`mlc-domain`、`mlc-waystone`） | BlueMap 插件（可选） |
| BetterModel | `compileOnly`（`mlc-core`） | BetterModel 插件（可选，总力战 Boss 模型） |
| PacketEvents | `implementation`（`mlc-core`） | 打包进 mlc JAR，并重定位 |
| HikariCP | `implementation`（`mlc-core`）/`compileOnly`（`mlc-domain`） | 打包进 mlc JAR，并重定位 |
| SQLite JDBC | `implementation`（`mlc-core`）/`compileOnly`（`mlc-domain`） | 打包进 mlc JAR（**不可重定位**） |
| Gson | `implementation`（`mlc-core`） | 打包进 mlc JAR |
| Adventure | `implementation`（`mlc-core`、`mlc-waystone`） | 由相关模块与主模块打包 |

Shadow 重定位配置位于 `mlc-core/build.gradle.kts`：

- `com.zaxxer.hikari` -> `com.mlc.lib.hikari`
- `com.github.retrooper.packetevents` -> `com.mlc.lib.packetevents.api`
- `io.github.retrooper.packetevents` -> `com.mlc.lib.packetevents.impl`
- `org.sqlite` 不做重定位，因为其 JNI 原生库无法重定位。

## 4. 插件加载、引导期与运行时初始化

### 4.1 `paper-plugin.yml` 与命令注册

Paper 实际加载的是 `mlc-core/src/main/resources/paper-plugin.yml`（仓库同时保留了旧的 `plugin.yml`，但 Paper 会以 `paper-plugin.yml` 为准）：

```yaml
name: mlc
version: ${version}
main: com.mlc.mlc.Mlc
api-version: '26.3'
bootstrapper: com.mlc.mlc.MlcBootstrap
```

- **依赖声明**：`PlaceholderAPI`、`Vault`、`FastAsyncWorldEdit` 为 `required: true`；`BlueMap`、`BetterModel`、`CraftEngine`、`ProtocolLib`、`Via*` 等为可选依赖。
- **权限声明**：`mlc.op`、`mlc.bot`（均默认 `op`）。
- **命令注册**：Paper 插件不会自动加载 YAML 中声明的 `commands`。新增命令必须在代码中通过 `LifecycleEvents.COMMANDS`（配合 `ExecutorCommand` 或 Brigadier/BasicCommand）或 `plugin.registerCommand(...)` 注册（可参考 `Task.java`、`Mlcwaystone.java`、`Totalassault.java`、`MlcBot.java`）。

### 4.2 Bootstrap 阶段

在 `JavaPlugin` 实例化之前，Paper 会先调用 `com.mlc.mlc.MlcBootstrap.bootstrap(BootstrapContext)` -> `BootStrapTask.run(context)`，用于注册数据驱动内容：

- 快捷操作对话框 `QuickActionDialog`
- 自定义魔咒：`VEINMINE`（连锁挖掘，并加入 `IN_ENCHANTING_TABLE` 与 `TRADEABLE` 标签）、`BRITTLE`（易损）、`FRAGILE`（脆弱，加入 `CURSE` 标签）

### 4.3 `Mlc` 运行时生命周期

- `onLoad()`：构建并加载 `PacketEvents`。
- `onEnable()`：
  1. 初始化 `PacketEvents`、向 Vault 注册 `MlcEconomy`、初始化默认配置/资源文件及 SQLite 经济数据库。
  2. 执行 `Task.task()` 注册核心事件监听器、命令、PlaceholderAPI 扩展、自定义物品/菜单/配方以及大厅世界。
  3. 手动初始化各功能模块与子系统：

```java
com.mlc.mlcdomain.Mlcdomain.init(this);
com.mlc.mlcwaystone.Mlcwaystone.init(this, mlcEconomy);
com.mlc.mlcstyte.MlcStyte.init(this);
Totalassault.init(this);
xaeroMapHook = XaeroMapHook.init(this);
web = MlcWeb.start(this);
```

- `onDisable()`：依次关闭 `Totalassault`、`Task`、`MlcWeb`、`XaeroMapHook`、`Balloon`、`PacketEvents`、已打开菜单、`Mlcwaystone`，并重置配方。

模块中的 Listener、Command、Placeholder、定时任务等注册与清理逻辑应由各自的 `init(...)` / `shutdown()` 入口完成。Gradle 依赖只负责编译和打包，不会自动执行模块代码。

## 5. 新建一个被主插件打包的功能模块

下面以 `mlc-auction` 为例。

### 5.1 创建目录

```text
mlc-auction/
├── build.gradle.kts
└── src/
    └── main/
        ├── java/
        │   └── com/mlc/mlcauction/
        └── resources/
```

如果需要测试，使用标准测试目录：

```text
mlc-auction/src/test/java/
```

不需要在 `settings.gradle.kts` 中单独注册 `test` 模块。

### 5.2 注册 Gradle 模块

在 `settings.gradle.kts` 添加：

```kotlin
include(":mlc-auction")
```

### 5.3 编写模块构建脚本

```kotlin
// mlc-auction/build.gradle.kts

dependencies {
    // 仅编译需要、由服务器提供的插件 API
    compileOnly(libs.vault) {
        exclude("org.bukkit", "bukkit")
    }

    // 如果第三方库需要随 mlc 一起发布，则使用 implementation
    // implementation(libs.someLibrary)
}
```

### 5.4 将模块加入主插件

编辑 `mlc-core/build.gradle.kts`：

```kotlin
dependencies {
    implementation(project(":mlc-domain"))
    implementation(project(":mlc-waystone"))
    implementation(project(":mlc-styte"))
    implementation(project(":mlc-bot"))
    implementation(project(":mlc-auction"))
}
```

这是让主插件能够编译并打包新模块的关键步骤。如果新模块引入了新的第三方服务端依赖，还需同步更新 `mlc-core/src/main/resources/paper-plugin.yml` 的 `dependencies.server`。

### 5.5 添加模块入口

建议每个功能库提供静态的初始化与关闭入口：

```java
package com.mlc.mlcauction;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.java.JavaPlugin;

public final class MlcAuction {

    private MlcAuction() {
    }

    public static void init(JavaPlugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(
                new AuctionListener(),
                plugin
        );
        // 如需注册命令，使用 LifecycleEvents.COMMANDS 或 plugin.registerCommand(...)
        plugin.getLogger().info("mlc-auction loaded");
    }

    public static void shutdown() {
        // 清理定时任务、实体、数据库连接等资源
    }
}
```

然后在 `mlc-core` 的 `Mlc.onEnable()` 与 `Mlc.onDisable()` 中分别调用 `MlcAuction.init(this)` 和 `MlcAuction.shutdown()`。

### 5.6 添加资源文件

模块资源放在：

```text
mlc-auction/src/main/resources/
```

资源会随模块进入最终 JAR。不同模块应避免使用相同的资源路径，以免打包时互相覆盖。

## 6. 独立插件模块与功能库模块的区别

当前项目采用的是“一个主插件 + 多个功能库模块”的模式。

如果新模块需要作为独立 Paper 插件安装，则不能只添加 `implementation(project(...))`。它还需要：

- 独立的 `paper-plugin.yml`（或 `plugin.yml`）
- 自己的 `JavaPlugin` 主类
- 独立的 Shadow/发布配置
- 明确的插件依赖和安装方式

除非确实需要独立安装，否则建议沿用当前项目的功能库模块模式。

## 7. `mlc-bot` 当前状态

`mlc-bot` 已在 `settings.gradle.kts` 中注册，并在 `mlc-core/build.gradle.kts` 中打包进主插件 JAR，`paper-plugin.yml` 中也保留了 `mlc.bot` 权限。

`mlc-core` 的 `Mlc.onEnable()` 和 `Mlc.onDisable()` 当前已调用 `MlcBot.initWithCommands(this)` 与 `MlcBot.shutdown()`，因此运行时已启用 `/mlcbot` 命令（含假人、NPC、PvP 练习机器人与 AI 玩家），仅未调用 `MlcBot.init(this)` 来启用野外废弃营地自动刷怪（`WildCampSpawner`）。

- 如需同时启用野外废弃营地刷怪：将 `Mlc.onEnable()` 中的 `MlcBot.initWithCommands(this)` 改为 `MlcBot.init(this)`。
- 如需彻底移除：删除 `Mlc.onEnable()`/`onDisable()` 调用、`mlc-core/build.gradle.kts` 中的 `implementation(project(":mlc-bot"))` 以及 `settings.gradle.kts` 中的 `include(":mlc-bot")`。

## 8. 构建与测试命令

构建和测试前需要配置 **JDK 25**，并确保 `JAVA_HOME` 指向 JDK 25。

Windows PowerShell：

```powershell
.\gradlew.bat projects
.\gradlew.bat test
.\gradlew.bat :mlc-core:test
.\gradlew.bat :mlc-bot:test
.\gradlew.bat :mlc-core:build
.\gradlew.bat build
```

- 单元测试使用 **JUnit 5 + Mockito**（`mlc-core` 和 `mlc-bot` 均通过 `-javaagent` 加载 Mockito，`mlc-core` 额外配置了 `--enable-native-access=ALL-UNNAMED` 供 SQLite 加载本地库）。
- 完整构建会输出两个独立 JAR。服务端只安装第一个，第二个放入 Fabric 客户端的 mods 目录。共享协议由两端各自打包，保持纯 Java，不依赖 Paper 或 Fabric。

```text
target/mlc-版本.jar
target/mlc-client-版本.jar
```
