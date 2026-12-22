# 《创世实验台：圣诞奇境》（Christmas Genesis Lab）— 产品与技术架构设计总纲 v1.0

> **目标赛事**：PICO × TRAE「圣诞空间奇境」MR 空间创作赛（同步对标 PICO Vibe Lab 上架标准）  
> **应用名称**：`创世实验台·圣诞奇境`（`Christmas Genesis Lab`）  
> **应用包名**：`com.genesislab.christmas`  
> **目标 SDK**：PICO Spatial SDK `6.3.4`（Android API 35, `arm64-v8a`, Kotlin `2.1.20`, AGP `8.13.2`, 100% SpatialUI, 0 Material）  
> **一句话定位**：**伸手在掌前精简星环抓取冰雪、松木、暖火与星光合成万物，让礼盒摆上你家的真实餐桌、小驯鹿和企鹅在客厅地板欢快奔跑、花环挂上墙面，最终把整间屋子变成漫天飘雪与极光笼罩的 MR 圣诞奇境。**

---

## 1. 从“桌面沙盘”进化为“全屋 MR 空间奇境”

与初代《创世实验台（Genesis Lab）》相比，本作完成四项代际跃升：

| 维度 | 初代《创世实验台》 | 本作《创世实验台：圣诞奇境》 |
| :--- | :--- | :--- |
| **空间形态** | 眼前 73cm 圆形桌面微缩岛屿沙盘 | **全屋 Room-Scale MR 空间**：工作台瘦身为胸前精简「元素星环」，所有合成物直接飞向并安家在用户真实的地板、桌面、墙面、天花板与空气中 |
| **房间感知与开箱体验** | 无房间感知，纯悬浮沙盘 | **零配置三层无感自愈空间映射（`ZeroSetupRoomTwin`）**：无需阻断式房间扫描向导！t=0s 即开即玩；后台静默接入 `PlaneTrackingManager`（24 类语义平面）+ `MeshTrackingManager`（实时 3D 网格与静态物理碰撞），随用户自然环顾自动把礼盒吸附到真实桌面、小动物放到真实地板奔跑、花环贴合真实墙面 |
| **交互体验** | 抓球合成 + 投入中心圆盘 | **手边磁吸炼金 + 全屋语义落位 + 二次轻拍/抓取互动**：合成物默认自动划出金雪弧线飞往最匹配真实家具/地板/墙面；同时支持直接点击或拖拽房间里的小驯鹿/企鹅/礼盒/圣诞树触发趣味动作与音效；单指针鼠标与真机裸手 100% 畅玩 |
| **氛围与声音** | 仅 9 种短促音效，静止时较安静 | **可开关温暖圣诞氛围 BGM**（八音盒 + 柔和马林巴 + 轻微壁炉暖意）+ **12 种原创圣诞交互音效** + 全屋多层次飘雪、冰霜空间网格微光、壁炉暖火与极光雪橇终幕（始终保持 `StageStyle.Mixed` 清晰透视，绝不遮死真房） |

---

## 2. PICO Spatial SDK 6.3 空间感知调研与“开箱即用”三层自愈方案

### 2.1 SDK 真实能力核验（基于 PICO Spatial SDK 6.3.4 官方文档与 API Reference）
1. **`PlaneTrackingManager`（语义平面检测 · 主力家具/墙地落位）**：
   - 进入 Full Space（`DefaultStage` + `pico.spatial.stage.style = 1` Mixed）且获批 `com.picovr.permission.SPATIAL_DATA` 后调用 `PlaneTrackingManager.start()`。
   - **同时支持“立取已有缓存”与“实时增量扫描”**：`loadAllAnchors()` 立刻返回系统已有平面，`anchorUpdates()` 随用户自然视线持续推送 `ADDED / UPDATED / REMOVED`。
   - 每个 `PlaneAnchor` 含单一精确语义 `SemanticLabelType`（`FLOOR`、`TABLE`、`CABINET`、`WALL`、`WINDOW`、`CEILING`、`SOFA`、`CHAIR`、`BED`、`DOOR` 等）、`PlaneOrientation`、`boundingBoxSize: Vector2`、`transform`、`vertices`、`indices`。
