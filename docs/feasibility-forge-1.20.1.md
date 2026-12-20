# 《山海猎录》技术可行性评估（Minecraft Java 1.20.1 + Forge 47.x）

| 项 | 内容 |
| --- | --- |
| 文档性质 | 架构可行性评估（不含正式代码，仅接口约定与伪代码） |
| 目标平台 | Minecraft Java Edition 1.20.1、Forge 47.x、Java 17、PC 键鼠 |
| 评估范围 | 单 Boss「饕餮」三阶段 5 招 3 部位破坏；横刀 / 青铜大钺各 4 招；接榜→追踪→共斗→剥取→回村锻造；2–4 人联机 |
| 结论 | **整体可行**。核心玩法全部可在 Forge 1.20.1 原生能力 + GeckoLib 上实现；唯一高风险项是「玩家第三人称武器动作」，需要先做技术验证；「部位命中」需要自研命中解算，不能只靠 `PartEntity` |
| 不适用 | 本报告不使用、不继承 mc2 现有网易版骨架，也不使用网易 ModSDK 的任何约束（Python2、ExtraData、NotifyToClient 等） |

---

## 0. 结论速览

### 0.1 需求可行性评级

| 需求 | 可行性 | 判断依据 | 关键风险 |
| --- | --- | --- | --- |
| 单 Boss，三阶段（饥/飨/殍），5 招 | ★★★★★ | `Monster` 子类 + 自研招式调度器，纯服务端逻辑，无引擎阻力 | 数值与节奏（10–15 分钟共斗）需要反复调参 |
| 3 处可破坏部位 | ★★★☆☆ | Forge 的 `PartEntity` 只解决「有独立碰撞盒」，**不保证**能被 AABB 查询/近战命中命中；需自研部位命中解算 | 命中解算的精度与作弊防护 |
| 部位破坏的视觉表现 | ★★★★☆ | 换贴图 / 部位 `GeoBone` 显隐 / 残骸粒子，均可行 | `GeoModel` 实例共享导致的逐帧状态泄漏 |
| 横刀 4 招（见切、居合） | ★★★★☆ | 服务端状态机 + 冷却/耐力/判定帧完全可控 | 与 `invulnerableTime`、原版攻击冷却的冲突需显式绕开 |
| 青铜大钺 4 招（三段蓄力、完美格挡） | ★★★★☆ | 同上；蓄力分段只是状态机的子状态 | 蓄力期间的输入取消与位移手感 |
| 玩家第三人称武器动作 | ★★☆☆☆ | 1.20.1 无任何原版「玩家动作动画」机制，必须自建或引库 | **本方案最高风险项**，见 §3.9 与 §8 spike-S2 |
| 2–4 人联机状态同步 | ★★★★☆ | `SynchedEntityData` + `SimpleChannel` 足够，带宽压力极小 | 延迟下的手感（150 ms 典型）与判定宽容度 |
| 一局 20–30 分钟 | ★★★★☆ | 与引擎无关，是内容量与数值曲线问题 | 需要 3 段阶段过场与追踪环节撑住时长 |
| 剥取 / 回村锻造 | ★★★★★ | 战利品表 + 交互实体 + 原版合成/自定义 GUI，标准做法 | 无 |

### 0.2 工程侧五条硬结论

1. **版本组合固定为**：MC 1.20.1 → Forge `1.20.1-47.4.x`（47.2.0 是官方 RB，47.4 为后续推荐线）→ Java 17 → ForgeGradle 6.0.x → Gradle Wrapper 8.1.1。
2. **映射用 official（Mojang）**，Parchment 仅用于补参数名，属可选优化，不引入 ForgeGradle 之外的构建复杂度。
3. **动画库选 GeckoLib 4.7.x（1.20.1 分支）**，它是 1.20.1 生态事实标准，且提供「服务端触发动画」能力；但**动画不得作为战斗判定的真值来源**（见 §2.3 决策 D2）。
4. **部位判定不依赖引擎**：服务端自研「部位盒 + 扫掠 AABB」命中解算，`PartEntity` 只用于让原版射线/近战有可读的碰撞体（若验证可用）。这是本方案唯一必须自己写的底层模块。
5. **绝不复用网易版结构**：`behavior_packs/`、`resource_packs/`、`modMain.py`、`manifest.json` 在 Forge 下全部无效；资源改走 `src/main/resources/assets|data`。

---

## 1. 工程与依赖

### 1.1 版本矩阵

| 组件 | 推荐值 | 说明 |
| --- | --- | --- |
| Minecraft | 1.20.1 | 已确认 |
| Forge | `1.20.1-47.4.x`（最低锁 47.2.0） | 47.1.0 是 1.20.1 首个官方 Recommended Build，47.4.0 为 RB 4、属 1.20.1 的后续维护线。团队统一一个具体补丁号写进 `gradle.properties`，不要写 `47.+` |
| Java | 17（JDK 17，编译与运行一致） | Forge 47.x 强制 17；用 21 编译会在运行时出现 `UnsupportedClassVersionError` 类问题 |
| ForgeGradle | 6.0.x | 1.20.1 MDK 配套；不要混用 5.x 教程 |
| Gradle Wrapper | 8.1.1 | 用 MDK 自带 wrapper，不要用系统 Gradle |
| 映射 | `official` 1.20.1 | 见 §1.3 |
| 动画库 | GeckoLib `geckolib-forge-1.20.1:4.7.x` | 1.20.1 分支已发布至 4.7.1；4.8.x 是否提供 Forge 1.20.1 构建需核实 |
| 构建产物 | 单个 universal jar | 客户端/服务端同一 jar，内部按 `Dist` 隔离 |

`gradle.properties` 建议把 `minecraft_version` / `forge_version` / `geckolib_version` 全部外置，避免全组手改 `build.gradle`。

### 1.2 依赖接入（GeckoLib）

- 仓库：GeckoLib 官方 Maven（Cloudsmith `geckolib3`）或 Modrinth Maven；二选一，写进 `repositories`。
- 依赖声明：`implementation fg.deobf("software.bernie.geckolib:geckolib-forge-1.20.1:<ver>")`，`implementation` 而非 `compileOnly`——因为实体类会实现 GeckoLib 接口，服务端也需要该类存在。
- **发布形态**：`mods.toml` 里声明 `type="required"` 的 GeckoLib 依赖，要求玩家/整合包自行安装。
  - 备选：jar-in-jar 内嵌。优点是分发省事，缺点是版本冲突与体积，且需确认 GeckoLib 许可允许内嵌 → **待核实**，MVP 阶段按「外置依赖」做。
- **坑**：GeckoLib 的渲染类在专用服务器上不可加载。若在 common 代码里 `new GeoModel` 或在 `EntityType` 构造里引用渲染类，专用服务器会 `NoClassDefFoundError`。规则见 §1.5。

### 1.3 映射选择（决策 D0）

| 方案 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- |
| A. `official`（Mojang 映射） | 1.17+ 官方支持、MDK 默认、命名稳定、无需额外 Gradle 插件 | 参数名为 `pXxx` 无意义 | **推荐**。主用 A |
| B. `official` + Parchment | 参数名可读，写事件回调时体验好 | 多一个 Gradle 插件与版本号对齐问题（1.20.1 对应 parchment 版本需核实） | 可选叠加在 A 上，全组统一即可 |
| C. MCP/SRG 旧映射 | 网上老教程多 | 1.20.1 已不推荐，社区资源少 | 不采用 |

### 1.4 动画库选型（决策 D1）

| 方案 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- |
| A. GeckoLib 4.7.x | 1.20.1 事实标准；BlockBench 直出 `.geo.json` + `.animation.json`；支持实体/物品/方块/替换原版实体；支持**服务端触发动画**（`triggerAnim`）；资料与踩坑记录最多 | API 在 4.x 内部有过变动（`GeoEntity` 由类改为接口、`RenderData` 引入），照 3.x 教程写会编译不过；库本身是硬依赖 | **推荐** |
| B. AzureLib 2.x | GeckoLib 4 的分支，功能更全（缩放/发光/动画混合） | 生态与文档小，出问题只能读源码；1.20.1 版本线需核实 | 备选，不建议首发 |
| C. 自研 `ModelPart` 关键帧 | 零依赖、完全可控、对「玩家动作」反而更轻 | 需要自己做插值、状态混合、编辑器工作流 | 仅用于**玩家武器动作**的补充（见 §3.9），不做 Boss |

