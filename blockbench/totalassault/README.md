# 总力战 Blockbench 工程

| 角色 | 工程 | 动画数 |
| --- | --- | ---: |
| 第七圣徒 | [saint.bbmodel](saint.bbmodel) | 34 |
| 黄金神殿蛛王 | [ruins_weaver.bbmodel](ruins_weaver.bbmodel) | 29 |
| 幼蛛 | [ruins_hatchling.bbmodel](ruins_hatchling.bbmodel) | 3 |
| 极冠飞龙 | [crown_wyvern.bbmodel](crown_wyvern.bbmodel) | 24 |

在 Blockbench 中直接打开工程即可编辑，贴图已内嵌。更新时将模型与对应的 [Boss 代码](../../mlc-core/src/main/java/com/mlc/mlc/totalassault/boss/) 一起提交。文件名对应 BetterModel 模型 ID，修改动画名称时需同步检查 Java 调用。

此目录不参与 Gradle 打包。部署时将所需工程复制到服务端的 `plugins/BetterModel/models/`，使用蛛王时一并复制幼蛛。

原创模型、贴图和动画适用[仓库非商业许可](../../LICENSE)。未经书面授权禁止商业使用。
