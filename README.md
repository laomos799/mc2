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
0.2.2 按实测反馈重做操作层：删轻击、右键横扫斩、蓄力状态机重写、模型 3.2 格、火光，见第 0.4 节。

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

1. 只装 `shanhai-0.2.2.jar`（不要放 JEI），进单人世界。
2. 按 `E` 打开背包，看角色预览右侧、副手槽上方是否有一个带边框的空槽。
3. 把大剑从快捷栏**拖进**该槽，再拿出来，确认能正常存取。
4. 再把大剑放进该槽，`Shift` + 点击快捷栏里的大剑，确认能直接转移进该槽。
5. 关背包，按 `Tab`：应能进入战斗态，武器在手上、背包 HUD 左侧有武器槽图标。
6. 按 `Tab` 收刀：手上武器消失、背后出现背挂模型、HUD 槽恢复为空。
7. 再开背包，确认武器已回到战斗武器槽。

---

## 0.4 0.2.2 改了什么（操作层重做）

### 0.4.1 左键只剩蓄力斩，轻击整套删除

- `ActionType` 删掉 `LIGHT_1/2/3` 与 `UP_SLASH`，现在只有：拔刀 / 收刀 / **横扫斩** / 蓄力斩 / 肩撞 / 蓄力 / 闪避 / 防御。
- 左键：**按下开始蓄力，松手释放**；没有独立轻击状态，也没有「轻1→轻2→轻3」「轻接重击」。
- 0 阶（<16 tick）照样释放，按 0 阶伤害（9）结算，不掉回轻击连段。
- 输入缓冲只保留横扫斩 / 蓄力 / 肩撞 / 闪避四种，删除轻击分支。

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

### 0.4.3 右键 = 横扫斩（前方 180°），蓄力中右键仍是肩撞

> 动画只用原版玩家模型的 `ModelPart`（`PlayerPoseHandler` + `HumanoidModelMixin`），
> 不引入 GeckoLib / PlayerAnimator / 自定义骨骼 / IK。蓄力 = 双臂抬起、剑举过头顶、身体轻微后仰；
> 横扫 = 双臂从右扫到左一次，身体只轻微跟随，不做整圈转身。

- 新增 `ActionType.SPIN_SLASH`（显示名「横扫斩」）：前摇 10 / 判定 4 / 后摇 16 tick，`arcDegrees = 180`，命中前方扇形，不耗耐力。
- 蓄力斩 130°、肩撞 90° 保持不动，保证不同招式的覆盖差异。
- 姿势：只用原版 `ModelPart`，双臂从右向左扫一次，身体只轻微跟随（不做整圈转身、不引入 GeckoLib/自定义骨骼）。

### 0.4.4 耐力规则

| 行为 | 体力 |
| --- | --- |
| 闪避 | **18**（`DODGE_STAMINA`） |
| 肩撞 | **20**（`TACKLE_STAMINA`，不足时不能触发并弹「体力不足」） |
| 蓄力 / 蓄力斩 / 横扫斩 / 格挡 | **0** |

体力条从屏幕正下方移到**左上角**（战斗态才显示），只表示闪避与肩撞资源；`/combat status` 里也能看。

### 0.4.5 持剑移动与后摇

- 拔剑后移动速度 **-45%**（`COMBAT_MOVE_SLOW`，约 0.55 倍），由服务端 `MOVEMENT_SPEED` 临时 modifier 实现，收刀/死亡/切模式时移除，恢复原版速度。
- 战斗态**不能冲刺**：长按 Shift 不再冲刺，Shift 只保留「轻点 ≤5 tick 收刀」。
- 攻击 / 横扫斩 / 肩撞 / 闪避进行中（含后摇）：移动输入 ×0.25（`RECOVERY_MOVE_SCALE`），攻击输入被状态机拒绝，只能缓冲到动作结束。
- 招式 `cancelFrom` 全部改成 >= 总时长，即**后摇结束才恢复**，不再有中途取消窗口。

### 0.4.6 大剑更大、握把落在手心、蓄力发光

- 模型重做：6 个立方体，`y=-5..32`（37 单位），**第三人称 `scale 1.5` → 约 3.2 格**，宽度 13 单位；`reach()` 改为 **4.0 格**，蓄力斩扇形 130°、肩撞 90°、横扫斩 180°。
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
./gradlew build          # 编译 + 打包，产物 build/libs/shanhai-0.2.2.jar
./gradlew runClient      # 启动带模组的客户端（需要图形环境）
./gradlew runServer      # 启动专用服务器（联机验证用）
```

需要 JDK 17。首次构建会下载 Forge/Minecraft 依赖并反编译，耗时较长。

### 本机验证情况（如实说明，0.2.2 实测）

- `./gradlew build`：**通过**，产物 `build/libs/shanhai-0.2.2.jar`；
  `./gradlew test` 跑 `ChargeStateMachineTest` **10 条全过**（蓄力 hold/release/取消/过蓄/重复输入/后摇锁输入/耐力）。
- jar 内已确认：`META-INF/MANIFEST.MF` 含 `MixinConfigs`、`shanhai.refmap.json`、
  `greatsword.json` + `greatsword_charge1/2/3.json`、`greatsword_blade_glow1/2/3.png`。
- `./gradlew runServer`：**通过**，`Done (x.xxxs)!` + `战斗武器槽 Mixin 已生效，槽位下标 46`。
- `./gradlew runClient`（Linux + Xvfb + Mesa 软件渲染，非真实显卡）真进游戏截图：
  - 蓄力 0 阶 / 3 阶：剑身从灰白 → 橙红，HUD 显示 `Charge 3 · 46 ticks`，剑举过头顶、身体后仰；
  - 松手释放：火光拖尾 + 白闪 + hitstop，释放后剑身立刻熄灭（发光只跟随蓄力状态）；
  - 横扫斩：前方横向挥砍，身体只轻微跟随（不是整圈转身）；
  - 闪避中 → 结束：体力 100 → 82，结束时身体/头回正，没有腰部错位；
  - 收刀后背挂：剑尖从右肩后探出（正面视角可见），收刀后移动速度恢复；
  - HUD：左上角 `Dodge stamina` 体力条 + 状态文字，快捷栏左侧专用武器槽显示同一把剑。
  - 截图在 `dist/screenshots-0.2.2/`（1 蓄力0阶、2 蓄力3阶、3 释放火光、4 横扫斩、5 闪避中、
    6 闪避结束、7 待机HUD、8 收刀背挂、9 HUD武器槽）。
- **云端软件渲染帧率很低**，hitstop/震屏/音效的主观手感仍需真实显卡确认；数值都在 `CombatTuning`。

### 0.2.2 仍未解决 / 待确认

1. 战斗中主手武器仍会被原版快捷栏画在选中格里，与左侧专用槽重复（需要自定义快捷栏渲染）。
2. HUD 专用槽与快捷栏之间有约 2 格空隙（`hotbarX - 51`），观感上偏开，后续调到紧贴快捷栏。
3. 第三人称握剑的握点/角度已能看出「手握在柄上」，但仍可继续微调 `display.thirdperson_righthand`。
4. 蓄力发光是「亮色贴图 + 粒子」近似，不是自发光 shader。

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
5. 蓄力中按右键：肩撞突进（HUD「霸体」，体力 -20）；撞完接蓄力或横扫斩。
6. 不蓄力直接右键：前方 180° 横扫斩；停止移动明显变慢（约 0.55 倍），长按 Shift 不冲刺。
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
