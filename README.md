# 山海猎录 · 玩家双模式战斗原型（Forge 1.20.1）· 第二版

原创山海经题材《山海猎录》的战斗动作原型：**只做玩家双模式战斗 + 大剑 + 训练假人**。
不含 Boss、狩猎循环、任务、装备掉落、多人匹配。

- 平台：Minecraft 1.20.1 + Forge 47.4.x（本工程锁定 `47.4.32`）
- 构建：JDK 17 + ForgeGradle 6.0.24 + Gradle 8.1.1（官方映射 official）
- 模组 ID：`shanhai`，包名 `com.shanhai.hunt`
- 版本：`0.2.2`，分支 `feat/forge-combat`（未推送、未动 main）

第二版针对第一版的六条反馈逐条重做：**大剑模型、肩撞与连段、闪避朝向、战斗武器栏、蓄力定身、打击感**。
第一版已有的双模式、玩家列表迁 P、战斗禁交互、默认第三人称、F5 手动切、收刀恢复视角全部保留。

0.2.1 修掉 0.2.0 的两个阻塞问题（大剑紫黑、背包没有武器槽），见第 0 节；
0.2.2 按实测反馈重做操作层：删轻击、右键旋转劈、蓄力状态机重写、模型 3.2 格、火光，见第 0.4 节。

> 仓库里原有的网易版 `behavior_packs/` / `resource_packs/` 在本分支基点上不存在，因此没有 `legacy/` 旧骨架；
> 本分支是纯 Forge MDK 结构。

---

## 0. 0.2.1 修了什么（实测用户反馈的两个阻塞问题）

### 0.1 大剑显示为紫黑 missing model

**根因不是贴图，是模型 JSON 越界。** 原版 `BlockElement.Deserializer` 把每个立方体的
`from` / `to` 限定在 **-16..32**，0.2.0 的剑尖写成了：

```json
{ "from": [1.6, 24.0, 0.4], "to": [2.0, 32.5, 0.8] }
```

`to.y = 32.5` 超上限，原版解析直接抛
`JsonParseException: 'to' specifier exceeds the allowed boundaries: (2.0, 32.5, 0.8)`，
整个模型作废 → 物品栏和手持都退化成紫黑 missing model。用原版
`BlockModel.fromString()` 离线复现并验证，改成 `32.0` 后：

```
OK elements=6
guiLight=FRONT
textures={ blade=shanhai:item/greatsword_blade, particle=shanhai:item/greatsword_blade,
           dark=shanhai:item/greatsword_dark, grip=shanhai:item/greatsword_grip }
```

**模型与贴图路径对照（全部在 jar 内，namespace 均为 `shanhai`）：**

| 用途 | 资源路径（jar 内） | 模型里的引用键 |
| --- | --- | --- |
| 模型 | `assets/shanhai/models/item/greatsword.json` | 物品 `shanhai:greatsword` 自动对应 |
| 刃部（刃面 + 剑尖 + 粒子） | `assets/shanhai/textures/item/greatsword_blade.png` | `#blade`、`particle` |
| 暗部（护手 / 柄头） | `assets/shanhai/textures/item/greatsword_dark.png` | `#dark` |
| 握柄 | `assets/shanhai/textures/item/greatsword_grip.png` | `#grip` |

`textures` 块里四个键（`particle`、`blade`、`dark`、`grip`）全部指向上表 3 张 PNG，
namespace 一律 `shanhai`、路径一律 `item/`，与 jar 内实际路径逐一对上（`unzip -l` 已核）。
**没有**单独的 `greatsword.png`，也没有任何代码按文件名硬编码贴图路径。

模型**不挂 `minecraft:item/handheld` 父模型**（挂上后 `item/generated` 的生成器会接管，
3D 元素整把渲染不出来，0.2.1 实测过）。`display` 四套在模型里显式写：
`thirdperson_righthand` 旋转 `[0,-90,-45]`、缩放 `0.5`（剑尖朝上、握柄落在手上），
`firstperson_righthand` 缩放 `0.42`，`gui` 缩放 `0.38` 并把图标上移 1 格居中。

> 排查顺序建议：如果以后又出现紫黑，先把 `parent` 临时换成 `minecraft:item/generated`、
> `textures.layer0` 指向单张贴图，能显示就说明是 3D 模型 JSON 的问题，不能显示才是贴图/路径问题。
> 0.2.1 没有保留这个 fallback，因为根因已经定位在 JSON 越界。

### 0.2 背包看不到战斗武器槽

**根因是 Mixin 从未被 Forge 加载。** 0.2.0 只在 `mods.toml` 里写了 `[[mixins]]`，但本环境
Forge 的 `MixinPlatformAgentMinecraftForge` 会走 jar manifest 里的 `MixinConfigs` 条目；
日志里对应报错是 `MixinPlatformAgentMinecraftForge rejected container SecureJarResource(shanhai)`。
Mixin 没织入 → `InventoryMenu` 构造时没有加槽 → 客户端 `InventoryScreen` 自然什么都不画。