结论：Boss 与武器装备用 GeckoLib 4.7.x；玩家身体动作另做评估（GeckoLib 的「替换原版实体」也能做玩家，但会和皮肤/护甲/其他动作模组冲突，风险最高）。

### 1.5 客户端 / 服务端依赖分离规则

1. 单一 jar，但**包级隔离**：`client/` 包只允许被「只在客户端触发的事件」引用。
2. 客户端代码入口只允许出现在：
   - `@Mod.EventBusSubscriber(value = Dist.CLIENT, modid = ..., bus = Mod.EventBusSubscriber.Bus.MOD)` 的类
   - `EntityRenderersEvent.RegisterRenderers` / `RegisterLayerDefinitions`
   - `RegisterClientReloadListenersEvent`、`RegisterKeyMappingsEvent`、`FMLClientSetupEvent`
3. common 代码里判断端：用 `FMLEnvironment.dist == Dist.CLIENT` 或 `level.isClientSide`；**不要**用 `@OnlyIn` 修饰 public API（会引发类加载噪声），只在确实只被客户端引用的方法上用。
4. 实体类本身可以在 common 实现 GeckoLib 的 `GeoEntity` 接口——GeckoLib 的 jar 双端都有，接口是双端安全的；但**模型、渲染器、`RawAnimation` 缓存字段**必须放 client 侧或惰性创建。
5. 校验手段：`runServer` 任务必须能无崩溃启动并 summon Boss。这是接 CI 的第一条硬门槛。

### 1.6 工程目录（Forge 标准，非网易结构）

```text
mc2/
├── build.gradle / settings.gradle / gradle.properties / gradlew
├── src/main/java/<group>/<modid>/
│   ├── <Mod>Mod.java                  # 主类：注册入口、Mod 总线与 Forge 总线分开
│   ├── registry/                      # DeferredRegister 汇总（item/block/entity/sound/attribute/menu）
│   ├── entity/boss/                   # 饕餮：实体、部位、阶段、招式调度
│   ├── combat/                        # 玩家状态机、判定解算、伤害类型封装
│   ├── net/                           # SimpleChannel、包定义、处理器
│   ├── data/                          # Capability、SavedData、配置加载
│   ├── quest/                         # 任务榜、追踪、进度
│   ├── loot/                          # 剥取交互与战利品
│   └── client/                        # 渲染、模型、动画控制器、HUD、按键、粒子
├── src/main/resources/
│   ├── META-INF/mods.toml
│   ├── pack.mcmeta
│   ├── assets/<modid>/                # geo/ animations/ textures/ lang/ models/
│   └── data/<modid>/                  # damage_type/ loot_tables/ recipes/ tags/ worldgen/ hunt/
└── docs/
```

### 1.7 工程侧风险

- **教程污染**：网上 1.16/1.18 的 Forge 教程占多数（`@SubscribeEvent` 注册方式、`EntityRegistry`、`SimpleChannel` 旧签名都变了）。组内约定「以 1.20.1 官方文档 + 反编译源码为准」。
- **构建首次依赖下载**可能因网络失败，需配镜像或代理；这是纯环境问题，不代表方案不可行。
- **不要引入 Mixin**：Forge 1.20.x 对 Mixin 的支持需要自行配置插件与 refmap，收益（改几行原版逻辑）远小于维护成本。MVP 内所有需求都能用事件 + 自研状态机解决（`Player#attack` 的硬编码可通过取消事件 + 自建攻击流程规避）。

---

## 2. 自定义实体与动画

### 2.1 实体与注册清单

| 项 | 做法 | 必须注意 |
| --- | --- | --- |
| `EntityType` | `DeferredRegister<EntityType<?>>` + `ForgeRegistries.ENTITY_TYPES`；`EntityType.Builder.of(Taotie::new, MobCategory.MONSTER).sized(w,h).clientTrackingRange(10).updateInterval(2)` | `clientTrackingRange` 单位为区块，Boss 给 10（160 格）；`updateInterval=2` 可降位置包频率（代价是远处移动略顿） |
| 生成包 | 重写 `getAddEntityPacket()` 返回 `NetworkHooks.getEntitySpawningPacket(this)` | **1.20.1 自定义实体不加这个，客户端不会生成实体**（最常见「实体隐形/不显示」原因） |
| 属性 | `EntityAttributeCreationEvent`（Mod 总线）注册 MAX_HEALTH / MOVEMENT_SPEED / ATTACK_DAMAGE / KNOCKBACK_RESISTANCE / FOLLOW_RANGE | 玩家血上限若要提到 40–60，用 `EntityAttributeModificationEvent` 加 modifier，不要改全局默认值 |
| 尺寸 | `getDefaultDimensions(Pose)`；Boss 建议 5.0×6.5 级别 | 碰撞箱过大导致卡地形，见 §4.8 |
| 存档 | `addAdditionalSaveData` / `readAdditionalSaveData` 存阶段、部位 HP、当前招式、冷却表 | Boss 状态**跟着实体存档**，不要另存 `SavedData` |
| 血条 | `ServerBossEvent`（`BossBarColor` 随阶段变色） | 免费拿到原版 Boss 血条 UI，`startSeenByPlayer`/`stopSeenByPlayer` 控制可见性 |
| 免刷掉 | `setPersistenceRequired()` | 否则距离远了会被 despawn |

### 2.2 GeckoLib 4 实体侧结构（职责约定）

- 实体类：`implements GeoEntity`，持有 `AnimatableInstanceCache`（`GeckoLibUtil.createInstanceCache(this)`），在 `registerControllers(...)` 里注册 1 个主控制器（idle/walk 用 `AnimationController` 的 predicate 自动切换）+ 1 个「动作控制器」（承载 5 招，triggerable）。
- `GeoModel` 子类：只负责三件事——返回 `.geo.json`、贴图、`.animation.json` 的 `ResourceLocation`，以及 `setCustomAnimations` 里做**纯表现**的微调（受击抖、髭须摆动）。
- `GeoEntityRenderer` 子类：`scale`、`shadowRadius`、`getRenderType`；如需按阶段换贴图，在 `getTextureLocation` 里读同步状态。
- 动画资源：BlockBench 导出 `.geo.json`（骨骼命名是接口，代码里按骨骼名取引用，**不要**在每帧用字符串查骨骼）。
- 常用技巧：
  - **动画事件**：GeckoLib 支持 `SoundKeyframeHandler` / `ParticleKeyframeHandler` / 自定义 instruction keyframe。它们**只在客户端渲染时触发**，因此只能用来做音效、粒子、屏幕震动，**绝不能**在里面结算伤害（否则单机/主客户端双端重复、多人下其他客户端看不到伤害）。

### 2.3 关键决策 D2：动画与判定的关系

| 方案 | 说明 | 取舍 | 结论 |
| --- | --- | --- | --- |
| A. 判定由动画关键帧驱动 | 在动画里打 `hit_start`/`hit_end` 指令帧，回调里结算伤害 | 动画即真值，改动最省事 | **不可行**。关键帧回调只在渲染端，专用服务器无渲染，且不同客户端掉帧会导致判定不一致 |
| B. 判定由服务端 tick 时间轴驱动，动画对齐时间轴 | 每招在服务端定义 `windup / active / recovery` 的 tick 常量，动作开始即记录 `startTick`；动画时长在 BlockBench 里按同一套 tick 做 | 需要维护「动画时长 = 数值表」的一致性 | **推荐**。判定与表现解耦，天然服务端权威 |
| C. 混合：以 B 为真值，动画事件只做表现增强 | 音效/粒子/震屏仍用关键帧回调，伤害/硬直/位移用 B | 一致性由 B 保证 | **推荐落地形态**：B + C 叠加 |

配套约定：所有招式的 tick 常量集中在 `combat/TaotieMoves.java` 式的常量表（数据驱动 JSON 亦可），BlockBench 导出的动画总帧数必须等于表中的总 tick 数；由一条自检日志在加载时比对，防止美术改动画后数值错位。

