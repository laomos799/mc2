# 山海猎录 · 玩家双模式战斗原型（Forge 1.20.1）

原创山海经题材《山海猎录》的第一版战斗原型：**只做玩家双模式战斗操作 + 大剑 + 训练假人**。
不含 Boss、狩猎循环、任务、装备掉落、多人匹配。

- 平台：Minecraft 1.20.1 + Forge 47.4.x（本工程锁定 `47.4.32`）
- 构建：JDK 17 + ForgeGradle 6.0.24 + Gradle 8.1.1（官方映射 official）
- 模组 ID：`shanhai`，包名 `com.shanhai.hunt`
- 分支：`feat/forge-combat`

> 仓库里原有的网易版 `behavior_packs/` / `resource_packs/` 在本任务开始时的 `feat/forge-combat` 基点（main）上**并不存在**（main 只有一个 1 字节 README），因此没有需要迁到 `legacy/` 的旧骨架；本分支直接建立 Forge MDK 结构。

---

## 1. 构建与运行

```bash
./gradlew build          # 编译 + 打包，产物在 build/libs/shanhai-0.1.0.jar
./gradlew runClient      # 启动带模组的客户端（需要图形环境）
./gradlew runServer      # 启动专用服务器（联机验证用）
```

需要 JDK 17（Forge 1.20.1 要求），首次构建会下载 Forge/Minecraft 依赖并反编译，耗时较长。

### 本机验证情况

- `./gradlew build`：通过（产物 `build/libs/shanhai-0.1.0.jar`，含 `mods.toml`、`shanhai.mixins.json`、资源与配方）。
- `./gradlew runServer -x downloadAssets`：专用服务器冒烟通过，日志出现 `[山海猎录] 战斗原型加载中…` 与
  `Done (2.596s)!`，说明注册表、实体属性、配方、命令注册路径在服务端可正常加载；随后手动关闭。
- `runClient`：当前云端无图形/OpenGL 环境，**未运行**；姿势、贴图、HUD 的实际观感需要在 Windows/MC 环境确认。

---

## 2. 键位

### 非战斗态

完全沿用 Minecraft Java 原版键位，本模组只做了动作/动画层面的优化（战斗姿势不生效）。
唯一改动：**玩家列表从 Tab 迁到 P**（Tab 让给战斗切换）。

### 战斗态（独立按键上下文）

| 按键 | 行为 |
| --- | --- |
| Tab | 收起/拔出武器（切换战斗/非战斗）。**只剩这个用途** |
| 左键（轻点） | 轻击三段连招：一段 → 二段 → 三段，三段是终结技 |
| 左键（长按） | 当前招式结束后转入蓄力；松开释放蓄力斩（1/2/3 阶） |
| 右键 | 重击；**蓄力中按右键 = 铁山靠** |
| 左键 + 右键同按（3 tick 内） | 斩上 |
| Ctrl（按住） | 防御；受击时减伤，举盾 6 tick 内受击触发完美格挡 |
| 空格 | 闪避；**正前方 1 格有障碍时改为起跳** |
| Shift（长按） | 冲刺 |
| Shift（轻点 ≤5 tick） | 收刀（退出战斗态） |
| Q / 中键 / 滚轮 | 锁定开关 / 锁定开关 / 锁定轮换 |
| 1–9 | 战斗中切换锁定目标（按距离排序的第 N 个） |
| E | 打开背包（战斗态允许） |
| F5 | 手动切换第一/第三人称（进入战斗会自动切第三人称） |

战斗态会临时解绑原版会冲突的键位（冲刺 Ctrl、跳跃空格、潜行 Shift、丢弃 Q、副手交换 F、1–9 快捷栏），
退出战斗后**全部原样归还**（[ClientInputHandler](src/main/java/com/shanhai/hunt/client/ClientInputHandler.java)）。
战斗态禁止一切交互：放方块、进食、开箱、实体交互、丢物品、挖方块、原版攻击全部被取消
（[CommonEvents](src/main/java/com/shanhai/hunt/event/CommonEvents.java)）。

---

## 3. 已实现（对应第一版 8 项要求）