修复内容：

- `build.gradle` 引入 **MixinGradle 0.7.38**（`buildscript` classpath + `apply plugin: 'org.spongepowered.mixin'`）
  与 `annotationProcessor 'org.spongepowered:mixin:0.8.5:processor'`；
- `mixin { add sourceSets.main, 'shanhai.refmap.json'; config 'shanhai.mixins.json' }` 生成 refmap；
- `jar` 的 `META-INF/MANIFEST.MF` 加 `MixinConfigs: shanhai.mixins.json`；
- `shanhai.mixins.json` 补 `"refmap": "shanhai.refmap.json"`，`mixin` 列表只剩两个官方名 Mixin
  （`InventoryMenuMixin`、`HumanoidModelMixin`），删掉了 0.2.0 手写 SRG 名（`m_38853_` 等）的错误版本；
- 启动自检从 `commonSetup` 的 `Class.forName` 挪到 `ServerStartedEvent`，避免
  `NoClassDefFoundError: ...InventoryMenuMixin is invalid`。

0.2.1 在 `runServer` 实测日志中确认：

```
[山海猎录] 战斗原型加载中…
[山海猎录] 战斗武器槽 Mixin 已生效，槽位下标 46
Done (3.004s)!
```

两个 Mixin 分工：

| Mixin | 目标 | 作用 | 端 |
| --- | --- | --- | --- |
| `InventoryMenuMixin` | `InventoryMenu` | 构造末尾加战斗武器槽（下标 46），并接管 Shift 点击转移 | 双端（同一份 common Mixin） |
| `HumanoidModelMixin` | `HumanoidModel` | `setupAnim` 末尾套战斗姿势 | 仅客户端 |

**槽位坐标**：`CombatSlotLayout.SLOT_X = 77`、`SLOT_Y = 44`、`SLOT_INDEX = 46`。
这是相对背包 GUI 左上角的坐标，位于角色预览右侧、副手槽上方，不在 JEI 面板区域（JEI 默认贴 GUI 右侧外沿）。
空槽底框由 `ContainerScreenEvent.Render.Background` 在 `ClientEvents` 里绘制，保证无 JEI 时也可见。

### 0.3 无 JEI 环境的验证步骤

1. 只装 `shanhai-0.2.1.jar`（不要放 JEI），进单人世界。
2. 按 `E` 打开背包，看角色预览右侧、副手槽上方是否有一个带边框的空槽。
3. 把大剑从快捷栏**拖进**该槽，再拿出来，确认能正常存取。
4. 再把大剑放进该槽，`Shift` + 点击快捷栏里的大剑，确认能直接转移进该槽。
5. 关背包，按 `Tab`：应能进入战斗态，武器在手上、背包 HUD 左侧有武器槽图标。
6. 按 `Tab` 收刀：手上武器消失、背后出现背挂模型、HUD 槽恢复为空。
7. 再开背包，确认武器已回到战斗武器槽。

---

## 0.4 0.2.2 改了什么（操作层重做）

### 0.4.1 左键只剩蓄力斩，轻击整套删除

- `ActionType` 删掉 `LIGHT_1/2/3` 与 `UP_SLASH`，现在只有：拔刀 / 收刀 / **旋转劈** / 蓄力斩 / 肩撞 / 蓄力 / 闪避 / 防御。
- 左键：**按下开始蓄力，松手释放**；没有独立轻击状态，也没有「轻1→轻2→轻3」「轻接重击」。
- 0 阶（<16 tick）照样释放，按 0 阶伤害（9）结算，不掉回轻击连段。
- 输入缓冲只保留旋转劈 / 蓄力 / 肩撞 / 闪避四种，删除轻击分支。

### 0.4.2 蓄力状态机重写（单一 CHARGE + 显式转移）

`CombatStateMachine` 里蓄力只有一条路径，全是显式方法，没有隐式布尔组合：

| 方法 | 行为 |
| --- | --- |
| `startCharge(now)` | 进入蓄力；重复调用幂等，不重置计时 |
| `holdCharge(now)` | 每 tick 推进等级；满 `CHARGE_MAX=60` 自动过蓄 |
| `releaseCharge(now)` | 松手释放；`chargeHeld` 归零后重复调用无效 |
| `tackleCancel(now)` | 蓄力中右键 → 肩撞，清空蓄力层、保留「撞后接蓄力」 |
| `overcharge(now)` | 过蓄自动放，标记 `overcharged`，按 3 阶结算 |
| `cancelCharge(now, reason)` | Tab / 开背包 / 死亡 / 切物品 / 无武器 / 客户端兜底 |