### 2.4 关键决策 D3：多部位判定

背景事实：Forge 的 `PartEntity` 提供 `getParts()` 机制，官方文档明确「部件不存档、由宿主实体负责移动与生命周期」；但**历史上 `Level#getEntities` 的 AABB 查询不包含部件**，导致「部件的 `hurt` 不被调用」是长期存在的问题（社区多份报告）。因此不能把部位命中完全押在引擎上。

| 方案 | 实现要点 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| A. 纯 `PartEntity` | 实体构造时创建 3–6 个 `PartEntity` 子类，`aiStep` 里每 tick `setPos`，重写 `isMultipartEntity`/`getParts`，部件 `hurt` 转发到宿主并带上部位 id | 原版射线/近战/爆炸若走 AABB 能直接命中，代码少 | 命中是否生效**依赖 Forge 补丁行为**，1.20.1 需实测；部件自身不 tick、不存档，位置不同步；玩家看到的是「打不中」的体验问题 | 仅作为「可读碰撞体」使用，不作为真值 |
| B. **自研部位盒 + 服务端命中解算** | 部位在实体本地坐标定义一组 OBB（简化为 1–3 个 AABB），每 tick 由骨骼/动画相位映射到世界 AABB；玩家出招的 active 帧，服务端取该玩家武器的扫掠 AABB 与部位 AABB 求交，命中最近部位 | 完全可控；可做「打头加成」「只打得到前肢」等设计；不依赖引擎查询；天然服务端权威、防作弊 | 需要自己写相交与最近点、自己处理高速位移穿透 | **推荐（主方案）** |
| C. 代理实体 | 每个部位注册成独立 `EntityType`，隐形、`noPhysics`，由宿主同步位置 | 原版一切查询/射线/粒子都免费生效 | 实体数量 ×3~6；同步包量上升；需处理追踪范围、死亡、存档清理；易出幽灵实体 | 备选（若 A 实测不可用且 B 手感不达标） |

推荐组合：**B 为判定真值 + A 为可读碰撞体**。若 A 实测在 1.20.1 可用，则玩家「看到打中」与「实际打中」一致；若不可用，靠 B 的判定 + 命中特效（部位命中火花）补足感知。

自研解算的必备细节：
- **扫掠 AABB**：50 ms 内武器可移动超过 1 格，用「上一 tick 与当前 tick 武器盒的并集」求交，避免穿透。
- **最近命中点**：命中多个部位时取与武器线段最近者；同一 tick 内每个部位只结算一次（按部位 id 去重）。
- **部位 → 伤害倍率**：表驱动（如青铜齿 1.25×、前肢 0.8×、腋瞳 1.5× 但破坏后归零）。
- **朝向宽容**：服务端用「玩家视线 vs 目标中心」夹角阈值，而非精确骨骼方向，避免高延迟下大量误判。

### 2.5 部位破坏的状态与表现

- 每部位：`hp`、`maxHp`、`broken`、`breakImmunityUntil`（破坏后短时间不再吃部位伤，防止一帧打爆两处）。
- 破坏时：服务端置位 → `SynchedEntityData` 的 `partMask`（byte）更新 → 广播 `PartBreakPacket`（含部位 id、破坏方向）→ 客户端做三件事：换贴图/隐藏对应 `GeoBone`、喷残骸粒子、播断裂音效。
- 破坏的玩法后果（这是设计接口，需产品确认）：对应招式伤害 −40% 或直接禁用（见 §4.3 映射表）；破坏部位额外掉落专属素材（剥取阶段结算）。
- 视觉实现坑：`GeoModel` 实例是**按实体类型共享**的，在 `setCustomAnimations` 里改 `GeoBone` 的 hidden/scale 会串到同屏其他同类实体。规避方式：
  1. 优先「换贴图」而不是改骨骼（破坏态单独一张贴图，`getTextureLocation` 按 mask 返回）；
  2. 必须隐藏骨骼时，每帧在 `setCustomAnimations` 开头先把它重置为默认值，再按当前实体状态设置；
  3. 破坏态若形变很大，直接准备第二套 `.geo.json`（`getModelResource` 按状态返回），代价是加载体积。

### 2.6 攻击判定的形态库

| 形态 | 用途 | 实现要点 |
| --- | --- | --- |
| 扇形（角度 + 半径） | 前肢践踏、横扫 | 服务端遍历附近实体，夹角 + 距离判定 |
| 扫掠盒（swept AABB） | 玩家武器、齿咬 | 见 §2.4 |
| 圆柱 / 环形 | 暴食咆哮、吞山吸力 | 只做距离与高度带判定，不做精确几何 |
| 持续区域（吸力） | 吞山 | 每 tick 对范围内玩家施加朝向 Boss 的速度，`setDeltaMovement` 累加并限制上限 |

### 2.7 受击反馈（手感三件套）

1. **伪 hitstop**：服务端无法暂停 tick，客户端也不应暂停世界。做法是「命中瞬间冻结该实体的位置插值 + 客户端将该实体的动画播放速度临时降到 0.15 倍 + 屏幕轻微缩放/震动（`RenderGuiEvent` 或相机 shake）+ 命中粒子与音效」，持续 2–4 tick。这足以让玩家感到「打实了」。
2. **伤害数字**：服务端算完伤害后只发 `DamageNumberPacket`（实体 id、部位 id、数值、类型），客户端自行渲染飘字（不用原版 `TextDisplay` 实体，省实体开销）。
3. **受击朝向与击退**：`LivingKnockBackEvent` 里按武器类型覆写击退，大钺高击退、横刀近乎零击退（保证连段不把怪推出判定范围）。

---

## 3. 玩家武器状态机

### 3.1 为什么必须绕开原版攻击

原版近战有三处会破坏动作游戏手感，必须显式处理：

| 原版机制 | 冲突点 | 处理 |
| --- | --- | --- |
| `Player#attack` + `attackStrengthTicker`（1.9 攻速冷却） | 强制按攻速节流，无法做「前摇/后摇/连招取消」 | 自定义 `Item` 重写 `onEntitySwing` 返回 `true`（屏蔽原版挥击动画），用 `PlayerInteractEvent` / `AttackEntityEvent` 拦截并清空原版流程 |
| `LivingEntity#hurt` 的 20 tick `invulnerableTime` 与 10 tick 累计规则 | 多段连招的后续段伤害会被吞 | 自定义 `DamageType`（数据包 `data/<modid>/damage_type/*.json`）+ 伤害类型 tag 绕过；1.20.1 可用 `minecraft:bypasses_invulnerability`；是否存在 `bypasses_cooldown` **待核实**，若不存在则在结算层自行清理 `invulnerableTime` |
| `Attributes.ATTACK_SPEED` 影响冷却条 | HUD 与手感不一致 | 攻击间隔由状态机独占，`ATTACK_SPEED` 只保留数值不影响流程；HUD 手绘耐力条替代原版冷却条 |

### 3.2 状态机

```text
IDLE ──左键──> WINDUP ──> ACTIVE ──> RECOVERY ──> IDLE
                 │           │           │
                 │           │           └─(允许取消窗口)→ DODGE / 下一段连招
                 │           └─(命中/未命中都不打断)
                 └─(受击且非霸体)→ HITSTUN ──> IDLE

IDLE ──右键(横刀)──> SHEATH ──按住──> CHARGE ──松开──> ACTIVE(居合)
IDLE ──右键(大钺)──> GUARD ──命中窗口内被击──> PARRY_SUCCESS ──> 反制
IDLE ──闪避键──> DODGE ──(无敌帧内被击)──> MIKIRI_WINDOW ──> COUNTER
```

| 状态 | 时长（初始值，待调） | 可取消性 | 备注 |
| --- | --- | --- | --- |
| `WINDUP` | 3–6 tick | 不可（见切窗口除外） | 起手位移小幅前冲 |
| `ACTIVE` | 3–8 tick | 不可 | 每 2 tick 采样一次判定，降开销 |
| `RECOVERY` | 8–28 tick | 后 50% 可被闪避取消 | 大钺后摇长，风险回报来源 |
| `CHARGE` | 0–30 tick，分 3 段 | 中途可取消（损失蓄力） | 每 10 tick 升一段，段数进 `SynchedEntityData` |
| `DODGE` | 12 tick（位移 3.5 格） | 不可 | 前 4 tick 无敌 |
| `GUARD` | 持续 | 随时可中断 | 耐力持续消耗 |
| `HITSTUN` | 6–14 tick | 不可 | 受击硬直，霸体招式免疫 |
| `SHEATH` | 10 tick | 可 | 收刀态移动减速 40% |

