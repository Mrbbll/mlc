# mlcworld 个人农场

在 mlc-core/src/main/resources/mlcworld.yml 中配置 farm。已有服务器使用插件数据目录中的同名文件。farm.enabled 控制系统启用，farm.require-op-for-menu 默认 true，设为 false 后普通玩家可以使用下表的常规入口。管理命令始终检查 isOp()，非 OP 无对应补全。进入地皮请使用主菜单，visit 只显示引导。

## /farm 子命令

以下各行均省略 /farm 前缀。尖括号表示必填，方括号表示可选。

| 常规命令 | 用途 |
| --- | --- |
| 无参数或 menu | 农场主菜单、创建或进入地皮、百科指南 |
| shop | 当季种子、礼盒、农具、肥料、洒水器与装饰 |
| sell | 出售作物与渔获 |
| upgrade | 拖入或 Shift 点击单件农场锄头、水壶，查看费用后左键确认，关窗归还 |
| quest | 每日委托 |
| stats | 农场统计 |
| craft | 手工作坊，制作果酱、果酒、熏鱼、百花蜜 |
| fish [codex] | 季节鱼图鉴，主手持季节鱼竿潜行右键可直达装配台 |
| fish tackle / fish shop / fish records | 装配钓具、购买钓具、鱼王纪录榜 |
| trust <玩家> | 添加协作者，别名 invite、add |
| untrust <玩家> | 移除协作者，别名 remove、kick |
| members | 成员列表，别名 list |
| privacy <open 或 closed> | 设置访客开放状态，也接受 public、on 或 private、off |
| info | 农场信息 |

| 仅 OP | 用途 |
| --- | --- |
| give <玩家> <hoe 或 can> [档位] | 发放农具，can 也可写 watering_can |
| give <玩家> <seed 或 produce> <作物 ID> [数量] | 发放种子或产物 |
| grow [半径] | 周围作物推进一期，默认 8 格，限制 1 至 64 格 |
| repaste [玩家] | 重新粘贴地皮模板，控制台需指定玩家 |
| preview [季节、all 或 clear] | 预览或清除展示，季节支持 spring、summer、autumn、winter，秋季也可用 fall |
| fish give <鱼 ID> [数量] | 给自己发放鱼 |
| fish gear <类别> <ID> [数量] | 给自己发放钓具，类别为 rod、bobber、hook、bait |

## 农场体力与魔力显示

农场世界的生存、冒险玩家默认有 100 点体力。成功开垦、浇水各扣 2 点，播种、采收各扣 1 点。范围农具一次操作只扣一次。体力不足时无法执行对应动作。最后一次消耗后第 3 秒恢复 5 点，此后每秒恢复 5 点，离线时间也计入恢复。数值和开关见 `mlcworld.yml` 的 `farm.stamina`。

配套 Fabric 客户端通过 `mlc:farm_hud` 自定义字体在生命值上方绘制 10 枚闪电，在饥饿值上方绘制 10 颗蓝晶。体力以半枚为单位向上取整，魔力只显示满格，暂未启用消耗或恢复。未安装配套客户端时，成功消耗体力后会在快捷栏上方显示剩余数值。

## 种植与设施

- crops.yml 定义作物和季节。品质星光肥提高银星、金星概率，催熟加速肥有 50% 概率额外生长一期，保湿锁水肥有 65% 概率保持湿润。铜、金、秘银洒水器分别覆盖 3×3、5×5、7×7，放置时和跨天时浇水。
- 地皮主人或受信任成员可手持装饰右键地面摆放，空手或潜行右键收回。田间稻草人覆盖同世界水平 9×9 格，含四角，忽略高度。每次采收有 15% 概率额外获得一份同品质产物，多个稻草人不叠加。暖光提灯用于装饰。旧风车及石井记录在启动时移入 farm_decorations_archive，原有背包图标保留。
- 农场锄头左键、右键操作相同。普通点击开垦或与作物交互，按住 Shift 点击只铲除目标作物、回收洒水器或还原单格空耕地，持续潜行点击泥土不会重新开垦。
- 洒水器右键放置，仅显示模型。回收时用农场锄头对准模型或脚下的方块，按 Shift + 左键或右键。旧版洒水器对应的压力板会在区块加载时清除。
- seasonal_fish.yml 定义 40 种季节鱼，seasonal_fishing_gear.yml 定义 21 种钓具，涵盖鱼竿、鱼漂、鱼钩和鱼饵。

## 资源包

40 种作物均有独立的三阶段贴图，共 120 张，成熟时 16 种高两格、24 种高一格，其中 39 种为定制绘制，`amber_grape` 保留作者原图。

以 mlc-resource-pack/assets/mlc/ 为根，物品定义 items/<分类>/<ID>.json 引用 models/item/<分类>/<ID>.json，模型再引用 textures/item/<分类>/<ID>.png。分类 crops 包含作物、农具、设施与工坊物品，seasonal_fish 存鱼，seasonal_gear 存钓具。

幼苗使用 16×16 RGBA，文件名后缀为 _stage_0 和 _stage_1。两格高的成熟作物使用 16×32 与父模型 mlc:item/crops/tall_crop_base。装饰和洒水器保留原背包图标，摆放态另加 _placed，每格按 32×32 像素映射立体模型，使用共享图集 textures/item/farm/farm_facilities.png。提灯灯芯的 light_emission 为 15，仅影响模型亮度。装饰经客户端桥接或 PacketEvents 虚拟展示，服务端不生成展示实体。