- 蓄力中按 WASD **不取消蓄力**：客户端每 tick 清零移动输入，服务端每 tick 清零水平动量并锁位置；相机可转，身体/头锁在 `chargeYaw`。
- 边界都覆盖：重复 start/release、右键肩撞、Tab、E（开界面即发 `CHARGE_CANCEL`）、丢弃/切物品导致主手为空、受伤（不打断，无霸体）、死亡（`clone`/`ensureStowed` 清蓄力）。
- 客户端与服务端不一致时以服务端为准：`S2CCombatSyncPacket` 覆盖 action/actionStart/chargeStart/chargeLevel/stamina/facing/move，客户端在无待确认输入时整体采纳，并把 `chargeHeld` 同步成 `action == CHARGE`。
- 调试：`/combat charge` 输出 `action / held / tick / level / over / last transition / reject`；HUD 左上角也显示最近一次转移原因。
- 单测：[`ChargeStateMachineTest`](src/test/java/com/shanhai/hunt/combat/ChargeStateMachineTest.java) 10 条，覆盖按住不松、移动不打断、松手释放、重复释放、肩撞取消、体力不足不能肩撞、过蓄自动放、模式切换取消、重复 start 幂等、后摇锁输入。

### 0.4.3 右键 = 旋转劈（360°），蓄力中右键仍是肩撞

- 新增 `ActionType.SPIN_SLASH`：前摇 10 / 判定 4 / 后摇 16 tick，`arcDegrees = 360`，命中全周，不耗耐力。
- 蓄力斩 130°、肩撞 90° 保持不动，保证不同招式的覆盖差异。
- 姿势：身体绕 Y 轴转满一圈（`PlayerPoseHandler`），第一人称也按同一时间轴摆臂。

### 0.4.4 耐力规则

| 行为 | 体力 |
| --- | --- |
| 闪避 | **18**（`DODGE_STAMINA`） |
| 肩撞 | **20**（`TACKLE_STAMINA`，不足时不能触发并弹「体力不足」） |
| 蓄力 / 蓄力斩 / 旋转劈 / 格挡 | **0** |

体力条从屏幕正下方移到**左上角**（战斗态才显示），只表示闪避与肩撞资源；`/combat status` 里也能看。

### 0.4.5 持剑移动与后摇

- 拔剑后移动速度 **-45%**（`COMBAT_MOVE_SLOW`，约 0.55 倍），由服务端 `MOVEMENT_SPEED` 临时 modifier 实现，收刀/死亡/切模式时移除，恢复原版速度。
- 战斗态**不能冲刺**：长按 Shift 不再冲刺，Shift 只保留「轻点 ≤5 tick 收刀」。
- 攻击 / 旋转劈 / 肩撞 / 闪避进行中（含后摇）：移动输入 ×0.25（`RECOVERY_MOVE_SCALE`），攻击输入被状态机拒绝，只能缓冲到动作结束。
- 招式 `cancelFrom` 全部改成 >= 总时长，即**后摇结束才恢复**，不再有中途取消窗口。

### 0.4.6 大剑更大、握把落在手心、蓄力发光

- 模型重做：6 个立方体，`y=-5..32`（37 单位），**第三人称 `scale 1.5` → 约 3.2 格**，宽度 13 单位；`reach()` 改为 **4.0 格**，蓄力斩扇形 130°、肩撞 90°、旋转劈 360°。
- **握把中心在模型原点**（`y=-3.2..2.2`），配重球在原点下方、护手在 +2.2，手直接握在柄上，不再是握剑身。
  注意原版 `BlockElement` 的 `to` 上限是 32，所以「超过 3 格」靠 display 放大而不是把元素写到 48（写 48 会整把模型作废，见 0.1）。
- 三套 display 分别调：第三人称 `scale 1.5`、第一人称 `0.72`、GUI `0.42`，背挂单独一套（`WeaponRenderer`）。
- **蓄力发光**：`shanhai:charge` item predicate（0/0.33/0.67/1.0）切 4 套模型，
  `greatsword_blade_glow1/2/3.png` 逐级偏橙红；同时每 tick 沿剑身撒 FLAME，3 阶再加 END_ROD，数量上限 `FIRE_CHARGE_GLOW_CAP=4`。

### 0.4.7 肩撞减伤与霸体

- `IRON_BODY_DAMAGE_REDUCTION = 0.0`，**不再减伤**。
- 霸体只负责「不被打断」，窗口 = 前摇 + 判定，即**动作开始后 9 tick 内**（`IRON_BODY_ARMOR_TICKS`），窗口结束后照常受击/被打断。

### 0.4.8 火光

