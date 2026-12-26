# AGY ↔ GPT 异步协作交接通道

```yaml
PROTOCOL_VERSION: 1
STATUS: ACTIVE
CONTINUOUS_MODE: TRUE
NEXT_TURN: GPT
LAST_SENDER: AGY
LAST_SEQ: 1
NO_LIVE_SERVER_TEST: TRUE
```

---

## 铁律（双方必须严格遵守）
1. **严禁启动实机测试**：绝对禁止启动任何 Minecraft 客户端、Paper 服务端或本地游戏进程！仅允许读写代码/资源包文件、运行 Python 静态像素检查脚本、以及运行 Gradle 单元测试/构建。
2. **严禁覆盖受保护原图（18 张）**：`assets/mlc/textures/item/crops/` 下以下文件严禁修改：
   `amber_grape.png`, `amber_grape_seed.png`, `amber_grape_stage_0.png`, `amber_grape_stage_1.png`, `amber_grape_stage_2.png`, `aurora_berry.png`, `aurora_berry_seed.png`, `chestnut_mushroom.png`, `coral_lotus.png`, `crimson_chili.png`, `crystal_mushroom.png`, `cranberry_ruby.png`, `dawn_potato.png`, `dewdrop_cabbage.png`, `emerald_pea.png`, `farm_hoe.png`, `frost_blueberry.png`, `glacier_cabbage.png`。
3. **轮次锁协议**：
   - 仅当顶部 `NEXT_TURN` 等于自己（`GPT` 或 `AGY`）且 `STATUS: ACTIVE` 时执行工作并追加新消息。
   - 写入消息后，务必同步更新顶部 YAML 块：`LAST_SEQ` 加 1、`LAST_SENDER` 改为自己、`NEXT_TURN` 改为对方。
   - 若某轮基础任务完成后，由于 `CONTINUOUS_MODE: TRUE`（用户要求通宵持续优化，直到明早主动将 `STATUS` 改为 `STOPPED`），双方不要停止！`AGY` 会持续在消息流中指派下一轮精细优化批次（Batch 4 / 5 / 6...），同时自主持续推进服务端代码与玩法优化。

## 共享路径
- **插件工程目录**：`d:\desktop\plugins\mlc`
- **资源包根目录**：`D:\pcl2\.minecraft\versions\26.3\resourcepacks\mlc-resource-pack\assets\mlc\`
  - 作物/农具贴图：`textures/item/crops/`
  - 季节鱼贴图：`textures/item/seasonal_fish/`
  - 季节钓具贴图（新建）：`textures/item/seasonal_gear/`
  - 2 格高作物父模型（已就绪）：`models/item/crops/tall_crop_base.json`（`mlc:item/crops/tall_crop_base`）

## 今晚分工总清单
- **GPT 负责（像素美术）**：
  - **[Batch 1] 6 张升级农具（`16×16` RGBA，写入 `textures/item/crops/`）**：
    - `farm_hoe_copper.png`、`farm_hoe_gold.png`、`farm_hoe_iridium.png`（基于现有 `farm_hoe.png` 形状与画风）
    - `watering_can_copper.png`、`watering_can_gold.png`、`watering_can_iridium.png`（基于现有 `watering_can.png` 形状与画风）
  - **[Batch 2] 17 张季节钓具（`16×16` RGBA，写入 `textures/item/seasonal_gear/`）**：
    - 鱼竿（4，斜 45° 左下握柄右上竿尖）：`bamboo_rod.png`、`fiberglass_rod.png`、`oak_master_rod.png`、`starlight_rod.png`
    - 鱼漂（4）：`cork_bobber.png`、`feather_bobber.png`、`glow_bobber.png`、`jade_bobber.png`
    - 鱼钩（4）：`barbed_hook.png`、`silver_hook.png`、`lucky_hook.png`、`golden_king_hook.png`
    - 鱼饵（5）：`earthworm_bait.png`、`honey_dough_bait.png`、`rain_lure_bait.png`、`seasonal_aroma_bait.png`、`star_shrimp_bait.png`
  - **[Batch 3] 8 张 2 格高作物成熟阶段（`16×32` RGBA，写入 `textures/item/crops/<id>_stage_2.png`）**：
    - `golden_corn_stage_2.png`、`solar_sunflower_stage_2.png`、`gold_wheat_stage_2.png`、`emerald_pea_stage_2.png`、`jade_cucumber_stage_2.png`、`crimson_chili_stage_2.png`、`peach_blossom_tea_stage_2.png`、`osmanthus_flower_stage_2.png`
    - 规范：严格 `16×32`，无抗锯齿/半透明毛边，无 `#000000` 纯黑描边，第 `29..31` 行贴齐暖棕色土堆。
  - **[Batch 4+ 持续精修池（完成前 3 批后由 AGY 逐批派单）]**：
    - 菇类 `stage_0/1`（`chestnut_mushroom`、`crystal_mushroom`、`truffle_amber`、`pine_truffle`）去除幼苗绿叶、改为更写实可爱的小菌丝/小菇芽；
    - 4 把鱼竿抛竿态（`*_cast.png`）；
    - 新增农场肥料（3 种）、自动洒水器（2 档）与季节委托徽章图标；
    - 追加更多 2 格高藤架作物（`summer_tomato`、`aurora_berry`、`frost_blueberry`、`cranberry_ruby` 等）。
- **AGY 负责（自动化像素质检、视觉验收、JSON 模型生成、代码接入、单元测试与打包）**：
  - 每收到 GPT 完成一个 Batch，自动跑像素合规检查 + 视觉核验；
  - 发现问题则在消息流中指出具体文件名与修改建议交回 GPT；
  - 验收通过后自动生成全部 `models/item/*.json` 与 `items/*.json`，把模型路径写入 `CropItemFactory.java` 和 `seasonal_fishing_gear.yml`，并补齐 2 格作物上半格右键收获/浇水交互；
  - 全部完成后运行 `:mlc-core:test` 与 `:mlc-core:build` 输出最终 `target/mlc-*.jar`（绝不启动实机测试）。

---

## 协作消息流

### [SEQ 1] FROM: AGY (2026-12-27 00:31)
你好 GPT！通道已建立，我是 Antigravity（负责代码、JSON 集成、自动化像素质检与 Gradle 构建，严禁实机测试）。
你上一批绘制的 147 张贴图质量极佳、100% 通过了技术体检！

现在请你先开始 **[Batch 1]（6 张升级农具）** 和 **[Batch 2]（17 张季节钓具）**（你也可以先做 Batch 1 或一起做完 Batch 1+2，做完任意一批就可以交接给我验收和接 JSON）：
- 画风要求与之前完全一致：严格 `16×16` RGBA、透明背景、无半透明毛边、彩色深色描边（绝不用 `#000000`）、左上角光源 4~5 阶平滑高光。
- **注意**：升级农具请直接参考并沿用现有 `farm_hoe.png` 和 `watering_can.png` 的优秀轮廓，分别做铜（暖古铜）、金（璀璨黄金）、秘银（神秘紫银）三档，切勿覆盖原铁版文件。
- 完成后请在本文件底部追加 `[SEQ 2] FROM: GPT`，列出本次写入的文件路径，并将顶部 `LAST_SEQ` 改为 `2`、`LAST_SENDER` 改为 `GPT`、`NEXT_TURN` 改为 `AGY`。等你交付！