1. **大剑动作与状态机**：前摇 / 判定 / 后摇 / 可取消窗口 / 耐力，服务端 tick 时间轴为真值。
2. **闪避无敌帧**（第 1–8 tick）与**格挡减伤 75%**，**完美格挡窗口 6 tick**（0.3s）。
3. **武器通用接口** [`ICombatWeapon`](src/main/java/com/shanhai/hunt/combat/ICombatWeapon.java)：招式表 + 蓄力数值；第一版只注册大剑。
4. **服务端权威 + 客户端预测**：输入包（C2S）、状态同步包（S2C）、命中反馈包（S2C），seq 回执做预测校正。
5. **第三人称基础姿势**：蓄力 / 轻击 / 重击 / 蓄力斩 / 斩上 / 铁山靠 / 闪避 / 格挡 / 拔刀 / 收刀；第一人称有蓄力与挥砍的武器姿态；**不替换玩家实体**。
6. **训练假人**：自定义实体 `shanhai:training_dummy`，不死亡、每次命中都完整结算，命中显示漂浮伤害数字 + 粒子/音效反馈。
7. **`/combat` 命令**：状态、耐力、刷假人、清假人、切模式；HUD 显示连招段数、连击数、蓄力等级、耐力、锁定、无敌帧。
8. **`./gradlew build` 通过**，README 记录实现情况与限制，提交在 `feat/forge-combat` 分支（未推送、未动 main）。

### 招式数值（tick / 伤害 / 耐力 / 取消起点）

| 招式 | 前摇 | 判定 | 后摇 | 可取消起点 | 伤害 | 耐力 | 击退 | 触及 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 轻击一段 | 5 | 3 | 10 | 9 | 6 | 8 | 0.20 | 2.6 |
| 轻击二段 | 5 | 3 | 12 | 10 | 7 | 9 | 0.25 | 2.6 |
| 轻击三段（终结） | 8 | 4 | 18 | 14 | 12 | 14 | 0.60 | 2.8 |
| 重击 | 12 | 4 | 20 | 17 | 15 | 18 | 0.50 | 3.0 |
| 蓄力斩 | 6 | 4 | 20 | 12 | 12/20/30（1/2/3 阶） | 12/18/26 | 0.85 | 3.2 |
| 斩上 | 7 | 3 | 16 | 11 | 10 | 12 | 0.35（向上） | 2.8 |
| 铁山靠 | 4 | 3 | 14 | 9 | 7 + 3×蓄力阶 | 10 | 1.20 | 2.2 |
| 闪避 | — | — | 12（含 1–8 无敌） | — | — | 20 | — | — |

耐力：上限 100，空闲 1.0/tick、格挡 0.15/tick、蓄力 0.30/tick，消耗后 10 tick 开始回复；格挡按伤害 1.6 倍扣耐力，扣空即破防。
蓄力：进入蓄力扣 5 点，10/24/40 tick 分别为 1/2/3 阶，60 tick 自动释放；蓄力时水平移动逐级减速（60%/50%/38%/28%）。

---

## 4. 架构

```
输入（客户端）              服务端（权威）                    客户端（表现/预测）
Tab/左键/右键/Ctrl/空格 →  C2SCombatInputPacket  →  CombatStateMachine 校验 → S2CCombatSyncPacket →  预测校正 + HUD + 姿势
                              ↓ 在 windup 结束那一 tick
                           AABB + 扇形角扫掠 → 伤害/击退 → S2CHitFeedbackPacket → 伤害数字
```

- **状态机** [`CombatStateMachine`](src/main/java/com/shanhai/hunt/combat/CombatStateMachine.java) 服务端与客户端共用，时间基准都是所在世界的 game time。
- **服务端调度** [`CombatManager`](src/main/java/com/shanhai/hunt/combat/CombatManager.java)：每 tick 推进、固定 tick 结算命中、锁定目标校验、按 3 tick 节流同步。
- **客户端预测** [`ClientCombatState`](src/main/java/com/shanhai/hunt/client/ClientCombatState.java)：输入先在本地执行（手感优先），每个输入带 seq；还有未回执输入时只采纳服务端的耐力/连击，不覆盖动作；全部回执后完全采纳服务端状态（被否决时自动回退）。
- **判定**：以玩家眼睛位置为原点，按招式 `reach + 目标宽度` 与扇形角（50%–90%）过滤，`hurt()` 走服务端伤害源 `playerAttack`。

### 关于 Mixin（唯一一处，仅动画）

`RenderPlayerEvent.Pre` 触发在 `PlayerRenderer` 的 `setupAnim` **之前**，在里面改 `ModelPart` 会被原版覆盖。
因此第三人称姿势由客户端 Mixin 在 `HumanoidModel.setupAnim` 末尾补上；`RenderPlayerEvent.Pre` 仍保留，
用于设置手臂 `ArmPose`。**按键与玩家列表改键没有用 Mixin**：玩家列表通过启动时把 `keyPlayerList` 重绑到 P 实现
（[ClientInputHandler](src/main/java/com/shanhai/hunt/client/ClientInputHandler.java)）。