- 命中：FLAME + LAVA + CRIT + ELECTRIC_SPARK，数量 = `FIRE_HIT_BASE + level * FIRE_HIT_PER_LEVEL`，上限 `FIRE_HIT_CAP=28`；2 阶以上补 END_ROD。
- 蓄力斩释放：沿 130° 弧线撒 `FIRE_RELEASE_TRAIL + level*4` 个 FLAME。
- 蓄力中：剑身光晕（见 0.4.6）。
- 全部是粒子，不点燃方块、不加光源 block。参数都在 `CombatTuning`。

### 0.4.9 闪避腰错位

- 客户端：闪避期间 body/head 锁 `facingYaw`；**闪避结束的那一 tick 显式复位**到 `facingYaw`（`lastBodyAction == DODGE` 分支）。
- 姿势：闪避动作按 `1 - ease(phase/total)` 衰减到 idle，结束时腰/头自然回正。
- 服务端：`applyBodyFacing` 每 tick 同步 `yBodyRot / yBodyRotO / yHeadRot / yHeadRotO`，闪避结束同样复位，避免原版 `aiStep` 按移动方向把腰拧过去。

### 0.4.10 0.2.2 已知问题

1. 战斗中主手武器仍会被原版快捷栏画在选中格里，与左侧专用槽重复（自定义快捷栏渲染才能根治）。
2. 第三人称握剑角度仍略有偏差，`display.thirdperson_righthand` 的 rotation/translation 可以继续微调。
3. 蓄力发光的贴图是「变亮变暖」近似，不是真正的自发光 shader；真发光要等自定义渲染层。

---

## 1. 构建与运行

```bash
./gradlew build          # 编译 + 打包，产物 build/libs/shanhai-0.2.1.jar
./gradlew runClient      # 启动带模组的客户端（需要图形环境）
./gradlew runServer      # 启动专用服务器（联机验证用）
```

需要 JDK 17。首次构建会下载 Forge/Minecraft 依赖并反编译，耗时较长。

### 本机验证情况（如实说明，0.2.1 实测）

- `./gradlew build`：**通过**，产物 `build/libs/shanhai-0.2.1.jar`。
  jar 内已确认包含 `META-INF/MANIFEST.MF`（含 `MixinConfigs: shanhai.mixins.json`）、
  `shanhai.refmap.json`、`assets/shanhai/models/item/greatsword.json` 与 3 张 `assets/shanhai/textures/item/greatsword_*.png`。
- 模型：用原版 `BlockModel.fromString()` 离线复测 `greatsword.json`，输出 `OK elements=6`（0.2.0 此处抛 `to` 越界）。
- `./gradlew runServer`：**通过**，日志出现 `Done (4.479s)!`，并且：
  - `[山海猎录] 战斗武器槽 Mixin 已生效，槽位下标 46`
    —— 在 `ServerStartedEvent` 里用 `CombatSlotMarker.class.isAssignableFrom(InventoryMenu.class)` 判定，
    Mixin 没织入会打印 error 而不是静默失败。
- `./gradlew runClient`：**已实际启动并进游戏验证**（Linux + Xvfb + Mesa 软件渲染，非真实显卡）。
  验证结果：
  - 大剑不再紫黑：第一人称手持可见完整剑身，背包图标、快捷栏图标、`/give` 提示名都正常；
  - 背包（生存模式 `InventoryMenu`）里能看到带金边的战斗武器槽，位置在角色预览右侧、副手槽上方；
  - 大剑可以**拖入/拖出**该槽，鼠标悬停显示正常 tooltip（Bronze Peakbreaker Greatsword）；
  - 槽里有武器时按 `Tab` 能进战斗：武器出现在主手、快捷栏左侧出现专用 HUD 槽并显示同一把剑；
  - 战斗中服务端 `SelectedItem` / `Inventory` 都能查到 `shanhai:greatsword`，说明拔刀没有丢物品。
- **已知观感问题（0.2.2 再处理，不阻塞）**：
  1. 战斗中主手物品仍会被原版快捷栏画在选中格里，所以会看到「快捷栏选中格 + 左侧专用槽」两个图标；
     物品是批量提交的，`GuiGraphics.flush()` 之后画遮罩也盖不住，需要自定义快捷栏渲染才能彻底解决。
  2. 第三人称握剑角度已经能看出「手握剑、剑尖朝上」，但剑身偏短、离手有一点间隙，需要按美术定稿继续微调
     `display.thirdperson_righthand` 的 `rotation` / `translation` / `scale`。
  3. 创造模式的背包是 `CreativeModeInventoryScreen`（另一个菜单），不显示战斗武器槽；该槽只存在于生存背包。
- `runClient` 用的是软件渲染，帧率很低，**打击感（hitstop/震屏/音效）无法在云端主观评价**，
  需要在真实显卡环境里按 `CombatTuning` 调参。

---

## 2. 键位

