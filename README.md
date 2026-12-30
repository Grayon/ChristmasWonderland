<div align="center">

# 🎄 《合成圣诞树》 · Merge Christmas Tree

**PICO × TRAE「圣诞空间奇境」参赛作品 · 全屋 Mixed Reality 空间炼金奇境（V6）**

[![Interactive Pages](https://img.shields.io/badge/GitHub%20Pages-交互专题主页-E2B974?style=flat-square)](https://grayon.github.io/ChristmasWonderland/)
[![PICO Spatial SDK](https://img.shields.io/badge/PICO%20Spatial%20SDK-6.3.4-00A86B?style=flat-square)](https://developer.picoxr.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1.20-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android API](https://img.shields.io/badge/Android-API%2035%20%7C%20arm64--v8a-3DDC84?style=flat-square&logo=android&logoColor=white)](#build)
[![SpatialUI](https://img.shields.io/badge/SpatialUI-100%25%20%C2%B7%200%20Material-D4AF37?style=flat-square)](#metrics)
[![Alchemy](https://img.shields.io/badge/Alchemy-37%20Elements%20%C2%B7%2056%20Recipes-C70E32?style=flat-square)](#recipes)
[![Assets](https://img.shields.io/badge/Procedural%203D-43%20GLBs%20%C2%B7%2096%2C124%20Tris-1E6FA8?style=flat-square)](#build)
[![PICO Store Trailer](https://img.shields.io/badge/PICO%20Store%20V8-Blender%20CG%20%2B%20MR%20%C2%B7%201080p60%20%C2%B7%2025.338%20MiB-C70E32?style=flat-square)](#store-trailer)
[![Store Soundtrack](https://img.shields.io/badge/Store%20Audio-Waltz%20%2B%20Orchestra%20%2B%2033%20SFX-B22222?style=flat-square)](docs/SHOWCASE.md#store-trailer)

[交互专题主页](https://grayon.github.io/ChristmasWonderland/) · [Store 旗舰宣传片](#store-trailer) · [V6 亮点](#highlights) · [四景巡游](#video) · [实操互动演示](#interaction-demo) · [声画展示馆](docs/SHOWCASE.md) · [配方速查](#recipes) · [性能实测](#performance) · [构建与部署](#build)

![《合成圣诞树》PICO Store 2.5K 旗舰海报：旺火壁炉、雪景圣诞树、流光炼金环四元素球、雪狐驯鹿与极光窗景](vibelab/assets/cover_landscape_2560x1440.jpg)

**[▶ 播放 PICO Store 旗舰商业宣传片 V8 · Blender 3D CG + PICO MR 实景 · 1080p60 · 38.5 s](docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4)**

[![PICO Store V8 七幕商业宣传片预览：旺火壁炉开场、Blender 双手炼金、抓取壁炉、抛飞雪狐、帽袜装扮、三房实景与飞翔雪橇](docs/showcase/store_trailer_preview.gif)](docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4)

</div>

把两团暖火放进合成台，客厅左边便多了一座壁炉。再把冰雪和松木碰在一起，一只围红围巾的企鹅就从脚边滑过。等你抬起头，雪橇已经越过树梢，窗外没下的那场雪，落在了家里。

<a id="store-trailer"></a>

## 🌟 38.5 秒 PICO Store 旗舰商业宣传片 V8 · Blender 3D CG × 原生 MR 实景

采用 **Nano Banana 定制主视觉** + **22 秒 Blender 5.3 Metal EEVEE 电影级 3D CG（528 帧真 3D 渲染）** + **PICO OS 6 多房型实机实景混剪** + **动态毛玻璃动效字幕与暖金漏光转场** 打造商店级混合宣传片：

- **电影级 3D 双手炼金与直接抓取**：3D 半透明磨砂双手伸入冬青星环合拢「冰雪 + 暖火」迸发星爆、直接握住燃烧壁炉挪位并滑放礼盒、掌心托起四爪扑腾的星尾雪狐甩手抛飞 Q 弹回弹、近景为红鼻驯鹿戴上圣诞绒帽并把迷你圣诞袜挂上壁炉台沿。
- **PICO OS 6 多房型实机实景验证**：22.50–29.70 s 依次展示日间客厅（97 面）、圣诞卧室（57 面）与宏大展厅（71 面）。三段 V7 实机录屏接近 60 fps，按时间戳融合相邻帧，再以 `16:9` 全屏呈现。
- **商店主视觉开场与英雄终幕卡**：片头从定稿海报的旺火壁炉与圣诞树缓缓推向炼金星环。香槟金标题靠左排在炉台上方，烛火和树顶星完整可见。终幕保留居中的 3D 图标与商店按钮。

| V8 商业母版 | 声画规格 |
| :--- | :--- |
| [▶ 旗舰商业宣传片 MP4](docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4) | 26,568,514 B（25.338 MiB）· 1920×1080（全屏 16:9）· 60.000 fps · 2,310 帧 · 38.500000 s · H.264 5.324 Mbps |
| 画面构成 | Nano Banana 定制主视觉 / 终幕卡 + 4 组 Blender 5.3 EEVEE 1080p 序列（528 帧，60 fps 子帧平滑融合）+ 3 房型 PICO OS 6 实景 |
| 立体声音轨 | AAC-LC · 44,100 Hz Stereo · 192.04 kbps · 38.500000 s · 解码 1,697,850 个立体声采样 |
| 电平与声场 | Peak −1.61 dBFS（0.830612）· RMS −19.28 dBFS · L-R RMS 0.121880 |
| 配乐与音效 | 暖冬华尔兹开场，**3.5 s** 起 1.2 s 等功率交叉淡化至交响预告配乐，**34.6 s** 尾声回归华尔兹 · **33 处**按关键帧同步的应用交互音效 |
| [七幕循环 GIF](docs/showcase/store_trailer_preview.gif) | 4,901,396 B（4.674 MiB）· 640×360 · 60 帧 · 9.60 s（6.25 fps）· 从旺火壁炉片头到居中尾板，覆盖全部 7 幕 |
| [2.5K 视频封面](vibelab/assets/trailer_cover_2560x1440.jpg) | 1,061,585 B（1.012 MiB） · 2560×1440 JPG · 沿用定稿海报的旺火壁炉与香槟金标题，左上角新增片长徽章和播放按钮 |
| [商店 2.5K 旗舰海报](vibelab/assets/cover_landscape_2560x1440.jpg) | 2560×1440 定稿海报（另配无字母版 [store_poster_bg.png](docs/showcase/store_poster_bg.png) 与 [终幕散景底图](docs/showcase/store_endcard_bg.png)） |

[前往声画展示馆，查看 V8 七幕时间轴与完整解码规格 →](docs/SHOWCASE.md#store-trailer)

<a id="highlights"></a>

## ✨ V6 · 亲手装扮一个圣诞夜

### 沿着墙角，挂一圈拉花

从电视上方望过去，拉花紧贴前墙吊顶的石膏线，到了左右墙角，沿两侧墙面自然回折（±90°），把窗前的视野留出来。换到宏大展厅，拉花便随高拱门升起，横跨大厅。

### 先让礼物落位，再亲手挪一挪

刚合成的礼盒会自己找到桌面。想把它挪到床头，直接在 3D 空间里捏住拖动，等金色吸附预览环亮起再松手。摆件可以在桌与桌、桌与地面之间移动，壁炉和圣诞树可以换个角落，墙饰贴近墙面就会吸附。每次可旋转 **45°**，位置和朝向都会随存档保留。

### 接住一只会扑腾的雪狐

捏起星尾雪狐，四只小爪子还在空中跑。甩手一抛，它沿重力抛物线飞出去（−9.8 m/s²），碰到房间边界就弹回来。落地时身子一缩一弹，晕乎乎地晃两下，欢呼一声，又跟上巡游的队伍。

![戴着圣诞绒帽的星尾雪狐腾空而起，一旁是房间装扮控制卡](docs/showcase/13_v6_dressup_interactive.png)

### 一顶绒帽，四只炉边小袜

第 37 号元素**圣诞绒帽**（`santa_hat`）可以摆在桌上，也可以拖到小伙伴头顶。把金色铃铛或红金丝带系到颈边，饰品会跟着头部骨骼 `rig.headNode` 一起摆动，从散步到抛飞都贴得住。

圣诞树有 **8 个枝头挂点**，升级成星光圣诞树时，原来的装扮都会留下。壁炉台沿有 **4 枚挂钩**，正好挂一排迷你圣诞袜。真实家具也能挂饰品，全屋最多 **32 件**，下次回家仍在原处。

![壁炉台沿的迷你圣诞袜与戴帽企鹅、雪狐近景](docs/showcase/14_v6_fireplace_stockings.png)

| 新饰品 | 三角面 | 文件大小 | 尺寸（mm） | 轴心 |
| :--- | ---: | ---: | :--- | :--- |
| `prop_santa_hat.glb` | 1,274 | 42,140 B | 221×240×221 | `bottom_center` |
| `prop_mini_stocking.glb` | 1,032 | 39,104 B | 140×220×80 | `top_center` |

![圣诞绒帽与迷你圣诞袜四视图质检](docs/showcase/15_v6_accessories_3view.png)

### 🔥 暖火 + 暖火，点燃敞口炭火壁炉

![敞口壁炉近景，流体真火从焦木间升起，炉台上四支蜡烛泛着蓝光](docs/showcase/05_hero_closeup.png)

靠近炉口，先看见焦木下炭床的红色裂纹，再看见火苗沿木头两侧卷起。炉口敞开，只在锻铁柴架前留下一道不足 5 cm 高的古铜挡火栏。深焦烟熏砖墙（`soot_brick`）衬出最亮的火芯。`prop_fireplace.glb` 从 V4 的 9,448 面减至 **6,488 面（−31.3%）**。

| 直通 RGBA 序列 · `assets/textures/fire_*.png` | 帧数 | 单帧尺寸 | 炉边细节 |
| :--- | ---: | :--- | :--- |
| 流体真火 | 16 | 256×256 | 4 层 `BlendingMode.TRANSPARENT` 火焰主体包住 2 层 `BlendingMode.ADD` 炽白内芯 |
| 蓝底水滴烛火 | 12 | 128×128 | 炉台上 4 支蜡烛，蓝色焰根托起金色焰尖 |
| 袅袅炊烟 | 4 | 128×128 | 3 道烟缕向上散开，火星升起，地板映出暖橙色倒影 |

32 张贴图用环面周期噪声生成 3D 湍流，末帧自然接回首帧。`Dispatchers.IO` 异步解码，`@MainThread` 交错创建 `TextureResource`。ECS 以 **20 fps** 切换 `ModelComponent.materials[0]`，播放时每帧堆分配为零。

[🔍 放大查看 32 帧真火、蓝底烛火与炊烟直通 RGBA 质检表](docs/showcase/12_fire_flipbook_qa.png)

### 🧪 左上角看配方，胸前抓星光

**圣诞炼金合成台**常驻视野左上方（`y = 1.78 m`）。460×368 dp 的暗夜松绿磨砂玻璃面板采用 **100% 原生 SpatialUI**（`PicoTheme`，0 Material 依赖）。从夜色到日光，配方始终清晰，下方炉口和 4 支烛火、中央电视、顶部花环也都留在视野里。

- **自己炼金** · 点击双槽选入两种原料，或从胸前的冬青星环拖拽 3D 元素球。面板可一键折叠与展开，图鉴、房间和音乐各有快捷入口。
- **跟着演示学** · 启动 30 秒自动演示，面板随每次合成高亮 `A + B ➔ C`，进度一路走到 **25/25 步炼金**。其间穿插 **4 个装扮节拍**，给伙伴和壁炉添上 **6 件穿戴与挂饰**。试着记住「冰雪 + 松木」，下一次就能亲手召来围巾企鹅。

| 开箱 · 常驻合成台与冬青星环 | 演化途中 · 配方与房间同步变化 |
| :---: | :---: |
| ![冷启动与四颗基础元素球](docs/showcase/01_cold_launch.png) | ![演示中途的合成台与落位藏品](docs/showcase/03_demo_mid.png) |

<a id="gallery"></a>

### 🏡 四景画廊 · 同一个圣诞梦，随房间安放

以下画面实拍自 PICO Emulator 6.3 的四个空间预设。面数指识别到的空间平面数。`DefaultStage` 以 `StageStyle.Mixed` 保留房间透视，让每个房间决定藏品的去处。

| 🌙 夜间客厅 · 97 面 | ☀️ 日间客厅 · 97 面 |
| :---: | :---: |
| ![夜间客厅终幕，飞翔雪橇掠过贴墙拉花](docs/showcase/04_demo_finale.png) | ![日光下清晰可读的松绿面板与炉火](docs/showcase/09_scene_livingroom_day.png) |
| **🛏️ 圣诞卧室 · 57 面 · 紧凑房型** | **🏛️ 宏大展厅 · 71 面 · 开阔大空间** |
| ![卧室床侧的壁炉与拱门内的圣诞树](docs/showcase/10_scene_bedroom_night.png) | ![展厅地板上的藏品与宽幅巡游的伙伴](docs/showcase/11_scene_museum_night.png) |

在卧室，树收进拱门凹位，花环挂在床头画框正中。到了展厅，找不到实景前桌，桌面藏品就落到真实地板展陈区，不生成虚拟桌板，也不让雪帽悬空。若 `z ∈ [−5.2 m, −1.6 m]` 内没有近距前墙，贴墙灯槽与电视背光自动隐藏，远处的大厅依然通透。

<a id="performance"></a>

## ⏱️ V6 四景原始录屏 · 从开箱到落雪

用 Swift `AVAssetReader` 读取模拟器原始录屏的帧时间戳。四景合计 **60.59 s · 1,894 帧**，帧间隔超过 250 ms、超过 500 ms 的次数均为 **0**。最长间隔出现在夜间客厅，接近四分之一秒。宣传片的 60 fps 只表示导出帧率。

| 原始录屏 | 平面 | 时长 (s) | 帧数 | FPS | p50 (ms) | p95 (ms) | 最大间隔 (ms) | >250 ms | >500 ms |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 夜间客厅 · `raw_v6_livingroom_night.mp4` | 97 | 35.92 | 1,118 | 31.12 | 28.6 | 68.4 | 248.6 | 0 | 0 |
| 日间客厅 · `raw_v6_livingroom_day.mp4` | 97 | 8.24 | 290 | 35.21 | 21.3 | 66.2 | 121.5 | 0 | 0 |
| 圣诞卧室 · `raw_v6_bedroom_night.mp4` | 57 | 8.29 | 241 | 29.07 | 28.4 | 80.0 | 172.8 | 0 | 0 |
| 宏大展厅 · `raw_v6_museum_night.mp4` | 71 | 8.14 | 245 | 30.11 | 30.0 | 73.4 | 127.4 | 0 | 0 |

**V4 → V5b 优化基线** · 在此前的夜间客厅完整演化录屏中，平均帧率从 25.7 升至 50.94 FPS，最长帧间隔从 1,756 降至 155.8 ms，超过 150 ms 的间隔从 20 次降至 1 次，超过 500 ms 的冻结从 6 次降至 0 次。

- **V6 抓取与装扮** · 抓起、抛飞时，`Poses.altitude` 从预计算查找表（LUT）取高度向量，每帧零堆分配。头饰直接绑定 `rig.headNode`，随骨骼运动。
- **房间网格** · 移除 69 块实时网格未使用的静态物理 BVH（`ShapeResource.createStaticMesh`）。`knownAnchors.size` 仍实时计数，仅在打开[空间网格霜花透视](docs/showcase/02_windows_and_mesh.png)时按每帧 3 块惰性构建线框。
- **启动与监测** · 模型原型交错预热，每次间隔 18 ms（`delay(18)`），启动后 1.48–2.88 s 完成。`ChristmasPerf` 零分配监控帧耗。
- **拉花与雪光** · `decor_ceiling_garland` 从 9,270 面减至 3,198 面（−65.5%）。72 片飘雪按 `z <= -1.35 m` 裁去近景，光晕用 `singleQuad` 羽化。

> **头显目标 · 72–90 Hz**　模拟器依赖桌面虚拟化渲染。[PICO 4 Ultra](https://www.picoxr.com/uk/products/pico4-ultra/specs) 搭载 Snapdragon XR2 Gen 2，可用移动 GPU 原生执行 Vulkan 渲染。项目以同屏少于 55,000 三角面、交错预热和 ECS 动画每帧零堆分配争取稳定流畅的体验。两种环境的吞吐量不能直接换算，稳定刷新率仍需在目标头显上实测。

[初代主角三视图](docs/showcase/06_hero_three_view.png) · [V2 环境模型](docs/showcase/07_v2_heroes_3view.png) · [V4 关节与旧版壁炉对照](docs/showcase/08_v4_rigged_3view.png)

<a id="video"></a>

## 🎬 33.2 秒，跟着雪橇走过四间屋子

钢片琴响起，冬青星环刚好转到手边。**17.0 s**，弦乐与铃声一齐涌起，炉边多了一排小袜子，雪橇掠过拉花。全片用五段镜头走过四景，夜间客厅的开箱与装扮高潮之间、每次换房时，都用 **0.35 s 叠化**衔接。

| 声画母版 | 解码与文件规格 |
| :--- | :--- |
| [▶ 1080p60 四场景宣传片](docs/showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4) | 23,542,416 B（22.452 MiB）· 1920×1080 · 60.000 fps · 1,992 帧 · 33.200000 s · H.264 5.476 Mbps |
| 立体声音轨 | AAC-LC · 44,100 Hz Stereo · 192.00 kbps · 33.199977 s · 解码 1,464,119 个立体声采样 |
| 电平与声场 | Peak −1.48 dBFS（0.843580）· RMS −20.01 dBFS · L-R RMS 0.118120 |
| 配乐与音效 | [交响预告配乐](tools/showcase/studio_trailer_score.m4a) + 21 处按时间轴同步的应用音效（`demo_start = 1.60s`） |
| [四场景循环 GIF](docs/showcase/demo_preview.gif) | 3,705,137 B（3.533 MiB，低于 6 MiB）· 640×360 · 111 帧 · 10 fps · 3× 加速采样，覆盖全部四景 |

**看片路标** · 00:00.0 开箱 → 00:01.6 自动炼金 → 00:08.5 拉花与炉火 → 00:13.7 飘雪与装扮 → 00:18.8 日间客厅 → 00:23.6 圣诞卧室 → 00:28.4 宏大展厅 → 00:33.2 终曲。

[逐段查看四景声画时间轴](docs/SHOWCASE.md#timeline) · [重建宣传片与 GIF](docs/SHOWCASE.md#swap-music)

<a id="interaction-demo"></a>

### 🖐️ 23.5 秒手柄射线实操 · 拖拽挪位 · 空中抛飞 · 磁吸装扮

在**手动模式**下以真实手柄射线完成三段连续实操：拖拽燃烧壁炉与桌面礼盒挪位（双环金色落点光圈）、抓起雪狐与驯鹿空中扑腾并沿抛物线甩飞弹跳、把桌面圣诞绒帽与墙面圣诞袜直接拖向动物与壁炉台沿触发金色磁吸装扮。

[▶ 播放手柄射线实操互动演示 · 1080p60 · 23.5 s](docs/showcase/ChristmasGenesisLab_Interaction_Demo.mp4)

![手柄射线实操互动循环预览](docs/showcase/interaction_demo.gif)

| 实操 1/3 · 拖拽壁炉与礼盒挪位 | 实操 2/3 · 抓起动物空中扑腾并抛飞 | 实操 3/3 · 拖拽帽袜磁吸装扮 |
| :---: | :---: | :---: |
| ![手柄射线拖动燃烧中的壁炉，脚下亮起双环金色落点光圈](docs/showcase/16_drag_fireplace.png) | ![星尾雪狐被提至半空四爪扑腾，随即沿抛物线甩飞全屋](docs/showcase/17_grab_throw_creature.png) | ![圣诞绒帽戴上企鹅头顶，圣诞袜拖近壁炉台沿触发金色磁吸光环](docs/showcase/18_drag_accessory_snap.png) |

[查看实操视频解码规格与原始帧间隔实测 →](docs/SHOWCASE.md#interaction-demo)

<a id="recipes"></a>

## 📖 37 元素 · 56 配方速查指南

**[翻开完整图鉴，查阅全部 37 个元素与 56 条配方 →](docs/SHOWCASE.md#all-recipes)**

**37 个元素**分为 4 个基础元素、7 种炼金素材、8 件桌面摆件、6 位地面生灵、4 座客厅地标、4 件墙面挂饰和 4 种全屋天象。**56 条配方**里，33 条主配方各解锁一个新元素，另有 23 条副配方通往同样的产物。

### 1. 四大基础元素（常驻星环）

| 元素 | ID | 英文名 | 简介 |
| :--- | :--- | :--- | :--- |
| ❄️ **冰雪** | `snow` | Snow | 掌心的一片初雪，轻轻一碰就结出六角冰花 |
| 🌲 **松木** | `pine` | Pine | 揉开一小束松针，冬天的森林就有了香气 |
| 🔥 **暖火** | `flame` | Warm Flame | 取自壁炉的一簇小火，能把寒夜烤得暖融融 |
| ✨ **星光** | `starlight` | Starlight | 从夜空摘下的小星星，照亮藏在枝叶里的秘密 |

### 2. 开局即可合成的 10 组基础配方

| 原料 A | 原料 B | 合成产物 | 空间角色 | 全屋表现 |
| :--- | :--- | :--- | :--- | :--- |
| 冰雪 | 冰雪 | **蹦跳雪人** (`snowman`) | 地面生灵 | 在地板上挥挥手，一蹦一跳地巡游 |
| 松木 | 松木 | **客厅圣诞树** (`xmas_tree`) | 客厅地标 | 在客厅右侧的空地上扎根 |
| 暖火 | 暖火 | **暖火壁炉** (`fireplace`) | 客厅地标 | 左侧炉火升起，炉台上亮起 4 支蜡烛 |
| 星光 | 星光 | **圣诞魔尘** (`magic_dust`) | 炼金素材 | 留在星环里，等着唤醒姜饼人和小精灵 |
| 冰雪 | 松木 | **围巾企鹅** (`penguin`) | 地面生灵 | 拍拍翅膀，偶尔趴下来用肚皮滑行 |
| 冰雪 | 暖火 | **热可可** (`cocoa`) | 桌面摆件 | 落上电视柜，杯口冒出一缕暖雾 |
| 冰雪 | 星光 | **冰晶雪花** (`ice_crystal`) | 炼金素材 | 用来做雪景水晶球，也能引来冬霜和飘雪 |
| 松木 | 暖火 | **圣诞暖烛** (`candle`) | 桌面摆件 | 松香烛火在桌上轻轻摇曳 |
| 松木 | 星光 | **圣诞礼盒** (`gift_box`) | 桌面摆件 | 落在桌面缓缓转动，轻拍一下就弹起来 |
| 暖火 | 星光 | **金色铃铛** (`bell`) | 炼金素材 | 用来召唤驯鹿、制作八音盒或编织冬青花环 |

> **第 37 号元素 · 圣诞绒帽**（`santa_hat`）
>
> `红金丝带/圣诞礼盒 + 冰雪 → 圣诞绒帽`。开局先用松木和星光做一只礼盒，再添一片冰雪，就能给雪狐或驯鹿戴帽子。

**想看雪橇飞过树梢？** 用客厅圣诞树和星光点亮星光圣诞树，再把金色铃铛和冰雪合成红鼻驯鹿。给驯鹿添一只圣诞礼盒，得到驯鹿雪橇。最后，`星光圣诞树 + 驯鹿雪橇 → 圣诞奇迹`。

### 3. 六阶段空间成长里程碑（Room Wonderland Level）

| 阶段 | 称号 | 达成条件 | 房间变化 |
| :--- | :--- | :--- | :--- |
| **1/6** | 初见冬日 | 打开应用 | 常驻合成台展开，客厅贴墙灯槽、电视 Ambilight 与电视柜底灯柔和亮起，胸前「冬青星环」与 4 基础球自转就位 |
| **2/6** | 暖桌初饰 | 放置首个桌面摆件 | 热可可 / 礼盒 / 暖烛 / 姜饼屋等落位真实电视柜并开始柔和展台自转 |
| **3/6** | 萌宠满地 | 召唤首个地面生灵 | 小伙伴在真实地板上结伴漫游，借助 Boids 相互避让 |
| **4/6** | 圣诞主场 | 放置首个地标或墙饰 | 16 帧流体真火壁炉与 2.05 m 星光圣诞树拉开 4.17 m 跨度分列两侧，墙面挂起花环与暖金彩灯串 |
| **5/6** | 冰雪奇境 | 激活全屋飘雪或冰雪奇境 | 72 片六角星雪花降临客厅，电视柜覆上积雪冰凌，地面铺开月光雪毯，呼出寒冬白雾 |
| **6/6** | 圣诞奇迹 | 激活圣诞极光或圣诞奇迹 | 贴墙拉花与暖金彩灯亮起，凌空奔腾驯鹿拉动雪橇环屋飞翔，电视 Ambilight 映衬金色终幕祝福 |

---

<a id="build"></a>

## 🛠️ 构建、部署与资产再生

[设计总纲](docs/DESIGN.md) · [V6 声画展示馆](docs/SHOWCASE.md)

### 1. DevBox 构建与本地模拟器部署

在仓库根目录执行。Linux DevBox 提供 JDK 17 与 Android SDK 35，macOS 负责同步和本地 PICO Emulator 6.3 调试。请将 `REMOTE_DIR` 设为专用同步目录，脚本会清理远端多余文件。

```bash
# 远程执行全部 JUnit 4 单测 + Debug / Release 构建并拉回最新 APK
bash scripts/build-devbox.sh ":app:testDebugUnitTest :app:assembleDebug :app:assembleRelease"

# 一键构建 Debug APK 并安装启动至当前 PICO Emulator
bash scripts/deploy-emulator.sh
```

### 2. `pico-cli` 安装、启动与空间截屏

```bash
# 安装并自动授予空间感知等运行时权限
pico-cli app install dist/app-debug.apk --replace --grant-permissions

# 启动应用
pico-cli app launch com.genesislab.christmas

# 截取 1920x1080 空间画面
pico-cli capture --spatial --size 1920x1080 --out capture.png
```

### 3. 再生模型、火焰、音效与图标

火焰序列生成器需要 NumPy 和 Pillow。

```bash
python3 tools/generate_fire_flipbook.py
# 重新生成全部 43 个圣诞 GLB 2.0 模型与 manifest.json（带几何/流形/关节摆姿校验）
python3 tools/generate_christmas_models.py

# 离屏渲染核心英雄的正交三视图 + 3/4 视图质量验收图（输出至 tools/_preview/）
python3 tools/render_hero_turntable.py

# 重新合成 24s 圣诞八音盒回退 BGM + 12 种圣诞交互 WAV 音效
python3 tools/generate_christmas_audio.py

# 重新生成 Display P3 分层空间启动图标（app/src/main/res/）
python3 tools/generate_christmas_icon.py

```

### 🎞️ 重建 V8 商业宣传片、四场景宣传片与 GIF

在 macOS 仓库根目录运行，需 Swift、AVFoundation 与 Metal（渲染 Blender CG 序列需 Blender 5.x）。商店宣传片通过 `--raw-dir` 读取 V7 新录的三个文件，文件名沿用 `raw_v6_livingroom_day.mp4`、`raw_v6_bedroom_night.mp4` 和 `raw_v6_museum_night.mp4`。四景巡游仍从 `SHOWCASE_RAW_DIR` 读取 V6 原片，另需 `raw_v6_livingroom_night.mp4`。两支宣传片各自输出 1080p60 母版与 640×360 GIF，并自动解码质检。

```bash
export SHOWCASE_RAW_DIR="./recordings"

# （可选）重新在 Blender 后台渲染 4 组 1080p CG 序列（共 528 帧输出至 tools/trailer_cg/renders/）
blender --background --python tools/trailer_cg/shot_1_alchemy.py
blender --background --python tools/trailer_cg/shot_2_fireplace.py
blender --background --python tools/trailer_cg/shot_3_fox_throw.py
blender --background --python tools/trailer_cg/shot_4_dressup_sleigh.py

# Store V8 商业宣传片（Nano Banana 主视觉 + Blender 3D CG + PICO MR 实景 + 33 处同步音效）与七幕 GIF
bash tools/trailer_cg/build_commercial_trailer.sh --raw-dir "./recordings/v7"

# 四场景宣传片与 GIF
bash tools/showcase/build_showcase.sh

# 自选配乐，或用单段录屏代替四场景剪辑
bash tools/showcase/build_showcase.sh --bgm "./music/christmas.m4a"
bash tools/showcase/build_showcase.sh --input "./recordings/single.mp4"
```

<a id="metrics"></a>

## ✅ V6 构建与质量验收

| 验收项 | 结果 |
| :--- | :--- |
| JUnit 4 | **54 / 54 PASS** · `ChristmasCoreTests` 19/19 · `V6InteractionAndAccessoryTest` 14/14 · `AlchemyPanelCommandTest` 10/10 · `MultiRoomPlacementTest` 10/10 · `ExampleUnitTest` 1/1 · 0 失败 / 0 跳过 |
| Debug APK | `dist/app-debug.apk` · 磁盘约 45M · 44.79 MiB / 47.0 MB / 46,965,853 B · `androidx.compose.material*` 类与引用均为 0 · 58/58 媒体 `ZIP_STORED` · 32 张 `assets/textures/fire_*.png` |
| Release APK | `dist/app-release-unsigned.apk` · 磁盘约 38M · 37.75 MiB / 39.6 MB / 39,583,015 B · `:app:lintVitalRelease` PASS · `androidx.compose.material*` 类与引用均为 0 · 58/58 媒体 `ZIP_STORED` · 32 张 `assets/textures/fire_*.png` |
| 两包未压缩媒体明细 | 43 个 `.glb` + 13 个 `.wav` + 1 个 `.m4a` + 1 个 `.usdz`，PNG 单独计数 |
| 程序化 3D | **43 个 GLB 2.0 模型 · 96,124 三角面** · GLB 净重 4.32 MiB（4,533,252 B）· 含 `manifest.json` 的模型目录 4.37 MiB（4,578,943 B） |
| 几何、关节与特效 | `prop_fireplace` 6,488 面 · `decor_ceiling_garland` 3,198 面 · `prop_santa_hat` 1,274 面 · `prop_mini_stocking` 1,032 面 · **1,254 项关节摆姿校验 PASS** · 32 张无缝流体真火、烛火与炊烟 PNG |

<div align="center">
  <sub>Built with ❤️ for <b>PICO × TRAE「圣诞空间奇境」</b> · Native Kotlin + PICO Spatial SDK 6.3.4 + Pure Python Procedural Pipeline + Native macOS AVFoundation Showcase</sub>
</div>