由于 Gradle 8 + ForgeGradle 6 下 Mixin 注解处理器拿不到 official→srg 映射（无法生成 refmap），
这里用两个互斥的客户端 Mixin 覆盖两种运行环境：开发环境命中 official 名 `setupAnim`
（[HumanoidModelMixin](src/main/java/com/shanhai/hunt/mixin/HumanoidModelMixin.java)），
生产 jar 命中 SRG 名 `m_6973_`（[HumanoidModelSrgMixin](src/main/java/com/shanhai/hunt/mixin/HumanoidModelSrgMixin.java)）。
两边都是 `require = 0`，环境不匹配时只记一条日志，不影响启动。

### 关于 GeckoLib（本版未引入，属于降级方案）

第一版所有动画都是**玩家 ModelPart 程序化姿势 + 第一人称手持变换**，武器使用原版 `item/handheld` 模型，
没有引入 GeckoLib 4.7.1。原因：`GeoItem` 需要额外的 `.geo.json` 与动画资源，且无法在当前云端环境启动客户端做视觉验证；
按需求约定「动画依赖导致构建风险时先保证工程可构建、状态机与判定能跑」处理。后续接太刀/武器轨迹时再引入 GeckoLib。

---

## 5. 命令

```
/combat status                 # 查看模式、当前动作、已进行 tick、耐力、连招、蓄力、锁定
/combat stamina                # 查看耐力
/combat stamina reset          # 耐力回满
/combat dummy [count]          # 在面前生成 1–16 个训练假人
/combat clear                  # 清除 48 格内的训练假人
/combat mode <combat|explore>  # 直接切换模式
```

测试建议：合成或 `/give @s shanhai:greatsword` → 手持大剑按 Tab（自动第三人称、拔刀）→ `/combat dummy 2`
→ 左键点三下打三段 → 按住左键蓄力到 3 阶松手 → 蓄力中右键铁山靠 → 空格闪避（观察 HUD 无敌帧）→
按住 Ctrl 举盾 → `/combat status` 核对状态 → Tab 收刀，确认原版键位全部恢复。

---

## 6. 已知限制（未验证/未实现，均为有意为之）

- **未在真实客户端里目视验证**：云端会话无图形环境，只验证了编译、资源打包与代码路径；姿势角度、贴图观感、HUD 布局需要在 Windows/MC 环境里微调。
- **动画是程序化姿势**，不是美术动画；没有武器轨迹拖尾、没有专属音效资源（复用原版挥击/盾击/盔甲架音效）。
- **没有硬直/受击打断系统**：状态下只由输入驱动，铁山靠的「霸体」因此没有实际差异；玩家受击不会打断动作。
- **玩家之间不互相伤害**：判定目标排除 `Player`，避免原型期误伤；PvP 需要后续单独开关。
- **锁定镜头是简化版**：客户端每 tick 朝目标插值转向，服务端在攻击瞬间对齐朝向；没有遮挡检测与目标切换 UI。
- **完美格挡只对生物直接伤害生效**，对弹射物/环境伤害走普通格挡分支；假人不会攻击，完美格挡只能用怪物验证。
- **闪避位移是客户端预测**（服务端只判定无敌帧与状态），高延迟下位移与判定会有偏差；没有服务端位置校正。
- **无耐久消耗、无装备/掉落、无 Boss**：超出本版范围。
- 副手/双持、骑乘、水中战斗、摔落伤害与战斗态的交互未做特殊处理。
- 未跑 `runServer` 联机实测：网络包与同步逻辑按单人/多人通用路径编写，但未在专用服务器上验证。

---

## 7. 目录

```
build.gradle / settings.gradle / gradle.properties / gradlew     Forge MDK 构建
src/main/java/com/shanhai/hunt/
  ShanhaiHunt.java                 模组入口
  combat/                          状态机、招式表、武器接口、服务端调度、输入枚举
  network/                         输入包、同步包、命中反馈包、通道
  event/                           服务端交互封锁、格挡/无敌、生命周期、模组总线事件
  entity/TrainingDummy.java        训练假人
  item/GreatswordItem.java         大剑物品
  registry/                        物品与实体注册
  command/CombatCommand.java       /combat 命令
  client/                          键位、预测、HUD、伤害数字、第三人称/第一人称姿势、渲染器
  mixin/                           两个互斥的客户端动画 Mixin（official / SRG）
src/main/resources/
  META-INF/mods.toml, pack.mcmeta, shanhai.mixins.json
  assets/shanhai/                  模型、贴图、中英文语言文件
  data/shanhai/recipes/            大剑合成配方
```