2. **`MeshTrackingManager`（实时空间网格 · 真实物理碰撞与冰霜覆雪）**：
   - `loadAllAnchors()` + `anchorUpdates()` 实时提供 `MeshAnchor`（逐顶点语义 + 3D 三角网格）。
   - 通过 `MeshResource.loadFromMeshAnchor(anchorUUID)` 构建静态网格碰撞体 `ShapeResource.createStaticMesh(mesh)`，并可切换半透明冰晶线框/微光霜花材质，让玩家一眼看见 MR 空间网格扫描在工作。
3. **`Stage` 坐标系基准**：
   - `Stage` 以用户脚底地面为原点 `y = 0`（+Y 向上，-Z 朝前，单位米），这意味着即使在第 0 秒尚未返回平面，应用已天然知晓地板高度 `y = 0`。

### 2.2 三层无感自愈空间映射（Zero-Setup Room Twin）
- **Layer 0 · 0 秒开箱底座（零等待、免扫描向导）**：
  - 启动即在用户面前胸腹舒适位（`y ≈ 1.12m, z ≈ -0.82m`）展开精简悬浮「冬青星环工作台」（外径仅 `0.50m`，绝不挡客厅视线），同时注册默认客厅空间代理（地板 `y = 0.0m`、`4.2m × 3.8m`；前方茶几桌面 `y = 0.48m, z = -1.65m`；左侧边几桌面 `y = 0.72m`；后方主墙 `z = -2.85m`；左侧窗墙 `x = -2.15m`；天花板 `y = 2.65m`），且**参数与 PICO 模拟器 `livingroom_day / livingroom_night` 真实客厅布局精细对齐**！
- **Layer 1 · 实时语义平面热接入（`PlaneTrackingManager`）**：
  - 启动后在后台非阻断申请 `SPATIAL_DATA` 权限；获批后自动 `start()` + `loadAllAnchors()` + 监听 `anchorUpdates()`。
  - 将收到的真实平面按语义归档为 `RoomSurface` 列表（`FLOOR`、`TABLE_LIKE`、`WALL_LIKE`、`WINDOW`、`CEILING`、`OBSTACLE`），并用 `root.convertPositionFrom / convertRotationFrom` 统一转换到 Stage 坐标。
  - **热迁移机制**：一旦收到真实 `TABLE` / `FLOOR` / `WALL` / `WINDOW` / `CEILING`，立即替换对应类型的 Layer 0 代理表面，并将已放置的物品与奔跑中的小动物平滑过渡吸附到真实表面（伴随一缕星雪微光），全程无弹窗、无打断！
- **Layer 2 · 实时空间网格（`MeshTrackingManager`）**：
  - 后台异步加载 `MeshResource.loadFromMeshAnchor(uuid)`，附加静态碰撞体供雪球/礼盒落点射线检测（`scene.rayCast`）；
  - 当用户合成「冰霜雪景」或打开右窗「空间扫描微光」开关时，在真实空间网格上以极低透明度（`opacity 0.14–0.28`）绘制柔和冰蓝/雪白微光霜网，既彰显硬核 MR 空间感知能力，又绝不遮挡真实家庭画面。

---

## 3. 精简工作台与全屋圣诞炼金图谱（32 元素 · 48 配方 · 100% 可达）

### 3.1 四大圣诞基础元素（常驻手边星环，随时可抓）
1. `snow`（冰雪 · 六角冰晶雪花球）
2. `pine`（松木 · 翠绿松针木核）
3. `flame`（暖火 · 琥珀壁炉火种）
4. `starlight`（星光 · 暖金圣诞星芒）

### 3.2 六大空间角色分类（`SpatialRole`）
每个合成出的圣诞元素都有明确的全屋空间落位行为（`RoomPlacementDirector`）：
- `INGREDIENT`（纯基础/中间炼金素材，留手边工作台方便继续合成，也可继续融合）：`snow`, `pine`, `flame`, `starlight`, `frost`, `wood`, `sugar`, `gingerbread`, `ribbon`, `bell`, `magic_dust`, `ice_crystal`
- `TABLE_PROP`（自动飞向并摆满真实 `TABLE`/`CABINET` 桌面，可点击互动）：
  - `cocoa`（热可可杯 · `flame + snow`）
  - `candle`（圣诞暖烛 · `flame + starlight`）
  - `gift_box`（红金礼盒 · `ribbon + wood` 或 `pine + starlight`）
  - `candy_cane`（拐杖糖罐 · `sugar + frost` 或 `cocoa + frost`）
  - `snow_globe`（微缩雪景水晶球 · `ice_crystal + snow`）
  - `gingerbread_house`（暖灯姜饼屋 · `gingerbread + gingerbread` 或 `gingerbread + flame`）
  - `music_box`（旋转圣诞八音盒 · `bell + starlight`）