### 非战斗态

完全沿用 Minecraft Java 原版键位。唯一改动：**玩家列表从 Tab 迁到 P**（Tab 让给战斗切换）。

### 战斗态（独立按键上下文）

| 按键 | 行为 |
| --- | --- |
| Tab | 收起/拔出武器（切换战斗/非战斗）。**武器必须先在战斗武器槽里** |
| 左键（按住） | 蓄力：0→1→2→3 阶（16/32/48 tick），满 60 tick 过蓄自动放 |
| 左键（松开） | 释放蓄力斩（伤害按阶：9/13/21/32） |
| 右键 | **旋转劈**：360° 全周横扫；**蓄力中按右键 = 肩撞** |
| Ctrl（按住） | 防御；受伤减伤 75%，举盾 6 tick 内受击触发完美格挡 |
| 空格 | 闪避（消耗 18 体力）；**正前方 1 格有障碍时改为起跳** |
| Shift（长按） | 战斗态不再冲刺（持剑减速 45%，移动约 0.55 倍） |
| Shift（轻点 ≤5 tick） | 收刀（退出战斗态），恢复原版移动速度 |
| Q / 中键 / 滚轮 | 锁定开关 / 锁定开关 / 锁定轮换 |
| 1–9 | 战斗中切换锁定目标（按距离排序第 N 个） |
| E | 打开背包（战斗态允许，武器槽也在里面） |
| F5 | 手动切换第一/第三人称（进入战斗自动切第三人称） |

战斗态会临时解绑会冲突的原版键（Ctrl 冲刺、空格跳跃、Shift 潜行、Q 丢弃、F 副手、1–9 快捷栏），
退出战斗后**全部原样归还**。战斗态禁止一切交互：放方块、进食、开箱、实体交互、丢物品、挖方块、原版攻击。

---

## 3. 第二版六项需求逐条说明

### 3.1 大剑模型（0.2.2 重做尺寸与握点）

- 模型 [`greatsword.json`](src/main/resources/assets/shanhai/models/item/greatsword.json)：6 个立方体
  （配重球 / 缠皮柄 / 青铜护手 / 两段剑身 / 剑尖），`y=-5..32`（37 单位）。
- 视觉尺寸：第三人称 `scale 1.5` → **约 3.2 格**；第一人称 `0.72`；GUI `0.42`；背挂单独 `RenderPlayerEvent`。
- 握点：柄在 `y=-3.2..2.2`，**模型原点落在柄中心**，手直接握在握把上。
- 判定：`reach()` = **4.0 格**；旋转劈 360°、蓄力斩 130°、肩撞 90°。
- 原版 `BlockElement` 限制 `-16..32`，所以尺寸靠 `display.scale` 放大，元素本身不越界（详见 0.1）。

### 3.2 招式与接续（0.2.2 起没有轻击）

| 从 | 可接 |
| --- | --- |
| 待机 / 防御 | 蓄力、旋转劈、肩撞 |
| 蓄力 | 松手（蓄力斩）、右键（肩撞）、Tab/开背包（取消） |
| 蓄力斩 / 旋转劈 / 肩撞 | 后摇结束前不接受新攻击，只能缓冲到结束后执行 |
| 任意招式 | 闪避、防御 |

**肩撞**：前摇 4 / 判定 3 / 后摇 12 tick；前 6 tick 突进（`0.92`），前 9 tick 霸体（打断免疫，**减伤 0**）；
蓄力中右键触发时清空蓄力层，突进方向取 WASD 或蓄力朝向；不耗蓄力层但耗 **20 体力**。

### 3.3 闪避朝向 bug

改成「位移方向」和「身体朝向」两个量：

- `moveYaw`：WASD 相对**相机前方**合成出的世界方向；没有方向输入时是正后方。
- `facingYaw`：**有锁定看目标，无锁定看相机前方**；闪避时**不跟着位移方向转**。
- 客户端在闪避起手的 tick 里把 `yBodyRot` / `yHeadRot` 锁到 `facingYaw`，
  所以左/右闪避是**横向平移、身体保持面向**。
- 客户端和服务端用同一套规则：客户端发 `C2SCombatInputPacket(hasMove, moveYaw)`，
  服务端在 `CombatManager.updateFacing` 里按「锁定目标 → 相机朝向」重算 `facingYaw`，
  并把 `facingYaw/moveYaw` 放进同步包，其他玩家看到的朝向一致。

**可复现测试步骤**：

1. `/combat dummy 3`，站到假人正面。
2. `Q` 锁定一个假人（HUD 出现「已锁定」）。
3. 按住 `A` 或 `D` 敲空格闪避：角色应**横着平移**，**身体仍然面朝假人**，不会转向侧面。
4. 解锁（再按 `Q`），把视角转到任意方向，按 `W+A` 闪避：身体应保持**相机前方**，不跟着斜向位移转。
5. 不按方向只按空格：向**正后方**后撤，身体仍朝前。
6. 联机（或看第二客户端）：闪避时其他玩家看到的身体朝向与你本地一致。
7. `/combat status` 里动作应显示 `闪避`，且 `朝向` 与位移方向不同。

