# PICO Vibe Lab 上架发布清单（合成圣诞树）

> 本文档严格对齐本机 `pico-release-cli-cn 0.1.16` 校验规则生成，全部本地素材已通过尺寸、格式、体积、视觉复检与字符数校验。

---

## 1. 上架材料总览

| 类别 | 字段 / 文件 | 官方要求（`pico-release-cli-cn 0.1.16`） | 当前状态 |
|---|---|---|---|
| **核心配置** | `vibelab.yaml` | 必填配置清单，提交至 Git 仓库根目录 | ✅ 已生成并通过校验 |
| **开源协议** | `LICENSE` | 推荐 MIT 协议便于公开仓库审核 | ✅ 已生成 |
| **应用名称** | `app.name` | `1–50` 字符 | ✅ `合成圣诞树`（`Merge Christmas Tree`，已同步 APK `app_name` 与宣传片） |
| **一句话简介** | `app.slogan` | `1–80` 字符 | ✅ 已编写 |
| **详细介绍** | `app.description` | `1–1,000` 字符，支持 Markdown | ✅ 已编写（覆盖 37 元素/56 配方、全屋 MR、抓抛、装扮与 30s 演示） |
| **内容分类/标签** | `app.category` / `app.tags` | `game` / 严格单选 1 个预设 key | ✅ `game` / `vibelab_server_vibe_app_tag_casual_puzzle` |
| **应用图标** | `vibelab/assets/icon_1024x1024.jpg` | `1024×1024`，JPG/PNG，`≤ 4 MB` | ✅ `1024×1024` JPG，`0.38 MiB`（Nano Banana 满底直角正方形 3D 渲染，**零圆框/零圆角/零文字**，已通过 22%/28% 圆角与 50% 圆形裁切安全区验证） |
| **宽幅宣传海报** | `vibelab/assets/cover_landscape_2560x1440.jpg` | `2560×1440`（16:9），JPG/PNG，`≤ 5 MB` | ✅ `2560×1440` JPG，`1.01 MiB`（方案 A 定稿：壁炉左移 100% 无遮挡 + 旺火提亮全屋暖冬光影 + 炉台上方「合成圣诞树」香槟金立体金属 2.5K 排版） |
| **详情页截图（7 张）** | `vibelab/assets/detail_01..07_*.jpg` | `1–7` 张，`2560×1440`，JPG/PNG，每张 `≤ 5 MB` | ✅ 7 张满屏无黑边 2.5K 图文详情卡（统一编号标签 + 标题 + 卖点说明，每张 `0.51–0.77 MiB`） |
| **商店宣传视频** | `docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4` | MP4（`ftyp`），`0 < size ≤ 500 MB`，最多 3 个 | ✅ 26,568,514 B（25.338 MiB） · `1920×1080` · 60 fps · 38.50 s · H.264 5.324 Mbps · AAC 立体声。22.50–29.70 s 采用三段 V7 实机录屏，按时间戳融合相邻帧 |
| **循环预览 GIF** | `docs/showcase/store_trailer_preview.gif` | 仓库展示用，非上架必填项 | ✅ 4,901,396 B（4.674 MiB） · `640×360` · 60 帧 · 9.60 s（6.25 fps），含旺火壁炉开场与其余六幕 |
| **视频封面** | `vibelab/assets/trailer_cover_2560x1440.jpg` | `2560×1440`，JPG/PNG，`≤ 5 MB` | ✅ 1,061,585 B（1.012 MiB） · `2560×1440` JPG。与定稿海报共用 `store_poster_bg.png`，左上角的香槟金标题、片长徽章与播放按钮避开炉台烛火和树顶星 |
| **版本信息** | `version.name` / `version.notes` | 各 `1–50` / `1–1,000` 字符 | ✅ `1.0.0` + 完整首发说明（首行已备注「参加「圣诞空间奇境」征集赛」） |
| **联系邮箱** | `version.contact_email` | 可选，合法邮箱，`≤ 155` UTF-8 字节 | ⚠️ 请提交前确认（已沿用历史值 `aq52@qq.com`） |
| **审核说明** | `version.review_notes` | 可选，`≤ 1,000` 字符 | ✅ 5 步可直接照做的实操验证说明 |
| **构建元数据** | `build.*` | GitHub 仓库地址、`public/private`、`android_spatial`、AI 工具/模型、特性标签、队友（`≤3`） | ⚠️ 请确认仓库地址与可见性 |
| **云端打包验证** | `dist/app-release-unsigned.apk` | DevBox `:app:testDebugUnitTest` + `:app:assembleRelease`（含 `:app:lintVitalRelease`） | ✅ `36 MB` / `3` DEX / `0` Material / `56/56` `ZIP_STORED` |

---

## 2. 详情页 7 张 2.5K 图文详情卡说明

1. `vibelab/assets/detail_01_fullroom_night.jpg` — **01 · 零配置全屋 MR**：真实客厅 · 一秒合成圣诞奇境
2. `vibelab/assets/detail_02_fullroom_day.jpg` — **02 · 多房型日夜自适应**：客厅卧室展厅 · 开箱即用透视通透
3. `vibelab/assets/detail_03_fireplace_realtime.jpg` — **03 · 动态流火与暖冬光影**：16 帧流火壁炉 · 点亮全屋暖冬氛围
4. `vibelab/assets/detail_04_two_hand_alchemy.jpg` — **04 · 双手空间炼金**：双手合球合成 · 37 种圣诞魔法元素
5. `vibelab/assets/detail_05_fox_throw_interaction.jpg` — **05 · 鲜活生灵互动**：掌心抓起扑腾 · 甩手抛飞 Q 弹回弹
6. `vibelab/assets/detail_06_reindeer_dressup.jpg` — **06 · 小饰品自由装扮**：亲手戴圣诞帽 · 为壁炉圣诞树挂袜
7. `vibelab/assets/detail_07_sleigh_grand_finale.jpg` — **07 · 全屋圣诞奇迹**：驯鹿雪橇环屋飞翔 · 一键 30s 奇境

> *四重裁切验证图*：`docs/showcase/icon_device_crop_qa.png`（满底正方形 / 22% 圆角 / 28% 深圆角 / 50% 圆形）；*商店图片排版脚本*：`tools/vibelab/build_vibelab_pack.swift`；*合规校验脚本*：`python3 tools/vibelab/validate_vibelab.py`。

---

## 3. 提交前请人工确认的字段

1. `build.repo_url`: 已设为 `https://github.com/Grayon/ChristmasWonderland`（可按需调整）。
2. `build.repo_visibility`: 默认 `public`（如改 `private`，`pico-release-cli-cn add` 会返回 Deploy Key）。
3. `version.contact_email`: 沿用历史配置 `aq52@qq.com`，如有变动请修改。
4. `build.teammates`: 当前为空数组 `[]`（最多 3 人，每人 ≤ 20 字符）。

---

## 4. 一键发布步骤（确认上述字段后执行）

```bash
# 1. 创建 GitHub 仓库并推送当前源码与 vibelab.yaml
gh repo create Grayon/ChristmasWonderland --public --source=. --remote=origin --push

# 2. 校验本地配置与素材并创建 Vibe Lab 云端草稿（会自动回写 app.id）
pico-release-cli-cn add

# 3. 提交回写的 app.id 后生成 preview_url
git add vibelab.yaml && git commit -m "chore(vibelab): record app.id" && git push
pico-release-cli-cn commit

# 4. 打开 preview_url 人工核对并勾选协议后正式提交审核
pico-release-cli-cn push --wait

# 5. 查看审核与构建状态
pico-release-cli-cn state
```