### 3.3 横刀（4 招）

| 招式 | 前摇 | 判定 | 后摇 | 耐力 | 伤害 | 部位倍率 | 设计意图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 横切三连 | 4/3/6 | 3/3/4 | 8/10/16 | 6/7/10 | 6/7/12 | 1.0 | 主力输出，第三段可接见切 |
| 见切（完美闪避反击） | — | 3 | 10 | 8 | 18 | 1.5 | 无敌帧内被命中即进入 8 tick 反击窗，成功时回 15 耐力 |
| 居合拔刀 | 收刀 10 + 蓄力 0–30 | 5 | 20 | 25 | 14/20/28 | 1.2 | 高伤单段，蓄满带 4 格突进 |
| 燕返（后撤回身斩） | 3 | 4 | 12 | 12 | 9 | 1.0 | 位移拉开距离，可躲践踏 |

### 3.4 青铜大钺（4 招）

| 招式 | 前摇 | 判定 | 后摇 | 耐力 | 伤害 | 部位倍率 | 设计意图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 三段蓄力重斩 | 8/11/14 | 6/7/8 | 18/22/28 | 20/28/35 | 12/22/38 | 1.6（对部位） | 破部位主力，满蓄带霸体 |
| 横扫 | 6 | 5 | 16 | 14 | 10 | 0.9 | 清小怪 / 打断前摇（可打断点由 Boss 招式表决定） |
| 完美格挡 | 窗口 0–6 tick | — | 10 | 8 | — | — | 成功后 Boss 硬直 20 tick + 玩家回 20 耐力；常态格挡减伤 70%，耗耐力 8/tick |
| 碎岩震击 | 10 | 6 | 24 | 22 | 16（AoE 6 格） | 1.3 | 对「前肢」有额外 1.5×，鼓励针对性破部位 |

### 3.5 耐力

- 上限 100；停止消耗 1 秒后开始回复，先以 4 点/秒回到 60，之后以 2 点/秒回满（鼓励管理而非无脑刷）。
- 消耗表见上两表；耐力不足时**不允许进入** `WINDUP`（服务端拒绝 + 客户端播「气力不足」提示音）。
- 耐力归零不会直接惩罚，但格挡状态下耐力归零 → 破防 `HITSTUN 30 tick`（大钺的核心风险点）。
- 承载方式：见 §5.2；服务端为真值，客户端做展示用预测（本地先扣，服务端包到了再校正）。

### 3.6 三个防御判定的实现链

| 判定 | 服务端拦截点 | 处理顺序 |
| --- | --- | --- |
| 闪避无敌帧 | `LivingAttackEvent`（或 `LivingHurtEvent`） | 玩家处于 `DODGE` 且 `dodgeTick <= 4` → `event.setCanceled(true)`，标记 `iframedThisHit` |
| 见切成功 | 同上 + 状态机标记 | 取消伤害后，若当前为 `DODGE` 且窗口内 → 置 `MIKIRI_WINDOW`（8 tick），允许接反击；同一 tick 只允许触发一次 |
| 完美格挡 | `LivingAttackEvent` | `GUARD` 且 `guardTick <= 6` 且来袭方向与视线夹角 < 60° → 取消伤害 + 给 Boss 施加硬直 + 反伤（可为 0）+ 播弹反特效 |
| 普通格挡 | `LivingHurtEvent` | 伤害 ×0.3，按伤害扣耐力，耐力不足则破防 |

注意：`LivingAttackEvent` 是「是否命中」层，`LivingHurtEvent` 是「伤害数值」层，`LivingDamageEvent` 是「最终扣血」层。护盾/无敌/弹反放前两层，数值修正放第三层，避免互相覆盖。

### 3.7 关键决策 D4：服务端/客户端职责

| 方案 | 做法 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| A. 纯服务端权威，客户端零预测 | 按下 → 发包 → 服务端跑状态机 → 回包播动画 | 绝不出错、防作弊最彻底 | 150 ms 下「按下到动」明显迟滞，动作游戏不可接受 | 不可单用 |
| B. 客户端预测 + 服务端裁定 | 客户端立刻进 `WINDUP` 播动画；同时发包；服务端裁定后回 `ActionFeedbackPacket`（接受/拒绝/起始 tick） | 手感即时，作弊面可控（所有数值仍服务端算） | 需要处理「预测与实际不一致」的回滚（被拒时强制回 IDLE + 抖动） | **推荐** |
| C. 客户端权威（客户端算命中并上报） | 客户端判定命中，上报伤害 | 延迟最低 | 完全可作弊；多人下不同步 | 禁止 |

推荐 B，并明确三条纪律：
1. **客户端永远不发送「我打中了谁」**，只发「我按了什么」。
2. 服务端对每个动作包做**频控**：同一玩家动作间隔 < 2 tick 直接丢弃；单位时间动作数超阈值记日志。
3. 预测失败必须有可见反馈（音效 + 动画中断），否则玩家会以为掉帧。

### 3.8 输入延迟与宽容策略

- 服务端在收到 C2S 动作包后的**同一 tick 内**开始 `WINDUP`（不要等下一 tick），把 RTT 的可见影响压到「动画晚到」而不是「判定晚到」。
- 判定用服务端当前位置 + 服务端记录的朝向，但**允许 1 tick 的位置回退容差**：以玩家上报的 `clientTick` 与服务器 tick 的差值，回溯其历史位置（保存最近 10 tick 的位置环）做判定，减少「我明明在范围内却没打中」。
- 反向（Boss 打玩家）不做回退，一律以服务器位置为准，避免玩家靠延迟躲伤害。
- 设上限：容差最多回退 100 ms，超过则按当前判定。这样高延迟玩家不会变成「无敌/超远攻击」。

### 3.9 玩家武器动作 = 最高风险项

1.20.1 没有任何「玩家骨骼动画」的原生机制。三条路线：

| 方案 | 说明 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| A. 自研 `ModelPart` 关键帧（第三方渲染） | 在 `RenderPlayerEvent.Pre` 里对 `PlayerModel` 的头/臂/躯干施加旋转/位移，按 tick 插值；第一人称另用 `RenderHandEvent` 做手部与武器偏移 | 零额外依赖；只影响自己模组的两把武器；兼容皮肤/护甲；工作量可控（8 招 × 4–6 个关键帧） | 只能「摆姿势」，做不出流畅的全身位移与武器轨迹；与「动作类模组」同装时可能互相覆盖 | **MVP 推荐** |
| B. GeckoLib 替换原版实体渲染（`GeoReplacedEntity`） | 用 GeckoLib 渲染整个玩家，动画用 BlockBench 做 | 动画质量最高，与 Boss 同一工作流 | 需要做完整玩家骨骼（皮肤 UV、护甲层、手持物、披风全要自己贴）；**与皮肤/护甲/其他外观模组冲突概率高**；第三人称视角之外还要单独处理第一人称 | 中后期评估，仅当 A 的质量不达标 |
| C. 引第三方玩家动画库 | 如 `playerAnimator` / Zigy's Player Animator API（1.20.1 有 Forge 构建，支持服务端触发） | 现成的第三人称身体动画，服务端可触发 | 又一个硬依赖；需要美术按它的 JSON 格式做动画；与 GeckoLib 工作流不统一；1.20.1 版本活跃度需核实 | 备选，若 A 效果不佳则优先于 B |

推荐：**A 起步**，把「武器本体的挥砍轨迹」用 GeckoLib 的 `GeoItem`（武器模型带自身动画 + 拖尾）承担，把「身体姿势」用 A 承担。这样 80% 的观感来自武器与特效，风险留在姿势层。

### 3.10 需要的 Forge 事件清单（玩家侧）