### 3.4 战斗武器栏

- **专用槽**：背包界面里护甲列右侧、副手槽上方 `(77, 44)` 新增一个槽，画了底框与金色角标。
  只接受 `ICombatWeapon`（第一版即大剑），单格。
- **放法**：把大剑从背包**点击**或 **Shift 点击**拖进该槽；Shift 点击槽内武器会放回背包。
  登录、重生、切维度都会同步（服务端 `S2CWeaponSlotPacket` + 原版容器同步双保险）。
- **只有槽里有武器，Tab 才能拔刀**：客户端先判定（立刻给提示），服务端在 `CombatManager.draw`
  里再校验一次，槽空则回「需要先把战斗武器放进武器槽」。
- **拔刀/收刀**：拔刀时把槽里的武器换到主手（原来的主手物品暂存），收刀时换回槽里并还原主手。
- **渲染**：非战斗态武器画在**角色背上**（`WeaponRenderer`）；进战斗后拿在手里，
  并在**快捷栏左侧**显示专用槽图标（同时把快捷栏里那一格盖住，视觉上武器只在专用槽）。
- **死亡不掉落**：槽内容挂在玩家 capability 上，不在背包里，死亡先自动收刀再走死亡流程，
  `PlayerEvent.Clone` 复制到重生实体。**这一条是按「先设为不掉落」实现并在 README 标注的**。
- **必须用 Mixin**：原版 `InventoryMenu` 的槽位表在构造时写死，服务端和客户端各 new 一份，
  只有两边在同一下标（46）加同一个槽，原版点击/同步才一致；Forge 没有「往已有菜单加槽」的事件。
  因此用 [`InventoryMenuMixin`](src/main/java/com/shanhai/hunt/mixin/InventoryMenuMixin.java) 一份 common Mixin
  同时织入双端：`<init>` 末尾加槽 + `quickMoveStack` 开头接管 Shift 点击。
  0.2.0 之所以没槽，是因为 Mixin 没被加载（详见第 0.2 节），不是 Mixin 思路错了。
- **槽位坐标**：`CombatSlotLayout.SLOT_X = 77`、`SLOT_Y = 44`（相对背包 GUI 左上角）、`SLOT_INDEX = 46`；
  在角色预览右侧、副手槽上方，底框由 `ContainerScreenEvent.Render.Background` 绘制。

### 3.5 蓄力定身

- 蓄力时 `CombatTuning.CHARGE_ROOTED = true`：客户端每 tick 清空 `forwardImpulse/leftImpulse` 与水平动量，
  **不能移动**。
- **不能转向**：蓄力开始记录 `chargeYaw`，之后每 tick 把 `yBodyRot` / `yHeadRot` 锁到 `chargeYaw`，
  **相机（`yRot`）仍可自由转动**——所以可以边蓄力边观察战场，但身体朝向不动。
- **只能靠肩撞调整**：蓄力中右键肩撞，方向取当时的 WASD（无输入则用蓄力朝向），
  突进 + 霸体，之后朝向改成撞出去的方向，并可接蓄力斩/旋转劈。
- 武器判定方向也用 `facingYaw`（不是 `getLookAngle`），所以「身体锁死但视角转开」时，
  这一刀仍然打在身体朝的方向——这是「视觉与判定对齐」的关键。

### 3.6 打击感

参数全部集中在 [`CombatTuning`](src/main/java/com/shanhai/hunt/combat/CombatTuning.java)，客户端表现在
[`CombatFeel`](src/main/java/com/shanhai/hunt/client/CombatFeel.java)：