- `FLOOR_CREATURE`（自动落到真实 `FLOOR` 地板多边形自主奔跑/跳跃/避障，可点击逗弄互动）：
  - `snowman`（蹦跳小雪人 · `snow + snow`）
  - `penguin`（围巾小企鹅 · `snow + pine`）
  - `reindeer`（红鼻小驯鹿 · `pine + flame`）
  - `arctic_fox`（星尾小雪狐 · `frost + starlight`）
  - `gingerbread_man`（奔跑姜饼人 · `gingerbread + starlight`）
  - `christmas_elf`（提灯圣诞小精灵 · `magic_dust + pine`）
- `FLOOR_LANDMARK`（立于客厅真实地板开阔处的大型圣诞地标）：
  - `xmas_tree`（客厅圣诞树 · `pine + pine`）
  - `glowing_tree`（星光大圣诞树 · `xmas_tree + starlight` 或 `xmas_tree + fairy_lights`）
  - `fireplace`（暖火圣诞壁炉 · `wood + flame` 或 `candle + wood`）
  - `santa_sleigh`（圣诞驯鹿雪橇 · `reindeer + wood` 或 `reindeer + starlight`）
- `WALL_DECOR`（自动沿法线贴合真实 `WALL` / `WINDOW` 墙面与窗面）：
  - `wreath`（冬青铃铛花环 · `pine + ribbon` 或 `pine + bell`）
  - `stockings`（壁炉暖红圣诞袜 · `ribbon + flame`）
  - `ice_window`（冰花圣诞魔法窗 · `ice_crystal + starlight`）
  - `fairy_lights`（全屋暖金彩灯串 · `candle + starlight`）
- `ROOM_ATMOSPHERE`（立即改变整间屋子的 MR 环境奇境状态）：
  - `snowfall`（全屋立体飘雪 · `frost + snow`）
  - `winter_wonderland`（全屋冰晶雪景 · `snowfall + ice_crystal` —— 激活真实房间地面雪堆、桌沿霜晶与 SpatialMesh 微光雪韵！）
  - `aurora`（圣诞极光天幕 · `snowfall + starlight` —— 天花板上方展开流动翡翠金粉极光！）
  - `santa_miracle`（圣诞奇境终幕 · `glowing_tree + santa_sleigh` 或 `aurora + glowing_tree` —— 全屋雪景 + 极光 + 圣诞老人驯鹿雪橇环屋飞行撒礼雨 + 圣诞终幕字幕与主旋律！）

> **空间成长 6 阶段里程碑（Room Wonderland Level 1/6 → 6/6）**：
> - Lv1：初见冬日（打开应用，手边精简星环就位）
> - Lv2：暖桌初饰（首个桌面礼盒/热可可/姜饼屋落上真实桌面）
> - Lv3：萌宠满地（首个小雪人/企鹅/驯鹿在真实地板奔跑）
> - Lv4：圣诞主场（圣诞树/壁炉立起、墙面挂起花环与彩灯）
> - Lv5：冰雪奇境（全屋漫天飘雪与冰晶雪景覆满家空间）
> - Lv6：圣诞奇迹（极光天幕 + 驯鹿雪橇环屋飞翔撒下星光礼雨）

---

## 4. 精简优雅的交互与 SpatialUI 架构