| 事件 | 用途 |
| --- | --- |
| `PlayerInteractEvent.LeftClickBlock/RightClickBlock/RightClickItem` | 拦截左/右键，转成动作输入 |
| `AttackEntityEvent` | 拦原版近战，转交状态机 |
| `PlayerInteractEvent.EntityInteract` | 剥取交互 |
| `LivingAttackEvent` | 无敌帧、格挡、见切判定 |
| `LivingHurtEvent` / `LivingDamageEvent` | 减伤、最终数值修正 |
| `LivingKnockBackEvent` | 自定义击退 |
| `PlayerTickEvent` | 状态机 tick（服务端 Phase.END） |
| `PlayerEvent.Clone` | 死亡/换维度后复制 Capability |
| `PlayerEvent.StartTracking` | 新玩家进入视野时补发该实体的一次性状态 |
| `PlayerChangedDimensionEvent` | 中断状态机、清理临时数据 |
| `EntityAttributeModificationEvent` | 玩家血量/耐力相关属性扩展 |

---

## 4. 怪物 AI

### 4.1 关键决策 D5：AI 基类与调度

| 方案 | 说明 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| A. 纯原版 `Goal` 系统 | 每个招式一个 `Goal`，靠 `canUse` 抢锁 | 与 `PathfinderMob` 天然一致，代码量小 | `Goal` 每 tick 轮询 `canUse`，难以表达「前摇不可打断」「阶段过场」「部位状态改变招式池」；多 Goal 抢锁会导致动画/动作抖动；招式间无法做统一冷却与权重 | 不采用 |
| B. 完全自研（`Mob` 不用 Goal） | 自己写移动、寻路调用、视线 | 完全可控 | 要自己处理寻路失败、卡墙、掉落、卡船等海量边界；`PathNavigation` 仍需手动驱动 | 不采用 |
| C. **混合：`PathfinderMob` 打底 + 自研招式调度器** | 只保留少量 `Goal`（`FloatGoal` 不要、`LookAtPlayerGoal`、`RandomStrollGoal` 关闭、`HurtByTargetGoal`、`NearestAttackableTargetGoal`），招式由自定义 `BossBrain` 在 `customServerAiStep()` 里单向 tick | 移动/寻路/物理/目标选择全部复用原版；招式时序自己说了算 | 需要 discipline：招式期间必须 `getNavigation().stop()` 并锁 `lookControl` | **推荐** |

`BossBrain` 的单向 tick 结构（伪代码级，非正式实现）：

```
tick():
  cooldownMap.tickDown()
  if 当前招式 != null:
      if 招式.tick() 结束 -> 进入 recovery -> 清空
      return                     # 招式期间完全接管
  if 阶段转换待执行: 播放过场; return
  if 硬直 > 0: 硬直--; return
  候选 = 按 距离/阶段/部位存活/冷却 过滤并加权
  若 手上有目标 且 候选非空 且 全局攻击间隔到了: 选招并启动
  否则: 让 Goal 层做位移（接近/环绕）
```

### 4.2 状态与阶段

| 状态 | 触发 | 行为 |
| --- | --- | --- |
| `IDLE` | 无目标 | 巡视、嗅探动画 |
| `CHASE` | 有目标且距离 > 招式射程 | 交给 `Goal` 移动；Boss 步频慢、转向慢，给玩家侧身空间 |
| `WINDUP` | 选招完成 | 锁移动、播预警（红线/音效/地面裂纹粒子），此时是玩家的进攻窗口 |
| `ACTIVE` | 判定帧 | 结算伤害/吸力/位移 |
| `RECOVERY` | 判定结束 | 大硬直，玩家的主要输出窗 |
| `STAGGER` | 部位破坏 / 完美格挡 / 累计失衡 | 20–40 tick 无动作，可被追打 |
| `PHASE_TRANSITION` | HP 跨过 66% / 33% | 3 秒过场：无敌（重写 `isInvulnerableTo`）、清空招式、播咆哮、重置部分部位状态 |
| `DEAD` | HP ≤ 0 | 转入可剥取的尸体形态 |

阶段（饥 / 飨 / 殍）差异建议做成「招式池 + 参数」而非三套代码：

| 阶段 | HP | 招式池变化 | 参数变化 |
| --- | --- | --- | --- |
| 饥（100–66%） | — | 吞山、齿咬、践踏 | 移动速度 1.0，攻击间隔基准 60 tick |
| 飨（66–33%） | — | + 腋瞳凝视；吞山吸力增强 | 速度 1.15，间隔 50 tick，新增「二连招」 |
| 殍（33–0%） | — | 全招式；咆哮改为全场持续 debuff | 速度 1.3，间隔 42 tick，`RECOVERY` 缩短 20%（更凶） |

### 4.3 招式 → 部位映射（设计接口，待产品确认）

| 招式 | 关联部位 | 部位破坏后的变化 | 判定形态 |
| --- | --- | --- | --- |
| 吞山 | 无（躯干） | — | 前方 120° 扇形吸力 + 收尾咬合 |
| 腋瞳凝视 | 腋瞳 | 伤害 −40%，预警时间 +20 tick（更好躲） | 直线/锥形凝视光束，需持续暴露 |
| 青铜齿咬 | 青铜齿 | 伤害 −40%，附带「破甲」移除 | 近距扫掠盒 |
| 前肢践踏 | 前肢 | 范围 −30%，不再产生击退 | 圆形 AoE + 震波 |
| 暴食咆哮 | 无 | — | 全场，施加「饥饿」debuff / 招小怪 |

这条映射同时给玩家提供了「打哪里 → 少受什么苦」的清晰策略，是本作的核心设计支点，建议保留。

### 4.4 选招权重（初始值）

权重 = 基础权重 × 距离系数 × 阶段系数 × 冷却系数 × 重复惩罚

| 招式 | 基础 | 有效距离 | 备注 |
| --- | --- | --- | --- |
| 齿咬 | 1.0 | 0–6 格 | 近身惩罚 |
| 践踏 | 0.9 | 0–8 格 | 破前肢后降到 0.5 |
| 吞山 | 0.7 | 6–16 格 | 拉近手段 |
| 凝视 | 0.8 | 8–24 格 | 阶段 2 起 |
| 咆哮 | 0.4 | 全场 | 只在阶段切换 / 玩家聚集时 |

- 每个招式独立冷却（12–40 tick），最近 2 次用过的招式权重 ×0.4，避免连续同一招。
- 玩家站位：若 3 人以上都在 Boss 背后，权重偏向「横扫 / 践踏 / 转身咆哮」，避免玩家「站背面白打」。

### 4.5 硬直与「可打断」设计

- 每个招式的 `WINDUP` 有一个 `interruptThreshold`（累计伤害阈值），超过则进入 `STAGGER`（例如 40 点伤害）。大钺的横扫作为「打断技」对阈值伤害 ×2。
- 部位破坏必定触发 `STAGGER`（40 tick），这是玩家最爽的正反馈。
- 完美格挡触发 `STAGGER`（20 tick）。
- 硬直期间 Boss 仍有碰撞体积与朝向，不再选招。

### 4.6 仇恨与多目标

- 每 20 tick 重评一次目标：`score = 60 × 伤害贡献占比 + 40 × (1 - 距离/40) + 随机 ±10`，且「最近 200 tick 内未被选中」的玩家 +15，防止单点锁死。
- 近战范围判定用「当前目标 + 所有玩家」双通道：招式命中不限目标，避免「只打 T」的呆板感。
- 不要用原版 `NearestAttackableTargetGoal` 独占目标，它不会考虑伤害贡献；只在无目标时用它兜底。

### 4.7 数值缩放（2–4 人）

| 玩家数 | HP 倍率 | 部位 HP 倍率 | 攻击间隔 | 说明 |
| --- | --- | --- | --- | --- |
| 1 | 1.0 | 1.0 | ×1.0 | 基准 |
| 2 | 1.55 | 1.5 | ×0.95 | — |
| 3 | 2.05 | 1.9 | ×0.9 | — |
| 4 | 2.55 | 2.3 | ×0.85 | 人数多时略微加快节奏，避免「木桩」 |

倍率在 Boss 生成时按在线人数快照写入实体 NBT，中途加入/退出不重算（否则会出现在战斗中途血量跳变）。