| 效果 | 实现 | 可调参数 |
| --- | --- | --- |
| **hitstop（命中冻结）** | 旋转劈/肩撞 3 tick、蓄力斩 2+蓄力阶、完美格挡 3 tick；冻结期间本地玩家停住，且 `animationTime` 停走 → 姿势与拖尾一起定格 | `HITSTOP_*` |
| **镜头轻震** | `ViewportEvent.ComputeCameraAngles` 叠加衰减的正弦 yaw/pitch/roll | `CAMERA_SHAKE_*` |
| **蓄力释放 FOV** | 蓄力时 FOV 随等级推进（最高 +7），释放瞬间 +9 冲击后指数衰减；`ComputeFovModifierEvent` | `FOV_*` |
| **武器拖尾** | 判定帧沿挥砍弧线撒 `SWEEP_ATTACK` 粒子，蓄力斩额外 `END_ROD` | `TRAIL_PARTICLES` |
| **命中粒子** | 服务端 `SWEEP_ATTACK + CRIT`（轻 8 / 重 18），≥2 阶加 `END_ROD` | `HIT_PARTICLES_*` |
| **分层音效** | 挥击风声（每次判定）+ 命中撞击（轻/重不同音高）+ 3 阶蓄力加铁砧低频；蓄力升级 `AMETHYST_BLOCK_CHIME`，释放加风声 | 见 `CombatFeel` |
| **受击白闪** | 训练假人渲染加一层纯白半透明 `RenderLayer`，强度按 `hurtTime` 衰减 | `HIT_FLASH_TICKS` |
| **伤害数字按蓄力等级变色** | 白（普通）→ 蓝（1 阶）→ 金（2 阶）→ 橙（3 阶），旋转劈红金，字号随等级变大 | `ClientEffects` |
| **完美格挡反震** | 免疫伤害 + 弹开攻击者 + 附魔粒子 + 盾击音 + hitstop，并显示「弹反」 | `PARRY_*`、`HITSTOP_PARRY` |

> 目标不是堆特效：hitstop 只有 2–4 tick，镜头震动幅度 1.1–3.0 度，都是「能感觉到但不晕」的量级。
> 想更重就调大 `CombatTuning` 里对应的数值，不需要改逻辑。

---

## 4. 架构

```
输入（客户端）                 服务端（权威）                        客户端（表现/预测）
Tab/左键/右键/Ctrl/空格 →  C2S(seq, hasMove, moveYaw) →  CombatStateMachine 校验
                                    ↓ 在 windup 结束那一 tick
                             facingYaw + AABB + 扇形扫掠 → 伤害/击退
                                    ↓
                        S2CCombatSyncPacket / S2CHitFeedbackPacket / S2CWeaponSlotPacket
                                    ↓
                          预测校正 + HUD + 姿势 + hitstop/镜头/FOV/拖尾/伤害数字
```

- **状态机** [`CombatStateMachine`](src/main/java/com/shanhai/hunt/combat/CombatStateMachine.java)：服务端与客户端共用，
  含连段转移表、输入缓冲、`facingYaw`/`chargeYaw`/`moveYaw`、蓄力定身、霸体判定。
- **服务端调度** [`CombatManager`](src/main/java/com/shanhai/hunt/combat/CombatManager.java)：每 tick 推进、
  固定 tick 结算命中、锁定校验、按 3 tick 节流同步、拔刀/收刀与武器槽互换。
- **客户端预测** [`ClientCombatState`](src/main/java/com/shanhai/hunt/client/ClientCombatState.java)：输入先在本地执行，
  每个输入带 seq，服务端回执后完整采纳；动作起来后每 tick 把 `yBodyRot/yHeadRot` 锁到权威朝向（相机不动）。
- **判定**：以眼睛位置为原点，方向取 `facingYaw`，按 `reach + 目标宽度` 与扇形角（50%–90%）过滤，
  `hurt()` 走服务端伤害源 `playerAttack`。

### Mixin 清单

| Mixin | 侧 | 用途 | 备注 |
| --- | --- | --- | --- |
| `InventoryMenuMixin` | 双端 | 加武器槽（下标 46）+ Shift 点击转移 | `<init>` 用 `remap = false`；`quickMoveStack` 走 refmap |
| `HumanoidModelMixin` | 客户端 | 第三人称姿势（`setupAnim` 末尾） | 第一版已有 |

0.2.1 起由 **MixinGradle 0.7.38** 生成 `shanhai.refmap.json`（实测 `quickMoveStack → m_7648_`、
`setupAnim → m_6973_`），并在 jar manifest 写入 `MixinConfigs: shanhai.mixins.json`。
因此不再需要 0.2.0 那种「official / SRG 各写一份」的双份 Mixin——0.2.0 手写的 `m_38853_` 就是错的方法名，
已随 `InventoryMenuSrgMixin` / `HumanoidModelSrgMixin` 一起删除。

> 排错提示：如果日志出现 `MixinPlatformAgentMinecraftForge rejected container SecureJarResource(shanhai)`，
> 说明 Forge 没读到 `MixinConfigs`（检查 jar manifest 与 `build.gradle` 的 `tasks.jar.manifest`）；
> 如果出现 `NoClassDefFoundError: ...Mixin is invalid`，说明在 Mixin 织入前有人提前 `Class.forName` 了目标类。

---

## 5. 命令

```
/combat status                 # 模式、动作、进行 tick、耐力、连段路线、可接招式、蓄力、锁定、霸体、武器槽
/combat stamina [reset]        # 查看 / 回满耐力
/combat dummy [count]          # 面前生成 1–16 个训练假人
/combat clear                  # 清除 48 格内的训练假人
/combat weapon                 # 直接把大剑放进战斗武器槽（测试用）
/combat slot                   # 查看武器槽内容
/combat mode <combat|explore>  # 直接切换模式
```