1. **视觉克制、把空间还给房间**：
   - 启动默认仅显示**胸前精简「元素星环工作台」** + 环下方小巧的 **Dock 控制条**（当前房间感知状态徽章、一键打开「图鉴」/「房间控制」、一键「30s 圣诞奇境演示」、静音开关、神谕提示按钮），**启动不弹满屏大窗挡住客厅！**
   - 两个按需开关的独立 Planar `WindowContainer`（100% SpatialUI `PicoTheme`，深松绿 × 暗夜金边 × 暖霜白玻璃美学，0 Material）：
     - `codex`（左侧按需打开，`360.dp × 420.dp`）：圣诞图鉴（按桌面/地面生灵/地标墙饰/全屋天象/素材分组，点一下即可把任意已发现元素召回手边星环，或再次往房间投放一份！）。
     - `room_panel`（右侧按需打开，`360.dp × 420.dp`）：房间空间感知面板（实时显示已识别的真实平面数/网格数/来源[真机/模拟客厅]、开启/关闭「空间网格霜花透视」、一键刷新扫描、雪景/极光氛围开关、最近合成手记、神谕分步提示、一键清空房间布置/重置存档）。
2. **双模丝滑操作（真机裸手 + 模拟器鼠标 100% 畅玩）**：
   - **手边合成**：单手拖拽元素球靠近磁吸连线松手合成；或单指针依次点选 A 球 → 点选 B 球飞合。
   - **全屋投放**：合成出空间产物后，自动在工作台上方璀璨旋转展示 0.8s，随后自动划弧线飞向最匹配的真实桌面/地板/墙面安家；期间或之后均可通过「重新摆放模式」点击房间任意目标表面重新定向放置，或直接点击已放置的小动物/礼盒/圣诞树触发趣味交互反馈（跳跃、转圈、爆彩星、闪灯、发声）！
   - **单一 `SpatialView` + 严格分块 `.pointerInput`**：Tap 与 Drag 绝对分开挂载，严格遵守 `snake_case` 实体命名、零每帧分配 ECS System、`@MainThread` 变更与完整 `onDispose` 资源清理。

---

## 5. 模块架构与蜂群并行边界

```text
app/src/main/java/com/genesislab/christmas/
├── Main.kt                                 # DefaultStage + 2 按需 Planar WindowContainer (codex / room_panel)
├── core/                                   # [Track A: 纯 Kotlin 领域层 + JUnit 4 全量测试]
│   ├── model/ChristmasModels.kt            # ElementDef, SpatialRole, RecipeDef, PlacedProp, RoomCreature, AtmosphereState, Snapshot
│   ├── alchemy/ChristmasCatalog.kt         # 加载 assets/data/christmas_recipes.json + 启动拓扑无环可达校验
│   ├── alchemy/ChristmasGameStore.kt       # 单一写入者状态机（合成/自动落位/房间交互/氛围/6阶段进度/独立演示会话）
│   ├── alchemy/ChristmasHintEngine.kt      # 分步神谕提示（永不剧透未解锁原料）
│   ├── room/RoomSurfaceModel.kt            # 纯 Kotlin 房间空间语义表、智能选位算法（桌面避重、地板多边形寻路边界、墙面法线贴合）
│   ├── persistence/ChristmasSaveRepo.kt    # 原子存盘（temp+rename+backup+resetGeneration）
│   ├── DemoDirector.kt                     # 30 秒圣诞奇境独立内存演示导演（不污染正式存档）
│   └── ChristmasRuntime.kt                 # 单例桥接与主线程状态分发
├── room/                                   # [Track B: PICO Sense 空间感知层]
│   ├── RoomSpatialManager.kt               # 三层无感自愈空间映射：SPATIAL_DATA 非阻断申请 + PlaneTrackingManager + MeshTrackingManager + 模拟客厅对齐兜底
│   └── SpatialMeshFrostRenderer.kt         # 真实 SpatialMesh 碰撞体构建 + 冰霜雪景/调试线框微光可视化
├── audio/                                  # [Track B: 音频引擎]
│   └── ChristmasAudioEngine.kt             # 可开关温暖圣诞循环 BGM（MediaPlayer/AudioTrack）+ SoundPool 12 种圣诞交互音效
├── spatial/                                # [Track D: ECS 3D 渲染、小动物巡游与全屋圣诞特效]
│   ├── SceneResourceRegistry.kt            # 共享 Mesh/Material/Shape 账本与严格 teardown
│   ├── WorkbenchRingView.kt                # 精简手边冬青星环 + 元素浮球 + 磁吸光弧 + 融合粒子爆发
│   ├── RoomWorldRenderer.kt                # 真实桌面摆件/客厅圣诞树与壁炉/墙面花环与魔法窗渲染 + 抛物线飞入动画 + 轻拍互动反馈
│   ├── FloorCreatureSystem.kt              # ECS 地面小动物巡游系统（驯鹿/企鹅/雪狐/雪人/姜饼人/精灵在真实地板多边形自主奔跑、跳跃、避障、被点时转头卖萌）
│   ├── RoomChristmasAtmosphere.kt          # 全屋立体飘雪、桌地积雪霜晶、全屋暖金灯串、天花板流动极光、圣诞老人驯鹿雪橇环屋飞翔与终幕字幕
│   ├── ChristmasSceneController.kt         # 场景总控：订阅 Store + RoomSpatialManager，驱动 ECS 与交互输入
│   └── ChristmasEcsSystem.kt               # 零每帧分配统一 ECS System
└── content/                                # [Track E: Stage 与精简 SpatialUI]
    ├── HomeStage.kt                        # DefaultStage + 唯一 SpatialView + 紧凑底部 Dock + 权限引导胶囊
    ├── windows/ChristmasTheme.kt           # 冬青暗夜玻璃美学 Token 与 100% SpatialUI 复用组件
    ├── windows/ChristmasCodexWindow.kt     # 左侧按需圣诞图鉴窗
    └── windows/ChristmasRoomWindow.kt      # 右侧按需房间空间控制、手记与神谕窗

tools/                                      # [Track C: 程序化 3D 资产与音频生成管线]
├── generate_christmas_models.py            # 纯 Python 标准库生成全部 ~30 个精致 PBR+自发光圣诞 GLB 2.0 资产
├── generate_christmas_audio.py             # 纯 Python 标准库合成 12 种圣诞 WAV 音效 + 1 条温暖圣诞八音盒循环 BGM
└── generate_christmas_icon.py              # 生成参赛/Vibe Lab 分层 3D 圣诞空间图标
```