### 4.8 竞技场

- MVP 用**主世界固定结构**（数据包 `worldgen/structure` + `.nbt` 结构文件），避免自研 `ChunkGenerator` 的风险。
- 中后期可选独立维度（数据包 `dimension` + `dimension_type` 即可，无需写代码），便于隔离天气、刷怪与掉落。
- 场地设计硬约束：单层开阔、无 1 格宽通道、无水生区域（大体积 Boss 寻路易失败）、边缘有物理围栏 + 出界 3 秒后持续伤害。
- Boss 的 `PathNavigation` 建议：`setCanFloat(false)`、`setAvoidWater(true)`、`setMaxFallHeight` 限制、`maxUpStep` 至少 1.0（否则被 1 格台阶卡死）。

---

## 5. 联机同步

### 5.1 分层原则

| 数据类型 | 载体 | 理由 |
| --- | --- | --- |
| 位置、朝向、速度、血量 | **原版实体追踪**（默认） | 已被优化，勿重复造 |
| 战斗状态（Boss 阶段/当前招式/部位 mask；玩家动作/蓄力段） | **`SynchedEntityData`** | 自动随实体追踪同步，无需写包；仅变更项发包 |
| 一次性事件（伤害数字、部位破坏、弹反成功、过场、任务同步） | **`SimpleChannel` 自定义包** | 需要附带上下文（数值、方向、来源玩家） |
| 静态配置（招式表、掉落表） | **数据包 JSON** | 可热调，不进网络 |

### 5.2 关键决策 D6：状态同步载体

| 方案 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- |
| A. 全用 `SynchedEntityData` | 零包代码；自动处理追踪范围、新玩家加入 | 每实体最多若干 accessor；只能放基础类型；无「一次性事件」语义（值相同时不重发） | **主力**，用于持续状态 |
| B. 全用自定义包 | 灵活、可带复杂结构 | 要自己处理「谁在追踪范围内」「玩家中途加入」「断线重连」，容易漏发 | 仅用于一次性事件 |
| C. 声明的「服务端触发动画」API（GeckoLib `triggerAnim`） | 动画同步几乎零成本 | 动画与状态耦合；重连后需重放；不作为战斗真值 | 作为**表现层**补充，状态仍走 A |

推荐 A+C+B 分层：A 存状态 → 客户端读状态播动画（主路径）；C 只在「同一状态需要重播动画」时用；B 发一次性事件。

`SynchedEntityData` 使用约束：
- 只用 `BYTE` / `INT` / `FLOAT` / `BOOLEAN` / `STRING` 等内置序列化器，不自定义序列化器。
- accessor 在类加载早期 `defineId`，数量精简（Boss 建议 ≤ 8 个：phase、actionId、actionTick、partMask、staggerTick、targetId、hpSync 不需要）。
- **注意**：`SynchedEntityData` 只在实体被追踪时同步；玩家实体的 data 也会同步给其他玩家（可用于武器状态，但要评估信息暴露不值得）。

### 5.3 包设计（`SimpleChannel`）

| 方向 | 包 | 字段 | 频率 |
| --- | --- | --- | --- |
| C2S | `PlayerActionPacket` | actionId(byte)、weaponSlot(byte)、seq(int)、clientTick(int) | 每次输入，约 2–5/s |
| C2S | `ChargeReleasePacket` | chargeStage(byte)、holdTicks(short) | 松手时 |
| C2S | `LootInteractionPacket` | 目标实体 id、部位 id、进度 tick | 剥取期间 4/s |
| S2C | `ActionFeedbackPacket` | playerId、actionId、result(ACCEPT/REJECT/STAMINA/SILENCED)、serverStartTick | 每次动作 |
| S2C | `DamageNumberPacket` | entityId、partId、amount、kind | 每次命中，峰值约 10/s/人 |
| S2C | `PartBreakPacket` | entityId、partId、direction | 极少 |
| S2C | `CombatFxPacket` | 类型（弹反/见切/破防/震屏）、位置、强度 | 事件型 |
| S2C | `QuestSyncPacket` | 任务 id、进度、状态 | 低频（≤1/s） |

实现要点：
- 频道版本号写死常量，客户端与服务端不一致时直接拒绝连接（`NetworkRegistry.newSimpleChannel` 的 `versionPredicate`）。
- 用 `PacketDistributor.sendToServer(...)` / `sendToPlayersTrackingEntity(entity, ...)`，只在必要处用 `ALL`。
- 编码解码里只放基础类型与 `FriendlyByteBuf`，不要直接序列化 `ItemStack`（除非用 `writeItemStack`/`readItemStack`）。
- 每个处理器里做**服务端校验**（玩家在线、实体存活、距离、状态合法），并在 `enqueueWork` 里切回主线程执行世界操作。

### 5.4 带宽估算（4 人）

- 位置同步：原版每 tick/每实体，Boss 1 个实体，可忽略。
- 动作包：4 人 × 5/s × ~20 B ≈ 400 B/s。
- 事件包：峰值 40 包/s × 4 接收者 ≈ 160 包/s，仍是 KB/s 级。
- 结论：**带宽不是瓶颈**，瓶颈是「包处理逻辑是否在主线程做重活」与「是否有每 tick 发包的坏习惯」。禁止每 tick 发包同步位置或血量。

### 5.5 延迟补偿（明确边界）

| 场景 | 策略 |
| --- | --- |
| 玩家攻击 → 命中 Boss | 服务端判定；允许 1 tick（≤100 ms）位置回退容差；角度宽容 1.25 倍 |
| Boss 攻击 → 命中玩家 | 不做回退，纯服务端位置；但预警时间 ≥ 18 tick，给足反应窗 |
| 闪避/格挡 | 以服务端状态为准；客户端的 `DODGE` 预测在服务端确认前也接受（宽容 2 tick），防止「我先按了却被打」 |
| 蓄力段数 | 客户端上报 + 服务端按时长校验（`holdTicks` 与服务器记录差值 > 10 tick 则采信服务器） |

### 5.6 存档与持久化

| 数据 | 载体 | 注意 |
| --- | --- | --- |
| Boss 阶段、部位 HP、招式冷却 | 实体 NBT（`addAdditionalSaveData`） | 区块卸载/重载后必须完整恢复 |
| 玩家武器熟练度、耐力上限、已解锁招式 | Player Capability（`AttachCapabilitiesEvent<Entity>` + `INBTSerializable<CompoundTag>`） | 必须监听 `PlayerEvent.Clone` 复制（`wasDeath` 分支决定是否保留） |
| 任务进度、榜单 | `SavedData`（`level.getDataStorage().computeIfAbsent`） | 存在主世界；跨维度需从 `ServerLevel` 取 overworld |
| 世界级配置（已击杀次数） | `SavedData` | 不要用静态变量 |

Capability 是 1.20.1 Forge 的正确做法（Attachment 类型 API 是 1.20.5+/NeoForge 才有），不要照抄新版教程。

### 5.7 死亡、掉线与重连

- 玩家死亡：状态机强制 `IDLE`，清空蓄力/格挡；Capability 按设计保留（猎人类游戏建议保留熟练度、清空临时 buff）。
- 断线重连：`SynchedEntityData` 会自动补发全量，因此**只要状态都在 data 里，重连就不需要额外逻辑**——这是选 A 的关键理由。
- Boss 战中途所有人离开：Boss 保留在世界上，`setPersistenceRequired`；可选 10 分钟无玩家则重置到阶段入口（避免残留残血 Boss）。

---

## 6. 性能

### 6.1 预算

| 指标 | 目标 | 上限（红线） |
| --- | --- | --- |
| 专用服务器 TPS | 20.0 | ≥ 19.5（4 人 + Boss 战） |
| 模组占用 MSPT | < 4 ms | 8 ms |
| 客户端帧率（中端独显，1080p） | 60 | ≥ 45（Boss 战全特效） |
| 战斗区常驻实体 | < 20 | 40 |
| 同步包 | < 60 包/s/客户端 | 120 |
| 单帧新增粒子 | < 300 | 800 |
| Boss 骨骼数 | 60–90 | 120 |

### 6.2 逐项要点

