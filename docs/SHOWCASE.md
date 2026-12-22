<div align="center">

# 🎬 《合成圣诞树》V6 声画展示馆

**PICO Spatial SDK 6.3.4 原生全屋 Mixed Reality · Store V8 Blender 5.3 3D CG × Nano Banana 主视觉 × 多房型实机实景 · 交响配乐与 33 处同步音效**

[![PICO Store Trailer](https://img.shields.io/badge/PICO%20Store%20V8-Blender%20CG%20%2B%20MR%20%C2%B7%201080p60%20%C2%B7%2038.5s%20%C2%B7%2025.338%20MiB-C70E32?style=flat-square)](#store-trailer)
[![Store Soundtrack](https://img.shields.io/badge/Soundtrack-Waltz%20%2B%20Orchestra%20%2B%2033%20SFX-D4AF37?style=flat-square)](#store-trailer)
[![3D Assets](https://img.shields.io/badge/Procedural%203D-43%20GLBs%20%C2%B7%2096%2C124%20Tris-00A86B?style=flat-square)](#gallery)
[![Room Sensing](https://img.shields.io/badge/PICO%20MR%20Live-97%20Planes%20%C2%B7%2069%20Meshes-1E6FA8?style=flat-square)](#highlights)

[返回首页与配方](../README.md#recipes) · [Store 旗舰宣传片](#store-trailer) · [四景巡游](#video) · [实操互动演示](#interaction-demo) · [四景时间轴](#timeline) · [V6 亮点](#highlights) · [四景画廊](#gallery) · [37 元素 · 56 配方](#all-recipes) · [性能](#performance) · [验收](#probe)

![《合成圣诞树》PICO Store 2.5K 旗舰海报：旺火壁炉、雪景圣诞树、流光炼金环四元素球、雪狐驯鹿与极光窗景](../vibelab/assets/cover_landscape_2560x1440.jpg)

**[▶ 播放 PICO Store 旗舰商业宣传片 V8 · Blender 3D CG + PICO MR 实景 · 1080p60 · 38.5 s](showcase/ChristmasGenesisLab_Store_Trailer.mp4)**

[![PICO Store V8 七幕商业宣传片预览：旺火壁炉开场、Blender 3D 双手炼金、挪移壁炉、抛飞雪狐、帽袜装扮、三房实景与飞翔雪橇](showcase/store_trailer_preview.gif)](showcase/ChristmasGenesisLab_Store_Trailer.mp4)

</div>

<a id="store-trailer"></a>

## 🌟 38.5 秒 PICO Store 旗舰商业宣传片 V8 · Blender 5.3 3D CG × Nano Banana 主视觉 × PICO MR 实景

暖光圣诞客厅里，冬青星环托起四颗元素球，随后在暖金漏光转场中无缝衔接到真 3D 半透明双手炼金：左右掌心合拢冰雪与暖火，星爆点亮全屋。接着直接拖拽壁炉与礼盒、掌心托起扑腾雪狐甩手抛飞、给红鼻驯鹿戴帽并挂上炉边圣诞袜，再以全屏实机实景连切三套房型，最终由 Blender 低仰高摇雪橇大远景落入祖母绿鎏金商店英雄终幕卡。

- **Nano Banana 定制商店主视觉与终幕底图**：片头、GIF 与视频封面共用定稿海报底图 `store_poster_bg.png`。片头仅在左上角标题后添加渐变遮罩，保留壁炉旺火、烛光和树顶星的亮度。终幕沿用 `store_endcard_bg.png`，图标、标题与商店按钮保持居中。
- **22 秒真 Blender 5.3 Metal EEVEE 3D CG（528 帧 1080p）**：直接加载项目真实 `.glb` 资产在北欧实景客厅舞台内物理布光渲染，4 组镜次覆盖双手合球炼金、直接抓取壁炉与礼盒、雪狐掌心扑腾与抛物线弹跳、驯鹿戴帽与壁炉挂袜、以及飞翔雪橇大高潮；Metal 后期管线在硬切点零重影、连续运镜间执行 60 fps 子帧平滑融合。
- **PICO OS 6 多房型实机实景证明**：日间客厅（97 面）、圣诞卧室（57 面）与宏大展厅（71 面）均以 `1440×810` 全屏 `16:9` Lanczos 锐化满幅呈现，左上角配实时毛玻璃实景标识胶囊，左下角配统一六段进度毛玻璃动效字幕条，各幕之间以暖金漏光星爆甩镜衔接。

| Store V8 商业母版 | 解码与文件规格 |
| :--- | :--- |
| [▶ 1080p60 旗舰商业宣传片](showcase/ChristmasGenesisLab_Store_Trailer.mp4) | 26,568,514 B（25.338 MiB）· 1920×1080（全屏 16:9）· 60.000 fps · 2,310 帧 · 38.500000 s · H.264 5.324 Mbps |
| 混合画面管线 | [旺火壁炉海报底图](showcase/store_poster_bg.png) + [终幕散景](showcase/store_endcard_bg.png) + 4 组 Blender 5.3 EEVEE 3D CG（528 帧）+ 3 房型 PICO OS 6 实景 + Metal 60 fps 动效合成 |
| 立体声音轨 | AAC-LC · 44,100 Hz Stereo · 192.04 kbps · 38.500000 s · 解码 1,697,850 个立体声采样 |
| 电平与声场 | Peak −1.61 dBFS（0.830612）· RMS −19.28 dBFS · L-R RMS 0.121880 |
| 配乐与音效 | [暖冬华尔兹](../app/src/main/assets/audio/bgm_christmas_waltz.m4a)开场，**3.5 s** 起 1.2 s 等功率交叉淡化至[交响预告配乐](../tools/showcase/studio_trailer_score.m4a)，**34.6 s** 尾声回归华尔兹。全片叠加 **33 处**按关键帧同步的应用交互音效。 |
| [七幕循环 GIF](showcase/store_trailer_preview.gif) | 4,901,396 B（4.674 MiB）· 640×360 · 60 帧 · 9.60 s（6.25 fps）· 从旺火壁炉片头到居中尾板，覆盖全部 7 幕 |
| [2.5K 视频封面](../vibelab/assets/trailer_cover_2560x1440.jpg) | 1,061,585 B（1.012 MiB） · 2560×1440 JPG · 沿用定稿海报的旺火壁炉与香槟金标题，左上角新增片长徽章和播放按钮 |

### 七幕商业时间轴 · 38.50 s

| 时间 | 幕次 | 画面与工艺 |
| :--- | :--- | :--- |
| 00:00.0 – 00:03.5 | 第一幕 · 商店主视觉开场 | 镜头朝圣诞树与炼金星环缓推（`1.00→1.06`）。炉台上方依次浮现 `PICO OS 6 · 原生全屋混合现实` 徽章、香槟金标题和副标题，金线从左向右展开。随后以 0.35 s 暖金漏光转入双手炼金。 |
| 00:03.5 – 00:09.0 | 第二幕 · 01 双手炼金合成（Blender CG） | 132 帧 Blender EEVEE 渲染：半透明 3D 双手捏住冰雪球与暖火球向心合拢，激起金青融合电弧与炽白星爆，随即摇臂后拉揭示点亮的整间北欧圣诞客厅。 |
| 00:09.0 – 00:14.0 | 第三幕 · 02 自由抓取摆放（Blender CG） | 120 帧 Blender EEVEE 渲染：3D 右手直接握住燃烧壁炉台沿在人字拼木地板上平移挪位，脚下亮起双层金环引导；85 帧硬切微距，指尖轻捏红金礼盒丝带落位电视柜。 |
| 00:14.0 – 00:19.5 | 第四幕 · 03 鲜活生灵互动（Blender CG） | 132 帧 Blender EEVEE 渲染：戴圣诞帽的星尾雪狐在半透明指掌间四爪扑腾，手腕轻甩沿抛物线拖出金星尾迹掠过客厅，落地触发 Q 弹挤压回弹与欢呼跳跃。 |
| 00:19.5 – 00:22.5 | 第五幕 · 04 小饰品自由装扮（Blender CG） | 72 帧 Blender EEVEE 微距双镜：3D 右手将红绒圣诞帽精准扣上红鼻驯鹿鹿角间（22 帧金色磁吸光环）；39 帧硬切壁炉台沿，把迷你圣诞袜挂稳至黄铜挂钩（56 帧磁吸亮环）。 |
| 00:22.5 – 00:29.7 | 第六幕上 · 05 零配置全房型实景适配（PICO MR） | V7 实机录屏（约 60 fps）依次从日间客厅 6.10 s、圣诞卧室 6.20 s、宏大展厅 4.10 s 处各取 2.40 s。按时间戳融合相邻帧，再平滑纵向取景，房间之间保留 0.25 s 暖金转场。 |
| 00:29.7 – 00:33.5 | 第六幕下 · 06 圣诞奇迹降临（Blender CG） | 72 帧 Blender EEVEE 高潮镜次以 0.78× 电影慢镜（3.80 s）低仰高摇推进：双驯鹿拉动红金雪橇拖曳 220 粒子金粉飘雪带掠过壁炉、星光圣诞树与欢呼生灵，精准踩中交响高潮。 |
| 00:33.5 – 00:38.5 | 第七幕 · 商店英雄终幕卡 | 暖金飘雪溶入 Nano Banana 祖母绿鎏金散景（`store_endcard_bg.png`），居中托起带双金环、环绕星芒与动态扫光的 3D 空间启动图标与商店 CTA 锁屏，华尔兹尾声轻柔收束。 |

<a id="video"></a>

## 🎬 33.2 秒，跟着雪橇走过四间屋子

钢片琴响起，冬青星环刚好转到手边。**17.0 s**，弦乐与铃声一齐涌起，炉边多了一排小袜子，雪橇掠过拉花。全片用五段镜头走过四景，夜间客厅的开箱与装扮高潮之间、每次换房时，都用 **0.35 s 叠化**衔接。

| 声画母版 | 解码与文件规格 |
| :--- | :--- |
| [▶ 1080p60 四场景宣传片](showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4) | 23,542,416 B（22.452 MiB）· 1920×1080 · 60.000 fps · 1,992 帧 · 33.200000 s · H.264 5.476 Mbps |
| 立体声音轨 | AAC-LC · 44,100 Hz Stereo · 192.00 kbps · 33.199977 s · 解码 1,464,119 个立体声采样 |
| 电平与声场 | Peak −1.48 dBFS（0.843580）· RMS −20.01 dBFS · L-R RMS 0.118120 |
| 配乐与音效 | [交响预告配乐](../tools/showcase/studio_trailer_score.m4a) + 21 处按时间轴同步的应用音效（`demo_start = 1.60s`） |
| [四场景循环 GIF](showcase/demo_preview.gif) | 3,705,137 B（3.533 MiB，低于 6 MiB）· 640×360 · 111 帧 · 10 fps · 3× 加速采样，覆盖全部四景 |

**戴上头显后**，房间里响起的是另一首[圣诞华尔兹](../app/src/main/assets/audio/bgm_christmas_waltz.m4a)。132 秒的旋律循环播放，12 种互动音效跟着你的动作响起。若主曲加载失败，24 秒的[八音盒](../app/src/main/assets/audio/bgm_christmas_musicbox.wav)接过旋律。

<a id="interaction-demo"></a>

## 🖐️ 23.5 秒手柄射线实操 · 拖拽挪位 · 空中抛飞 · 磁吸装扮

下面这段实操录屏在**手动模式**的夜间客厅中通过真实手柄射线（`controller_right`）连续完成三组 V6 空间互动：先拖动燃烧中的壁炉与桌面礼盒挪位，再抓起雪狐与红鼻驯鹿在空中扑腾并甩手抛飞，最后把桌面圣诞绒帽与墙面圣诞袜直接拖向小伙伴和壁炉台沿完成磁吸装扮。

[▶ 播放手柄射线实操互动演示 · 1080p60 · 23.5 s](showcase/ChristmasGenesisLab_Interaction_Demo.mp4)

![手柄射线实操互动循环预览：拖拽壁炉礼盒、抓起动物抛飞、帽袜磁吸装扮](showcase/interaction_demo.gif)

| 实操母版 | 解码与文件规格 |
| :--- | :--- |
| [▶ 1080p60 实操互动视频](showcase/ChristmasGenesisLab_Interaction_Demo.mp4) | 16,436,810 B（15.675 MiB）· 1920×1080 · 60.000 fps · 1,410 帧 · 23.500000 s · H.264 5.398 Mbps |
| 立体声音轨 | AAC-LC · 44,100 Hz Stereo · 192.06 kbps · 23.500000 s · 解码 1,036,350 个立体声采样 |
| 电平与声场 | Peak −1.49 dBFS（0.842051）· RMS −18.35 dBFS · L-R RMS 0.093774 |
| 配乐与音效 | [圣诞华尔兹](../app/src/main/assets/audio/bgm_christmas_waltz.m4a) + 20 处按实操动作帧同步的应用交互音效 |
| [实操循环 GIF](showcase/interaction_demo.gif) | 2,578,149 B（2.459 MiB，低于 5 MiB）· 640×360 · 79 帧 · 10 fps · 覆盖全部 3 段实操 |

| 实操 1/3 · 拖拽壁炉与礼盒挪位 | 实操 2/3 · 抓起动物空中扑腾并抛飞 | 实操 3/3 · 拖拽帽袜磁吸装扮 |
| :---: | :---: | :---: |
| ![手柄射线拖动燃烧中的壁炉，脚下亮起双环金色落点光圈](showcase/16_drag_fireplace.png) | ![星尾雪狐被提至半空四爪扑腾，随即沿抛物线甩飞全屋](showcase/17_grab_throw_creature.png) | ![圣诞绒帽戴上企鹅头顶，圣诞袜拖近壁炉台沿触发金色磁吸光环](showcase/18_drag_accessory_snap.png) |

| 原始实操录屏 | 时长 (s) | 帧数 | FPS | p50 (ms) | p95 (ms) | 最大间隔 (ms) | >250 ms |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 拖拽壁炉与礼盒（`clip1`） | 9.67 | 332 | 34.3 | 22.6 | 68.3 | 117.3 | 0 |
| 抓起雪狐抛飞（`clip2a`） | 14.52 | 714 | 49.2 | 17.9 | 40.7 | 139.4 | 0 |
| 抓起驯鹿抛飞（`clip2b`） | 14.49 | 556 | 38.4 | 21.0 | 63.3 | 210.4 | 0 |
| 拖拽帽袜磁吸装扮（`clip3`） | 11.15 | 571 | 51.2 | 17.9 | 35.8 | 87.5 | 0 |

<a id="timeline"></a>

## 🎼 00:00.0 – 00:33.2 · 声画时间轴

| 时间 | 房间 | 画面与声音 |
| :--- | :--- | :--- |
| 00:00.0 – 00:01.6 | 1/4 夜间客厅 · 97 面 | 钢片琴轻柔开场。冷启动后，常驻合成台显示 4/37，冬青星环在胸前就位。 |
| 00:01.6 – 00:08.5 | 1/4 夜间客厅 | 1.60 s 启动 30 秒自动演示（25/25 步）。礼盒、热可可和暖烛依次落上电视柜，雪人、企鹅与驯鹿陆续登场。 |
| 00:08.5 – 00:13.7 | 1/4 夜间客厅 | 拉花沿吊顶石膏线亮起，在左右墙角回折 ±90°。2.05 m 星光圣诞树点亮，驯鹿与围巾企鹅结伴巡游。左侧敞口壁炉燃起 16 帧流体真火，炉台上摇曳着 4 支蓝底烛火。 |
| 00:13.7 – 00:18.8 | 1/4 夜间客厅 | 0.35 s 叠化切入装扮高潮。全屋飘雪，雪毯铺开，冬青花环与暖金彩灯亮起。**17.0 s** 交响乐推向高潮，壁炉台沿挂上迷你圣诞袜，驯鹿与雪狐戴上绒帽，飞翔雪橇掠过拉花。 |
| 00:18.8 – 00:23.6 | 2/4 日间客厅 · 97 面 | 0.35 s 叠化转入日光，松绿面板依然清晰。戴帽的驯鹿和雪狐绕屋巡游，壁炉挂满圣诞袜，雪橇从客厅上空飞过。 |
| 00:23.6 – 00:28.4 | 3/4 圣诞卧室 · 57 面 | 0.35 s 叠化至床边。拉花沿床周吊顶转折，花环和彩灯居于床头画框正中，树收进拱门凹位。床侧壁炉挂上迷你袜，戴帽的企鹅、雪狐和驯鹿结伴漫步。 |
| 00:28.4 – 00:33.2 | 4/4 宏大展厅 · 71 面 | 0.35 s 叠化进入展厅。没有前桌，藏品直接落在地板上。拉花沿高拱门横跨大厅，戴帽的雪狐、企鹅、驯鹿在挂满袜子的壁炉旁齐聚。红金雪橇掠过拱门，`sfx_miracle_finale` 奏响终幕华彩。 |

<a id="highlights"></a>

## ✨ V6 · 亲手装扮一个圣诞夜

### 沿着墙角，挂一圈拉花

从电视上方望过去，拉花紧贴前墙吊顶的石膏线，到了左右墙角，沿两侧墙面自然回折（±90°），把窗前的视野留出来。换到宏大展厅，拉花便随高拱门升起，横跨大厅。

### 先让礼物落位，再亲手挪一挪

刚合成的礼盒会自己找到桌面。想把它挪到床头，直接在 3D 空间里捏住拖动，等金色吸附预览环亮起再松手。摆件可以在桌与桌、桌与地面之间移动，壁炉和圣诞树可以换个角落，墙饰贴近墙面就会吸附。每次可旋转 **45°**，位置和朝向都会随存档保留。

### 接住一只会扑腾的雪狐

捏起星尾雪狐，四只小爪子还在空中跑。甩手一抛，它沿重力抛物线飞出去（−9.8 m/s²），碰到房间边界就弹回来。落地时身子一缩一弹，晕乎乎地晃两下，欢呼一声，又跟上巡游的队伍。

![戴着圣诞绒帽的星尾雪狐腾空而起，一旁是房间装扮控制卡](showcase/13_v6_dressup_interactive.png)

### 一顶绒帽，四只炉边小袜

第 37 号元素**圣诞绒帽**（`santa_hat`）可以摆在桌上，也可以拖到小伙伴头顶。把金色铃铛或红金丝带系到颈边，饰品会跟着头部骨骼 `rig.headNode` 一起摆动，从散步到抛飞都贴得住。

圣诞树有 **8 个枝头挂点**，升级成星光圣诞树时，原来的装扮都会留下。壁炉台沿有 **4 枚挂钩**，正好挂一排迷你圣诞袜。真实家具也能挂饰品，全屋最多 **32 件**，下次回家仍在原处。

![壁炉台沿的迷你圣诞袜与戴帽企鹅、雪狐近景](showcase/14_v6_fireplace_stockings.png)

| 新饰品 | 三角面 | 文件大小 | 尺寸（mm） | 轴心 |
| :--- | ---: | ---: | :--- | :--- |
| `prop_santa_hat.glb` | 1,274 | 42,140 B | 221×240×221 | `bottom_center` |
| `prop_mini_stocking.glb` | 1,032 | 39,104 B | 140×220×80 | `top_center` |

![圣诞绒帽与迷你圣诞袜四视图质检](showcase/15_v6_accessories_3view.png)

### 🔥 暖火 + 暖火，点燃敞口炭火壁炉

![敞口壁炉近景，流体真火从焦木间升起，炉台上四支蜡烛泛着蓝光](showcase/05_hero_closeup.png)

靠近炉口，先看见焦木下炭床的红色裂纹，再看见火苗沿木头两侧卷起。炉口敞开，只在锻铁柴架前留下一道不足 5 cm 高的古铜挡火栏。深焦烟熏砖墙（`soot_brick`）衬出最亮的火芯。`prop_fireplace.glb` 从 V4 的 9,448 面减至 **6,488 面（−31.3%）**。

| 直通 RGBA 序列 · `assets/textures/fire_*.png` | 帧数 | 单帧尺寸 | 炉边细节 |
| :--- | ---: | :--- | :--- |
| 流体真火 | 16 | 256×256 | 4 层 `BlendingMode.TRANSPARENT` 火焰主体包住 2 层 `BlendingMode.ADD` 炽白内芯 |
| 蓝底水滴烛火 | 12 | 128×128 | 炉台上 4 支蜡烛，蓝色焰根托起金色焰尖 |
| 袅袅炊烟 | 4 | 128×128 | 3 道烟缕向上散开，火星升起，地板映出暖橙色倒影 |

32 张贴图用环面周期噪声生成 3D 湍流，末帧自然接回首帧。`Dispatchers.IO` 异步解码，`@MainThread` 交错创建 `TextureResource`。ECS 以 **20 fps** 切换 `ModelComponent.materials[0]`，播放时每帧堆分配为零。

[🔍 放大查看 32 帧真火、蓝底烛火与炊烟直通 RGBA 质检表](showcase/12_fire_flipbook_qa.png)

### 🧪 左上角看配方，胸前抓星光

**圣诞炼金合成台**常驻视野左上方（`y = 1.78 m`）。460×368 dp 的暗夜松绿磨砂玻璃面板采用 **100% 原生 SpatialUI**（`PicoTheme`，0 Material 依赖）。从夜色到日光，配方始终清晰，下方炉口和 4 支烛火、中央电视、顶部花环也都留在视野里。

- **自己炼金** · 点击双槽选入两种原料，或从胸前的冬青星环拖拽 3D 元素球。面板可一键折叠与展开，图鉴、房间和音乐各有快捷入口。
- **跟着演示学** · 启动 30 秒自动演示，面板随每次合成高亮 `A + B ➔ C`，进度一路走到 **25/25 步炼金**。其间穿插 **4 个装扮节拍**，给伙伴和壁炉添上 **6 件穿戴与挂饰**。试着记住「冰雪 + 松木」，下一次就能亲手召来围巾企鹅。

| 开箱 · 常驻合成台与冬青星环 | 演化途中 · 配方与房间同步变化 |
| :---: | :---: |
| ![冷启动与四颗基础元素球](showcase/01_cold_launch.png) | ![演示中途的合成台与落位藏品](showcase/03_demo_mid.png) |

<a id="gallery"></a>

### 🏡 四景画廊 · 同一个圣诞梦，随房间安放

以下画面实拍自 PICO Emulator 6.3 的四个空间预设。面数指识别到的空间平面数。`DefaultStage` 以 `StageStyle.Mixed` 保留房间透视，让每个房间决定藏品的去处。

| 🌙 夜间客厅 · 97 面 | ☀️ 日间客厅 · 97 面 |
| :---: | :---: |
| ![夜间客厅终幕，飞翔雪橇掠过贴墙拉花](showcase/04_demo_finale.png) | ![日光下清晰可读的松绿面板与炉火](showcase/09_scene_livingroom_day.png) |
| **🛏️ 圣诞卧室 · 57 面 · 紧凑房型** | **🏛️ 宏大展厅 · 71 面 · 开阔大空间** |
| ![卧室床侧的壁炉与拱门内的圣诞树](showcase/10_scene_bedroom_night.png) | ![展厅地板上的藏品与宽幅巡游的伙伴](showcase/11_scene_museum_night.png) |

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
- **房间网格** · 移除 69 块实时网格未使用的静态物理 BVH（`ShapeResource.createStaticMesh`）。`knownAnchors.size` 仍实时计数，仅在打开[空间网格霜花透视](showcase/02_windows_and_mesh.png)时按每帧 3 块惰性构建线框。
- **启动与监测** · 模型原型交错预热，每次间隔 18 ms（`delay(18)`），启动后 1.48–2.88 s 完成。`ChristmasPerf` 零分配监控帧耗。
- **拉花与雪光** · `decor_ceiling_garland` 从 9,270 面减至 3,198 面（−65.5%）。72 片飘雪按 `z <= -1.35 m` 裁去近景，光晕用 `singleQuad` 羽化。

> **头显目标 · 72–90 Hz**　模拟器依赖桌面虚拟化渲染。[PICO 4 Ultra](https://www.picoxr.com/uk/products/pico4-ultra/specs) 搭载 Snapdragon XR2 Gen 2，可用移动 GPU 原生执行 Vulkan 渲染。项目以同屏少于 55,000 三角面、交错预热和 ECS 动画每帧零堆分配争取稳定流畅的体验。两种环境的吞吐量不能直接换算，稳定刷新率仍需在目标头显上实测。

### 🎨 从模型到炉火

[初代主角三视图](showcase/06_hero_three_view.png) · [V2 环境模型](showcase/07_v2_heroes_3view.png) · [V4 关节与旧版壁炉对照](showcase/08_v4_rigged_3view.png)

旧版质检图保留了壁炉改造前的样子。V6 几何数据见[模型清单](../app/src/main/assets/models/manifest.json)，火焰序列见[生成脚本](../tools/generate_fire_flipbook.py)。

在仓库根目录可重新生成模型与清单。

```bash
# 重新生成全部 43 个圣诞 GLB 2.0 模型与 manifest.json（带几何/流形/关节摆姿校验）
python3 tools/generate_christmas_models.py
```

<a id="swap-music"></a>

### 🎞️ 重建 V8 商业宣传片、四场景宣传片与 GIF

在 macOS 仓库根目录运行，需 Swift、AVFoundation 与 Metal（重渲 Blender CG 序列需 Blender 5.x）。商店宣传片通过 `--raw-dir` 读取 V7 新录的三个文件，文件名沿用 `raw_v6_livingroom_day.mp4`、`raw_v6_bedroom_night.mp4` 和 `raw_v6_museum_night.mp4`。四景巡游仍从 `SHOWCASE_RAW_DIR` 读取 V6 原片，另需 `raw_v6_livingroom_night.mp4`。两支宣传片各自输出 1080p60 母版与 640×360 GIF，并自动解码质检。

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

四场景脚本可追加 `--no-sfx` 只保留配乐，或用 `--fps 30` 导出 30 fps 版本。应用构建与部署见 [README](../README.md#build)。

<a id="probe"></a>

## ✅ V6 构建与质量验收

| 验收项 | 结果 |
| :--- | :--- |
| JUnit 4 | **54 / 54 PASS** · `ChristmasCoreTests` 19/19 · `V6InteractionAndAccessoryTest` 14/14 · `AlchemyPanelCommandTest` 10/10 · `MultiRoomPlacementTest` 10/10 · `ExampleUnitTest` 1/1 · 0 失败 / 0 跳过 |
| Debug APK | `dist/app-debug.apk` · 磁盘约 45M · 44.79 MiB / 47.0 MB / 46,965,853 B · `androidx.compose.material*` 类与引用均为 0 · 58/58 媒体 `ZIP_STORED` · 32 张 `assets/textures/fire_*.png` |
| Release APK | `dist/app-release-unsigned.apk` · 磁盘约 38M · 37.75 MiB / 39.6 MB / 39,583,015 B · `:app:lintVitalRelease` PASS · `androidx.compose.material*` 类与引用均为 0 · 58/58 媒体 `ZIP_STORED` · 32 张 `assets/textures/fire_*.png` |
| 两包未压缩媒体明细 | 43 个 `.glb` + 13 个 `.wav` + 1 个 `.m4a` + 1 个 `.usdz`，PNG 单独计数 |
| 程序化 3D | **43 个 GLB 2.0 模型 · 96,124 三角面** · GLB 净重 4.32 MiB（4,533,252 B）· 含 `manifest.json` 的模型目录 4.37 MiB（4,578,943 B） |
| 几何、关节与特效 | `prop_fireplace` 6,488 面 · `decor_ceiling_garland` 3,198 面 · `prop_santa_hat` 1,274 面 · `prop_mini_stocking` 1,032 面 · **1,254 项关节摆姿校验 PASS** · 32 张无缝流体真火、烛火与炊烟 PNG |

<a id="all-recipes"></a>

## 📖 37 元素 · 56 配方全图鉴

**37 个元素**分为 4 个基础元素、7 种炼金素材、8 件桌面摆件、6 位地面生灵、4 座客厅地标、4 件墙面挂饰和 4 种全屋天象。**56 条配方**里，33 条主配方各解锁一个新元素，另有 23 条副配方通往同样的产物。

[查看配方源文件](../app/src/main/assets/data/christmas_recipes.json) · [回到开局配方与六阶段里程碑](../README.md#recipes)

### 37 个元素

图鉴按原有 36 个元素的顺序编号，V6 新增的圣诞绒帽排在第 37 位。空间角色列保留了应用里的英文标识。

| 编号 | 中文名 | ID | 英文名 | 分类 / 空间角色 | 简介 |
| ---: | :--- | :--- | :--- | :--- | :--- |
| 1 | 冰雪 | `snow` | Snow | 基础 / `INGREDIENT` | 掌心的一片初雪，轻轻一碰就结出六角冰花。 |
| 2 | 松木 | `pine` | Pine | 基础 / `INGREDIENT` | 揉开一小束松针，冬天的森林就有了香气。 |
| 3 | 暖火 | `flame` | Warm Flame | 基础 / `INGREDIENT` | 取自壁炉的一簇小火，能把寒夜烤得暖融融。 |
| 4 | 星光 | `starlight` | Starlight | 基础 / `INGREDIENT` | 从夜空摘下的小星星，照亮藏在枝叶里的秘密。 |
| 5 | 圣诞魔尘 | `magic_dust` | Magic Dust | 炼金素材 / `INGREDIENT` | 两颗星星相碰，落下一捧会让玩偶醒来的金粉。 |
| 6 | 冰晶雪花 | `ice_crystal` | Ice Crystal | 炼金素材 / `INGREDIENT` | 星光穿过雪片，冻成一枚透明的小棱镜。 |
| 7 | 金色铃铛 | `bell` | Golden Bell | 炼金素材 / `INGREDIENT` | 摇一摇，清脆的铃声能传到很远的雪地。 |
| 8 | 冬日糖霜 | `sugar` | Frosting Sugar | 炼金素材 / `INGREDIENT` | 从热可可里结出的糖粒，像雪一样细。 |
| 9 | 香烤姜饼 | `gingerbread` | Gingerbread | 炼金素材 / `INGREDIENT` | 刚出炉的姜饼，边缘还冒着肉桂香。 |
| 10 | 红金丝带 | `ribbon` | Festive Ribbon | 炼金素材 / `INGREDIENT` | 魔尘在火光里抽成金丝，织进一条红缎带。 |
| 11 | 晶莹冬霜 | `frost` | Winter Frost | 炼金素材 / `INGREDIENT` | 一层薄霜沿着冰晶生长，悄悄描出冬日的轮廓。 |
| 12 | 热可可 | `cocoa` | Hot Cocoa | 桌面摆件 / `TABLE_PROP` | 桌上多了一杯热可可，棉花糖正在慢慢融化。 |
| 13 | 圣诞暖烛 | `candle` | Festive Candle | 桌面摆件 / `TABLE_PROP` | 松香蜡烛亮起来，烛影在桌边轻轻摇晃。 |
| 14 | 圣诞礼盒 | `gift_box` | Gift Box | 桌面摆件 / `TABLE_PROP` | 红纸金带包起一颗星，等你轻拍盒盖。 |
| 15 | 拐杖糖罐 | `candy_cane` | Candy Cane Jar | 桌面摆件 / `TABLE_PROP` | 一把红白相间的薄荷糖，弯弯地探出罐口。 |
| 16 | 雪景水晶球 | `snow_globe` | Snow Globe | 桌面摆件 / `TABLE_PROP` | 圆圆的玻璃罩里，藏着一座下雪的小村庄。 |
| 17 | 暖光姜饼屋 | `gingerbread_house` | Gingerbread House | 桌面摆件 / `TABLE_PROP` | 两片姜饼搭起小屋，糖霜屋檐下透出灯光。 |
| 18 | 圣诞八音盒 | `music_box` | Music Box | 桌面摆件 / `TABLE_PROP` | 星光落在齿轮上，小小的旋转木马奏起冬日小调。 |
| 19 | 蹦跳雪人 | `snowman` | Bouncy Snowman | 地面生灵 / `FLOOR_CREATURE` | 两团雪叠在一起，戴上围巾就开始蹦跳。 |
| 20 | 围巾企鹅 | `penguin` | Scarf Penguin | 地面生灵 / `FLOOR_CREATURE` | 小企鹅踩着碎步，在客厅里找最凉快的地方。 |
| 21 | 红鼻驯鹿 | `reindeer` | Red-Nosed Reindeer | 地面生灵 / `FLOOR_CREATURE` | 循着铃声跑来的驯鹿，鼻尖亮得像小灯。 |
| 22 | 星尾雪狐 | `arctic_fox` | Arctic Fox | 地面生灵 / `FLOOR_CREATURE` | 小雪狐轻轻掠过地板，尾巴上沾着点点星光。 |
| 23 | 奔跑姜饼人 | `gingerbread_man` | Gingerbread Man | 地面生灵 / `FLOOR_CREATURE` | 姜饼长出了糖霜脚丫，一落地就跑了起来。 |
| 24 | 提灯小精灵 | `christmas_elf` | Lantern Elf | 地面生灵 / `FLOOR_CREATURE` | 一位提着暖灯的小访客，正忙着检查礼物。 |
| 25 | 客厅圣诞树 | `xmas_tree` | Christmas Tree | 客厅地标 / `FLOOR_LANDMARK` | 两枝松木扎下根来，在客厅里长成一棵圣诞树。 |
| 26 | 暖火壁炉 | `fireplace` | Cozy Fireplace | 客厅地标 / `FLOOR_LANDMARK` | 红砖围住跳动的柴火，壁炉架上留着挂袜子的位置。 |
| 27 | 星光圣诞树 | `glowing_tree` | Glowing Christmas Tree | 客厅地标 / `FLOOR_LANDMARK` | 树顶的星星亮起，枝头的灯也一盏盏醒来。 |
| 28 | 驯鹿雪橇 | `santa_sleigh` | Santa's Sleigh | 客厅地标 / `FLOOR_LANDMARK` | 装满礼物的红雪橇停在身边，等着出发的信号。 |
| 29 | 冬青花环 | `wreath` | Holly Wreath | 墙面挂饰 / `WALL_DECOR` | 松枝绕成一个圆，系上红蝴蝶结挂到墙边。 |
| 30 | 暖红圣诞袜 | `stockings` | Christmas Stockings | 墙面挂饰 / `WALL_DECOR` | 软绒绒的红袜子一字排开，等着装进惊喜。 |
| 31 | 冰花魔法窗 | `ice_window` | Frosted Magic Window | 墙面挂饰 / `WALL_DECOR` | 冰花爬上窗棂，窗外露出一小片星夜。 |
| 32 | 暖金彩灯串 | `fairy_lights` | Warm Fairy Lights | 墙面挂饰 / `WALL_DECOR` | 一串暖金小灯沿着墙顶亮起，像星星排成了队。 |
| 33 | 全屋飘雪 | `snowfall` | Room Snowfall | 全屋天象 / `ROOM_ATMOSPHERE` | 抬头看，细小的雪花正从头顶飘落。 |
| 34 | 冰雪奇境 | `winter_wonderland` | Winter Wonderland | 全屋天象 / `ROOM_ATMOSPHERE` | 薄霜描出家具的边缘，整个房间披上冬装。 |
| 35 | 圣诞极光 | `aurora` | Christmas Aurora | 全屋天象 / `ROOM_ATMOSPHERE` | 翠绿和浅紫色的光带在天花板下缓缓流动。 |
| 36 | 圣诞奇迹 | `santa_miracle` | Santa's Miracle | 全屋天象 / `ROOM_ATMOSPHERE` | 极光照亮雪夜，载着礼物的雪橇从头顶飞过。 |
| 37 | 圣诞绒帽 | `santa_hat` | Santa Hat | 桌面摆件 / `TABLE_PROP` | 红绒白边的小圣诞帽，既能摆上桌面，也能戴在小动物或圣诞树顶。 |

### 56 条配方

按源文件顺序排列。两种原料可以交换位置。想给雪狐或驯鹿戴帽子，直接看第 26、27 条。

| 编号 | 原料 A | 原料 B | 合成产物 | 类型 |
| ---: | :--- | :--- | :--- | :--- |
| 1 | 冰雪 | 冰雪 | 蹦跳雪人 | 主配方 |
| 2 | 松木 | 松木 | 客厅圣诞树 | 主配方 |
| 3 | 暖火 | 暖火 | 暖火壁炉 | 主配方 |
| 4 | 星光 | 星光 | 圣诞魔尘 | 主配方 |
| 5 | 冰雪 | 松木 | 围巾企鹅 | 主配方 |
| 6 | 冰雪 | 暖火 | 热可可 | 主配方 |
| 7 | 冰雪 | 星光 | 冰晶雪花 | 主配方 |
| 8 | 松木 | 暖火 | 圣诞暖烛 | 主配方 |
| 9 | 松木 | 星光 | 圣诞礼盒 | 主配方 |
| 10 | 暖火 | 星光 | 金色铃铛 | 主配方 |
| 11 | 热可可 | 暖火 | 冬日糖霜 | 主配方 |
| 12 | 热可可 | 冰雪 | 冬日糖霜 | 副配方 |
| 13 | 冬日糖霜 | 暖火 | 香烤姜饼 | 主配方 |
| 14 | 冬日糖霜 | 松木 | 香烤姜饼 | 副配方 |
| 15 | 圣诞魔尘 | 暖火 | 红金丝带 | 主配方 |
| 16 | 圣诞礼盒 | 暖火 | 红金丝带 | 副配方 |
| 17 | 冰晶雪花 | 冰雪 | 晶莹冬霜 | 主配方 |
| 18 | 冬日糖霜 | 晶莹冬霜 | 拐杖糖罐 | 主配方 |
| 19 | 冬日糖霜 | 冰晶雪花 | 拐杖糖罐 | 副配方 |
| 20 | 冰晶雪花 | 蹦跳雪人 | 雪景水晶球 | 主配方 |
| 21 | 冰晶雪花 | 客厅圣诞树 | 雪景水晶球 | 副配方 |
| 22 | 香烤姜饼 | 香烤姜饼 | 暖光姜饼屋 | 主配方 |
| 23 | 香烤姜饼 | 暖火壁炉 | 暖光姜饼屋 | 副配方 |
| 24 | 金色铃铛 | 星光 | 圣诞八音盒 | 主配方 |
| 25 | 金色铃铛 | 圣诞礼盒 | 圣诞八音盒 | 副配方 |
| 26 | 红金丝带 | 冰雪 | 圣诞绒帽 | 主配方 |
| 27 | 圣诞礼盒 | 冰雪 | 圣诞绒帽 | 副配方 |
| 28 | 金色铃铛 | 冰雪 | 红鼻驯鹿 | 主配方 |
| 29 | 金色铃铛 | 蹦跳雪人 | 红鼻驯鹿 | 副配方 |
| 30 | 晶莹冬霜 | 圣诞魔尘 | 星尾雪狐 | 主配方 |
| 31 | 冰晶雪花 | 暖火 | 星尾雪狐 | 副配方 |
| 32 | 香烤姜饼 | 圣诞魔尘 | 奔跑姜饼人 | 主配方 |
| 33 | 香烤姜饼 | 星光 | 奔跑姜饼人 | 副配方 |
| 34 | 圣诞魔尘 | 圣诞礼盒 | 提灯小精灵 | 主配方 |
| 35 | 圣诞魔尘 | 松木 | 提灯小精灵 | 副配方 |
| 36 | 客厅圣诞树 | 星光 | 星光圣诞树 | 主配方 |
| 37 | 客厅圣诞树 | 暖金彩灯串 | 星光圣诞树 | 副配方 |
| 38 | 红鼻驯鹿 | 圣诞礼盒 | 驯鹿雪橇 | 主配方 |
| 39 | 红鼻驯鹿 | 星光 | 驯鹿雪橇 | 副配方 |
| 40 | 松木 | 红金丝带 | 冬青花环 | 主配方 |
| 41 | 松木 | 金色铃铛 | 冬青花环 | 副配方 |
| 42 | 暖火壁炉 | 红金丝带 | 暖红圣诞袜 | 主配方 |
| 43 | 暖火壁炉 | 圣诞礼盒 | 暖红圣诞袜 | 副配方 |
| 44 | 冰晶雪花 | 圣诞暖烛 | 冰花魔法窗 | 主配方 |
| 45 | 晶莹冬霜 | 金色铃铛 | 冰花魔法窗 | 副配方 |
| 46 | 圣诞暖烛 | 星光 | 暖金彩灯串 | 主配方 |
| 47 | 圣诞暖烛 | 圣诞魔尘 | 暖金彩灯串 | 副配方 |
| 48 | 晶莹冬霜 | 冰雪 | 全屋飘雪 | 主配方 |
| 49 | 晶莹冬霜 | 冰晶雪花 | 全屋飘雪 | 副配方 |
| 50 | 全屋飘雪 | 冰晶雪花 | 冰雪奇境 | 主配方 |
| 51 | 全屋飘雪 | 蹦跳雪人 | 冰雪奇境 | 副配方 |
| 52 | 全屋飘雪 | 星光 | 圣诞极光 | 主配方 |
| 53 | 冰雪奇境 | 圣诞魔尘 | 圣诞极光 | 副配方 |
| 54 | 星光圣诞树 | 驯鹿雪橇 | 圣诞奇迹 | 主配方 |
| 55 | 圣诞极光 | 星光圣诞树 | 圣诞奇迹 | 副配方 |
| 56 | 圣诞极光 | 驯鹿雪橇 | 圣诞奇迹 | 副配方 |