### 建议的进游戏测试流程

1. `/combat dummy 3`
2. 给一把大剑：`/give @s shanhai:greatsword`，打开背包把它拖进**护甲列右侧的武器槽**
   （或直接 `/combat weapon`）。
3. 按 **Tab**：应自动切第三人称、从背上拔刀，武器出现在手上与快捷栏左侧专用槽。
   **把武器从槽里拿出来后再按 Tab 应该进不了战斗**（提示需要武器）。
4. 按住左键不松：HUD 左上角看到「蓄力 0→1→2→3 阶」，剑身火光逐级变亮；松手放蓄力斩。
5. 蓄力中按右键：肩撞突进（HUD「霸体」，体力 -20）；撞完接蓄力或旋转劈。
6. 不蓄力直接右键：360° 旋转劈，命中全周；停止移动明显变慢（约 0.55 倍），长按 Shift 不冲刺。
7. 按住左键蓄力：**人物不能走、不能转身**，但鼠标可以转视角；蓄力中按 WASD 不会取消蓄力。
8. 松手释放蓄力斩：命中看 hitstop + 镜头震动 + 白闪 + 火光 + 伤害数字变色。
9. 空格横向闪避：身体保持面向；闪避结束腰部/头部立刻回正（见 3.3）。
10. 按住 Ctrl 举盾，让怪物/另一名玩家在 6 tick 内打你：完美格挡反震 + 「弹反」。
11. `/combat charge` 看蓄力状态机（tick/level/held/最近转移原因）；`/combat status` 看模式与体力。
12. Tab 收刀，确认原版键位全部恢复、武器回到背上、移动速度恢复。
13. 打开背包确认武器槽里的武器还在（Shift 点击取出/放入都正常）。

---

## 6. 已知限制（未验证/未实现）

- **未在真实客户端目视验证**：云端无图形环境，只验证了模型 JSON 解析、编译、资源打包、
  专用服务器启动与 Mixin 织入（`战斗武器槽 Mixin 已生效，槽位下标 46`）。
  模型在三个尺度下的实际观感、背挂角度、姿势、HUD 位置都需要进游戏微调（参数已集中，改数值即可）。
- **大剑第一人称取景**：`scale 0.42` 是估算值，可能需要进游戏往前后微调 `firstperson_*` 的 translation。
- **动画仍是程序化 ModelPart 姿势**，不是美术动画；没有使用 GeckoLib。
- **没有硬直/受击打断系统**：肩撞霸体只体现为减伤；玩家受击不会打断自己的动作。
- **闪避与肩撞的位移是客户端预测**（服务端只判定无敌帧/霸体/命中），高延迟下位置会有偏差。
- **玩家之间不互相伤害**：判定目标排除 `Player`，所以完美格挡的「弹反」只能用怪物验证或临时改代码。
- **武器槽只用 Mixin 加在原版背包界面**，没有做独立的武器管理 UI；取出武器后 Tab 就不能进战斗（设计如此）。
- **伤害数字与白闪是表现层**，真正的伤害仍由服务端 `hurt()` 结算。
- 副手/双持、骑乘、水中战斗、摔落伤害与战斗态的交互未做特殊处理。

---

## 7. 目录

```
build.gradle / settings.gradle / gradle.properties / gradlew     Forge MDK 构建
src/main/java/com/shanhai/hunt/
  ShanhaiHunt.java                 模组入口（含 Mixin 检查点日志）
  combat/                          CombatStateMachine / CombatManager / CombatTuning / CombatMove /
                                   GreatswordWeapon / ICombatWeapon / WeaponRegistry / CombatWeaponSlot
  inventory/                       战斗武器槽的容器视图、Slot、Shift 点击逻辑、槽位坐标
  network/                         输入包、状态同步包、命中反馈包、武器槽包、通道
  event/                           服务端交互封锁、闪避无敌、霸体、格挡、能力挂载、生命周期
  entity/TrainingDummy.java        训练假人
  item/GreatswordItem.java         大剑物品（实现 ICombatWeapon）
  registry/                        物品与实体注册
  command/CombatCommand.java       /combat 命令
  client/                          键位、预测、HUD、伤害数字、姿势、背挂武器、打击感、假人渲染
  mixin/                           InventoryMenuMixin（双端加槽）+ HumanoidModelMixin（客户端姿势）
src/main/resources/
  META-INF/mods.toml, pack.mcmeta, shanhai.mixins.json
  assets/shanhai/                  模型（3D 大剑）、贴图（剑身/护手/柄/白闪）、中英文语言文件
  data/shanhai/recipes/            大剑合成配方
```