| 项 | 做法 |
| --- | --- |
| 实体数量 | 5 招里最多 1 招招小怪（≤4 只），且小怪 20 秒后自动消失；不要做「持续刷怪」 |
| 部位 | 用方案 B（不占实体槽）；若用 C（代理实体）则同屏实体 +6，需重新评估 |
| 动画 | 缓存 `RawAnimation`（每次 `new` 会产生垃圾）；缓存 `GeoBone` 引用；`getBone()` 内部是 map 查找，不要每帧按名调用 |
| 判定扫描 | `level.getEntitiesOfClass` + 严格 AABB + 类型白名单；active 帧每 2 tick 采样一次；用 `EntityType` 判断而非 `instanceof` 链 |
| 粒子 | 关键：**不要服务端逐颗发包**。用「动作 id → 客户端本地生成粒子/拖尾」；必须服务端发时用 `sendParticles` 的 count 参数一次发一组 |
| 寻路 | 大体积 Boss 每 10 tick 才重新计算一次路径（`getNavigation().recomputePath()` 限频）；场地开阔；关闭避水/避日 |
| 渲染 | Boss 贴图 ≤ 2048×2048；`shadowRadius` 与碰撞箱匹配；远处（> 64 格）用 `shouldRenderAtSqrDistance` 剔除 |
| 追踪范围 | Boss `clientTrackingRange(10)`；小怪 4；不要让全服玩家都收 Boss 包 |
| HUD | 耐力条走 `RenderGuiEvent.Post` 自绘，避免每帧 `Component` 拼接 |

### 6.3 1.20.1 已知限制（必须提前接受）

1. **主线程单线程 tick**：所有伤害结算、寻路、AABB 都在主线程，没有并行化空间。
2. **`invulnerableTime` / `lastHurt` 规则**：多段攻击、多部位同时命中会被吞，必须用自定义伤害类型或结算层处理（§3.1）。
3. **`Entity#hurt` 的「伤害 >= 上次」判定**：小数值连击（如 3 点 ×3）容易被判为无效，武器数值设计要避免过小单段。
4. **玩家血量 20**：猎人游戏需要 40–60，用 `EntityAttributeModificationEvent` 加 modifier；注意「回血药/食物」的数值随之失衡，需要单独调。
5. **原版护甲上限 30**：不要试图靠护甲叠减伤，减伤走自定义计算。
6. **玩家无动画系统**：见 §3.9。
7. **`PartEntity` 的命中性不确定**：见 §2.4。
8. **实体跟踪与 `updateInterval`**：Boss 若设 `updateInterval=2`，远处观感略卡，需实测取舍。
9. **`ServerBossEvent` 只能有一个可见 Boss 血条**：多 Boss 场景（未来）要自己做 UI。

### 6.4 压测方法

- 本地起专用服务器 + 4 个客户端（或 4 个假人 mod），Boss 战全程录 `debug` 级 tick 时间（`/forge tps`、Spark profiler）。
- 单独测三个极端：全屏粒子 + 4 人同时满蓄力 + 部位全破瞬间；这是唯一可能出现明显卡顿的时刻。
- 客户端用 Spark 看渲染线程，重点看 GeckoLib 的 `GeoRenderer` 与粒子系统占比。

---

## 7. 推荐架构

### 7.1 分层

```text
┌──────────────────────────── 客户端（client/）────────────────────────────┐
│ 渲染：GeoEntityRenderer / GeoItemRenderer / 玩家姿势层(ModelPart)        │
│ 表现：动画控制器(读 SynchedEntityData) / 粒子 / 拖尾 / 屏幕震动          │
│ 输入：按键映射 → 发送 PlayerActionPacket（只发意图）                     │
│ UI：耐力条、Boss 阶段提示、伤害数字、任务榜                             │
└───────────────▲───────────────────────────────┬─────────────────────────┘
                │ SynchedEntityData(状态)        │ SimpleChannel(事件/输入)
┌───────────────┴───────────────────────────────▼─────────────────────────┐
│                          服务端（server，真值）                          │
│  combat/  PlayerCombatState（状态机、耐力、判定帧）                      │
│  combat/  HitResolver（扫掠 AABB、部位求交、伤害类型）                   │
│  entity/  TaotieEntity + BossBrain（阶段、选招、硬直、部位）             │
│  quest/   QuestService（接榜、追踪、结算）                               │
│  data/    Capability（玩家）/ SavedData（世界）                          │
└─────────────────────────────────────────────────────────────────────────┘
                │
        数据包 JSON（hunt/ 招式表、damage_type/、loot_tables/、recipes/）
```

### 7.2 模块职责（谁负责什么）

| 模块 | 职责 | 禁止 |
| --- | --- | --- |
| `combat/PlayerCombatState` | 单玩家状态机、耐力、动作冷却 | 不直接算伤害 |
| `combat/HitResolver` | 几何求交、命中最优部位、伤害类型组装 | 不含状态判断 |
| `combat/WeaponProfile` | 招式表（tick/耐力/倍率），数据驱动 | 不含逻辑 |
| `entity/BossBrain` | 选招、阶段、硬直、招式执行 | 不做渲染 |
| `entity/PartState` | 部位 HP、破坏、同步字段 | 不做表现 |
| `net/` | 包定义与校验 | 不含业务规则 |
| `client/` | 一切视觉与输入 | 不写世界状态 |

### 7.3 数据驱动约定

| 文件 | 内容 |
| --- | --- |
| `data/<modid>/hunt/taotie.json` | 阶段阈值、招式池、每招 tick/伤害/判定形态/部位倍率、冷却 |
| `data/<modid>/hunt/weapons/hengdao.json`、`bintongdayue.json` | 招式表：前摇/判定/后摇/耐力/伤害/位移/取消窗口 |
| `data/<modid>/damage_type/*.json` | 自定义伤害类型（`scaling`、`exhaustion`、`bypasses_*` tag） |
| `data/<modid>/loot_tables/hunt/taotie_*.json` | 按部位分表 |
| `data/<modid>/recipes/`、`tags/` | 锻造与材料标签 |

好处：数值调整不需要重编译，产品/策划可以直接改 JSON；但要加一条加载期校验（字段缺失直接抛错并写明文件），否则会出现「静默使用默认值」的调试地狱。

### 7.4 关键接口约定（伪代码）

```text
interface CombatAction {
    int windupTicks(); int activeTicks(); int recoveryTicks();
    int staminaCost();
    boolean canCancelAt(int tick);        // 取消窗口
    void onStart(ServerPlayer p, PlayerCombatState s);
    void onActiveTick(ServerPlayer p, int tick);  // 由 HitResolver 结算
    void onEnd(ServerPlayer p, boolean interrupted);
}

interface HitShape {                                    // 判定形态
    boolean intersects(AABB sweptWeaponBox, PartBox part);
    Vec3 closestPoint(Vec3 from);
}

record PartBox(int partId, AABB worldBox, float damageMultiplier, boolean broken);

interface BossPhase {
    int hpThresholdPercent();
    List<MoveId> movePool();
    float speedMultiplier(); int attackIntervalTicks();
}
```

这些接口就是给全栈开发的契约：状态机只认 tick 与耐力，命中只认几何，Boss 只认阶段与冷却，三者互不依赖。

---

## 8. MVP 实现路径

### 8.1 先做四个技术验证（spike，必须先于业务开发）

| Spike | 要回答的问题 | 通过标准 | 不通过的退路 |
| --- | --- | --- | --- |
| S1 部位命中 | 1.20.1 下 `PartEntity` 是否可被 AABB 查询/近战命中？ | 打不同部位能拿到不同 partId，日志可打印 | 走 §2.4 方案 B 自研解算（本来就推荐） |
| S2 玩家动作 | 用 `RenderPlayerEvent` + `ModelPart` 摆姿势，第三人称 4 人同屏是否可接受？ | 队友能看到你的挥刀动作，与持物/护甲不冲突 | 升级到 GeckoLib 替换实体，或引 playerAnimator |
| S3 动画+服务端 | GeckoLib 在 `runServer` 下不崩、`triggerAnim` 在 4 人下动作一致 | 专用服务器启动 + 4 客户端看到同一动画 | 改纯 `SynchedEntityData` 驱动动画状态机 |
| S4 状态同步 | 动作包在 150 ms 模拟延迟下的手感 | 输入到动画 < 1 帧延迟，判定不误判 | 调整预测策略与宽容窗 |