---

## 6. 里程碑与验证纪律

1. **M0（脚手架与实测探针）**：完成工程配置、DevBox 远程构建、PICO 模拟器启动并验证 `PlaneTrackingManager` / `MeshTrackingManager` 在模拟器里的真实回调表现。
2. **M1（蜂群并行 Wave 1 · 3 路 Codex 并发）**：
   - **Worker A**：纯 Kotlin 领域层（`core/*` + `christmas_recipes.json` + 完整 JUnit 4 单元测试）
   - **Worker B**：PICO 空间感知层（`room/*`：`RoomSpatialManager` + `SpatialMeshFrostRenderer`）+ 圣诞音频引擎（`audio/*`）+ Python 音频合成脚本并产出全部 WAV/BGM
   - **Worker C**：全套高颜值圣诞 3D GLB 资产建模脚本（`tools/generate_christmas_models.py` + `tools/generate_christmas_icon.py`）并产出全部 30+ 圣诞 GLB 模型与图标，带 AABB/法线/零退化自动校验
3. **M2（蜂群并行 Wave 2 · 2 路 Codex 并发）**：
   - **Worker D**：全屋 3D ECS 渲染、手边精简星环、地面小动物真实地板自主巡游系统、桌面礼盒/圣诞树/壁炉/墙面花环渲染、全屋飘雪/冰霜/极光/飞翔雪橇特效（`spatial/*`）
   - **Worker E**：`Main.kt`、`HomeStage.kt`、精简 Dock 与两扇按需冬青暗夜玻璃 SpatialUI 窗口（`content/*`）
4. **M3（集成联调 + 模拟器视觉验收 + 视觉打磨 + 文档交付）**：
   - DevBox 跑全量 JUnit 4 单测 + `assembleDebug` / `assembleRelease`（验证 0 Material、资源 `Stored`）
   - 本机 PICO 模拟器安装启动，使用 `pico-cli capture` 实拍多视角画面：初始手边工作台、桌面礼盒姜饼屋、地板奔跑小动物、全屋飘雪与空间网格微光、30s 圣诞奇境极光雪橇终幕；发现视觉/布局瑕疵立刻迭代打磨，产出完整 `README.md` 与 Git 语义提交！