Spike 结论必须写回本文件（附实测数据），作为后续开发的基线。

### 8.2 里程碑

| 阶段 | 目标 | 验收标准 |
| --- | --- | --- |
| M0 工程骨架 | MDK + GeckoLib + 专用服务器可启动；注册 1 实体 2 物品 1 频道 1 数据包 | `runClient` 与 `runServer` 均无崩溃；CI 能出 jar |
| M1 Boss 可战 | 饕餮实体、模型、idle/walk/1 招、部位盒可视化、伤害数字 | 4 人进世界能打死一只「只有 1 招」的饕餮 |
| M2 横刀闭环 | 横刀 4 招 + 耐力 + 闪避无敌帧 + 连招取消 | 单人可无伤遛死 M1 的 Boss；耐力条正确 |
| M3 完整 Boss | 5 招 + 3 阶段 + 3 部位破坏 + 硬直 + 阶段过场 | 一局 10 分钟以上；部位破坏有可见变化并削弱对应招式 |
| M4 大钺 | 三段蓄力 + 完美格挡 + 破防惩罚 | 弹反成功可打断 Boss 前摇；蓄力段数与伤害正确 |
| M5 循环闭环 | 接榜 → 追踪 → 结算 → 剥取（分部位掉落）→ 回村锻造 → 再接榜 | 单机完整跑通 3 个循环，存档重启不丢进度 |
| M6 联机加固 | 4 人压测、延迟模拟、异常处理（中途退出/死亡/重连） | 4 人 150 ms 下 TPS ≥ 19.5；无幽灵部位/卡状态 |

注意 M1→M2 的顺序：先把 Boss 做出来，武器才有靶子；但 M1 的「1 招」必须包含完整的 windup/active/recovery 时间轴，否则后面要重写。

### 8.3 明确延后

- 远程武器、投射物与部位命中（需要自定义射线，工作量独立）。
- 独立维度与自研地形生成。
- 多 Boss 与 Boss rush。
- 附魔/药水与本作数值的兼容。
- 移动端与手柄适配。

---

## 9. 风险清单

| # | 风险 | 概率 | 影响 | 缓解 | 验证方式 |
| --- | --- | --- | --- | --- | --- |
| R1 | 玩家第三人称动作效果不达标 | 高 | 高（核心手感） | 先做 S2 spike；武器本体动画承担观感；必要时引库 | 4 人实机观感评审 |
| R2 | 部位命中判定不准/打不中 | 中 | 高 | 自研解算（方案 B）为主，`PartEntity` 仅为可读体 | S1 + 命中可视化调试（画部位盒） |
| R3 | 多段连击被 `invulnerableTime` 吞伤害 | 高 | 中 | 自定义伤害类型 + 结算层清理；数值不要过小 | 连招打木桩逐段打印伤害 |
| R4 | GeckoLib 4.x API 与旧教程不符 | 高 | 中 | 只认 4.7.x 官方 wiki/javadoc；锁定版本 | 编译即暴露 |
| R5 | 专用服务器因客户端类崩溃 | 中 | 高 | `runServer` 纳入每次提交的冒烟测试 | CI |
| R6 | 动画时长与判定时间轴错位 | 高 | 中 | tick 常量集中管理 + 加载期校验 | 自动日志比对 |
| R7 | 大体积 Boss 寻路卡死 | 中 | 中 | 场地开阔、限频重算、`maxUpStep`/避水配置 | 竞技场跑 20 次巡逻 |
| R8 | 150 ms 下动作手感差 | 中 | 高 | 客户端预测 + 同 tick 起手 + 宽容窗 | S4 + 网络模拟 |
| R9 | 共享 `GeoModel` 导致部位视觉串实体 | 中 | 低 | 优先换贴图；改骨骼必须每帧重置 | 同屏 2 只 Boss 截图 |
| R10 | 阶段过场被打断/无敌被绕过 | 低 | 中 | 重写 `isInvulnerableTo` 覆盖全部伤害源 | 过场中用全伤害类型测 |
| R11 | 数值曲线撑不住 20–30 分钟 | 中 | 中 | 数据驱动，快速试错；3 段过场 + 追踪环节控节奏 | 计时测试 10 局 |
| R12 | 玩家血量/减伤与食物药水冲突 | 中 | 低 | 单独调数值，禁用部分原版恢复手段 | 战斗内回血测试 |
| R13 | 任务/锻造内容量不足 | 中 | 中 | MVP 只做 1 条线，验证后再扩 | 产品验收 |
| R14 | 剥取尸体与掉落表交互出错（重复剥取） | 低 | 中 | 每部位一次性状态 + 服务端校验 | 4 人同时剥取测试 |

---

## 10. 需要实机验证的项（勾选清单）

| # | 验证项 | 结论/数据 | 状态 |
| --- | --- | --- | --- |
| V1 | Forge `1.20.1-47.4.x` + JDK 17 + ForgeGradle 6.0.x 能出可运行 jar | | ☐ |
| V2 | GeckoLib 1.20.1 具体可用版本号（4.7.1 或更高 Forge 构建） | | ☐ |
| V3 | `PartEntity` 在 1.20.1 是否可被近战/射线命中（S1） | | ☐ |
| V4 | `SynchedEntityData` 对玩家实体加 accessor 的可行性（耐力/武器状态） | | ☐ |
| V5 | GeckoLib `triggerAnim` 在多客户端下的一致性（S3） | | ☐ |
| V6 | `RenderPlayerEvent` 改 `ModelPart` 与护甲层/持物渲染的兼容（S2） | | ☐ |
| V7 | 自定义 `DamageType` + `bypasses_invulnerability` 是否足够绕过无敌帧；`bypasses_cooldown` 在 1.20.1 是否存在 | | ☐ |
| V8 | 150 ms 模拟延迟下的输入/判定手感（S4） | | ☐ |
| V9 | 4 人 + Boss 战专用服务器 MSPT 实测 | | ☐ |
| V10 | `ServerBossEvent` 与阶段变色、多人可见性 | | ☐ |
| V11 | 数据包 `dimension`/`structure` 在专用服务器加载正常 | | ☐ |
| V12 | Capability 在死亡/换维度后的复制与持久化 | | ☐ |
| V13 | 大体积 Boss 在目标竞技场的寻路成功率 | | ☐ |
| V14 | 部位破坏视觉（换贴图/隐藏骨骼）在同屏多实体下不串 | | ☐ |

---

## 11. 附录：参考来源

- Forge 1.20.1 下载与 MDK（47.2.0 RB / 47.1.x）— https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html
- Forge 47.4 发布说明（1.20.1 RB 4）— https://forums.minecraftforge.net/topic/154387-forge-474-minecraft-1201/
- GeckoLib 1.20.1 Forge 构建（4.4.x / 4.7.1）— https://www.curseforge.com/minecraft/mc-mods/geckolib/files/6309416
- GeckoLib Modrinth 版本与 Maven 坐标 — https://modrinth.com/mod/geckolib
- Parchment 映射接入 — https://parchmentmc.org/docs/getting-started
- Forge 多部件实体机制（`getParts` 语义：部件不存档、由宿主管理）— https://nekoyue.github.io/ForgeJavaDocs-NG/javadoc/1.18.2/net/minecraftforge/debug/entity/PartEntityTest.TestEntity.html
- 社区反馈：部件 `hurt` 不被调用 / `getEntities` 不含部件 — https://forums.minecraftforge.net/topic/103719-missing-multipart-entity-hooks/
- 伤害类型自 1.19.4 起为数据驱动 — https://docs.fabricmc.net/1.20.4/develop/entities/damage-types
- Zigy's Player Animator API（1.20.1 Forge，备选玩家动画方案）— https://modrinth.com/mod/playeranimatorapi/version/jXkAls1c

> 说明：本文件为架构评估，不含正式代码。§7.4 的接口为契约示意，具体签名以 1.20.1 实际映射为准；标注「待核实」的条目必须在 §8.1 的 spike 中给出实测结论后回填。
