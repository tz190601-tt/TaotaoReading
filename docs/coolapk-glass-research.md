# 酷安底栏「液态玻璃」实现调研报告

调研时间：2026-11-30。目标：指导涛涛阅读（纯 Java + 原生 View、手动构建、无 Gradle）实现酷安式悬浮玻璃底栏。

## 一、结论先行

1. **酷安的液态玻璃不是自研的**：酷安 v16.6.1 官方更新日志原文写明——「全新液态玻璃设计风格（需要安卓13及以上系统），向 @Kyant0 的 AndroidLiquidGlass 开源致谢；支持材质选择：液态玻璃、背景模糊、半透明」。即酷安在 App 内并存三档材质：**液态玻璃（Kyant0 的 Backdrop 库，AGSL 着色器折射）/ 背景模糊 / 半透明**，后两档就是它的降级策略。
2. **Backdrop 是 Compose 库**（Kotlin、Compose Multiplatform、靠 Gradle/Maven 依赖链分发），本项目用不了它的代码；但它的**材质配方数值可以 1:1 抄**，作为自研实现的调参目标。
3. **原生 View 体系实现"同窗背后模糊"的唯一成熟路线是 BlurView（Dimezis）的 BlurTarget + RenderNode 录制重放**。推荐 **vendor BlurView 源码**（纯 Java、无构建系统耦合），不推荐自研采样模糊。
4. **真折射（lens）在 View 体系没有公开 API**，第一版做不到也不必做：做扎实「背景模糊 + tint + 边缘高光 + 弹簧指示器」这一档（正是酷安三档中的第二档），视觉上就是用户认知里的酷安玻璃底栏。

## 二、酷安底栏的视觉特征与实现来源

### 2.1 官方信息（可查证）

- 酷安 v16.6.1 更新日志（多个下载站转载的官方日志一致）：液态玻璃需 **Android 13（API 33）及以上**——因为 Backdrop 的折射依赖 AGSL（`android.graphics.RuntimeShader`，API 33 引入）；模糊档走 `RenderEffect`（API 31+）。低于此版本自动落到背景模糊/半透明档。
- 材质三档用户可选：液态玻璃 / 背景模糊 / 半透明。这本身就是给我们的降级策略模板。

### 2.2 视觉特征（综合官方截图、复刻者与用户讨论）

- **悬浮胶囊**：底栏不再通栏贴边，而是左右留边距、底部抬离屏幕边缘的圆角胶囊，内容滚动时从胶囊下方穿过，玻璃实时采样背后内容。
- **选中指示器是独立小胶囊**：可**拖拽跟手**滑动（不只是点击切换），拖动时指示器带折射/色散与轻微放大，松手弹簧回弹到位——这是 Backdrop 的招牌交互。第三方开发者复刻酷安底栏时确认：「用的 Kyant0/AndroidLiquidGlass，和酷安一样的效果，拖起来还会折射」（Linux.do 酷DO 项目讨论）。
- **表面处理**：半透明 tint 垫底保可读性、边缘一圈高光描边、柔和投影让胶囊"浮"在内容上；图标+小字标签，选中态变色。
- 注意坑（用户实测反馈）：悬浮栏位置偏高时容易挡拇指手势——本项目底边距不要贪高。

### 2.3 Backdrop 的原理（三步，理解配方的前提）

1. **录制**：`Modifier.layerBackdrop` 把背景内容层录进一个 `GraphicsLayer` 离屏 GPU 纹理，每帧更新；
2. **采样**：玻璃元素用 `drawBackdrop` 按屏幕坐标对齐采样这张纹理；
3. **加工**：effects 顺序固定为 `vibrancy()`（饱和度 ×1.5）→ `blur()` → `lens()`（SDF 折射 AGSL 着色器，边缘弯折背景 + 可选色散），然后 `onDrawSurface` 叠一层克制的 tint，最后锐利地画图标文字——"背景糊、内容锐"的对比就是玻璃感来源。

**底栏官方配方（Backdrop Catalog 的 LiquidBottomTabs，可直接当调参目标）**：

| 项 | 值 |
|---|---|
| 形状 | Capsule（全圆角胶囊） |
| effects | vibrancy → blur **8dp** → lens（折射高度 H=24dp、折射量 A=24dp） |
| tint（barContainer） | 浅色 `#FAFAFA @ 40%`；深色 `#121212 @ 40%` |
| 选中指示器 | 仅 lens，随拖动进度 p 缩放：H=10dp×p、A=14dp×p，带色散；tint 浅色 Black 10% / 深色 White 10%，附高光+投影+内阴影 |
| 高光/阴影 | 默认方向性高光（顶部亮边）+ 柔和投影 |

## 三、原生 View 体系的技术路线对比

### 3.1 Dimezis BlurView（推荐路线）

- **仓库**：github.com/Dimezis/BlurView，约 **4,075 stars**，Apache-2.0，最新版 **4.0.0**，2016 年至今持续维护（354 次提交、33 个 release；2026 年仍在合入新后端 PR），是 View 体系背景模糊的事实标准。
- **原理（v3 起大改）**：布局上把要被模糊的内容层包进 `BlurTarget`，其绘制被录制到一个 `RenderNode`；`BlurView` 绘制时把这份 RenderNode 用 RenderEffect 链（`RenderEffect.createBlurEffect` 等）加工后重绘到自己所在的矩形区域，并裁剪圆角，再把子 View（图标文字）锐利地叠在上面。快照是硬件加速的显示列表引用，**采样近零开销**，内容滚动时自动同步，不需要每帧重绘内容层。
- **三条后端按系统版本自动切换**：
  - API 31+：RenderNode + RenderEffect，模糊在系统 RenderThread 执行，最省电、最稳；
  - API 29–30：OpenGL 同步路径（两遍可分离高斯，写 HardwareBuffer，同帧绘制）；
  - API <29：PreDraw 软件快照 + RenderScript + 降采样（scaleFactor 默认 4）兜底。
- **用法（伪代码）**：

```java
BlurTarget target = findViewById(R.id.contentTarget); // 包住内容层的容器
blurView.setupWith(target)
        .setFrameClearDrawable(windowBackground) // 根布局透明区域多时防发灰
        .setBlurRadius(20f);                     // 半径语义随后端/降采样倍率变化
// 圆角：给 BlurView 设圆角背景 drawable + setOutlineProvider(BACKGROUND) + setClipToOutline(true)
```

- **坑**：① SurfaceView 系内容（视频、地图、GLSurfaceView）无法被模糊，TextureView 仅 API 31+ 可模糊——阅读 App 是普通 View 列表，不受影响；② 三条后端的模糊核实现不同，大半径下观感略有差异，需真机各看一眼；③ BlurTarget 不能包含指向它自己的 BlurView（布局时注意层级：内容层与底栏是兄弟节点）。

### 3.2 自研采样模糊（不推荐）

老路线：监听滚动 → 把内容层 `draw()` 到一张降采样（1/4~1/6）的离屏 Bitmap → CPU/GPU 高斯模糊 → 贴回底栏区域。问题是结构性的：滚动时要么持续 `invalidate` 自刷（BlurKit、RealtimeBlurView 正是因此被 BlurView 官方 README 点名批评，耗电且掉帧），要么模糊滞后内容 1–2 帧出现"拖影错位"。阅读 App 的书架/正文都是长滚动列表，这个缺陷会被无限放大。自研做到 BlurView 同等水平等于重写其 RenderNode 录制、坐标变换、动画同步逻辑——它踩了 9 年的坑，没有理由重踩。

### 3.3 RenderEffect 的定位（别误用）

`RenderEffect.createBlurEffect`（API 31+）只模糊 **View 自身的内容**，不采样它背后的东西；`View.setRenderEffect` 同理。View 体系至今没有公开的 backdrop 采样原语（真正的 `RenderNode.setBackdropRenderEffect` 要等 Android 17 QPR2 / API 37.2，约 2026 年末，装机量为零）。所以"给底栏挂个 RenderEffect"做不出背后模糊——必须走 BlurTarget 式录制重放，这正是 BlurView 的存在意义。

### 3.4 窗口级模糊（用不上，只能当知识储备）

`window.setBlurBehindRadius / setBackgroundBlurRadius`（API 31+）模糊的是**本窗口背后的其他窗口/桌面**，不是同一个窗口内的内容层，解决不了同窗底栏问题，只适合对话框、独立浮窗。且限制重重：OEM 需打开 `ro.surface_flinger.supports_background_blur`、开发者选项「允许窗口级模糊」、省电模式与系统服务器可随时禁用、国内 ROM 普遍阉割或行为不一致；官方要求注册 `addCrossWindowBlurEnabledListener` 并准备无模糊回退。**结论：本项目不依赖它。**

### 3.5 Haze 与 Backdrop（为何只借配方不借代码）

- **Haze**（Chris Banes）：Compose 版的 BlurView 等价物（同样的 RenderNode+RenderEffect 思路）。
- **Backdrop**（Kyant0）：酷安同款折射引擎，约 4.5k–4.9k stars，Apache-2.0，现行版 2.0.1（坐标 `io.github.kyant0:backdrop`）。
- 两者都要求 Compose 运行时 + Kotlin + Gradle 依赖解析；本项目是手动 aapt2/javac/d8 管线 + 纯 Java，引入它们等于引入整个 Compose 工具链，不可行。**借它们的数值配方与分档思想即可**（见 §2.3、§5）。

## 四、明确推荐：vendor BlurView 源码

**方案**：把 BlurView library 模块的核心 Java 源码拷入项目（改包名如 `com.taotao.reading.glass`），随项目一起用 javac 编译，不引入任何二进制依赖。

理由：

1. 它是纯 Java、只依赖 Android 框架 API（少量 `androidx.annotation` 注解可直接剥离或保留空注解），与手动管线天然兼容；
2. 三档后端（RenderEffect / OpenGL / RenderScript）一次到位，覆盖 API 26+（本项目 minSdk 26）；
3. 工作量对比：vendor 集成约 **0.5–1 天**（拷源码、改包名、剥注解、布局改造、双机型验证）+ **半天调参**；自研等价物保守 **3–5 天**且质量风险高；
4. Apache-2.0 允许商用与修改，保留版权声明即可。

**降级策略（与酷安三档对齐，做成设置项）**：

| 档位 | 条件 | 表现 |
|---|---|---|
| 背景模糊（默认） | API 31+ 走 RenderEffect；29–30 OpenGL；<29 RenderScript 降采样 | 实时背后模糊 + tint + 高光描边 |
| 半透明 | 用户手动选 / 省电模式 / 低端机帧率不达标时自动建议 | 关模糊，仅 tint + 描边（酷安第三档） |
| 液态玻璃（预留） | 未来若迁移 Compose 或系统提供 View 级 backdrop API | 换引擎不换组件接口，第一版先不做折射 |

组件接口按"材质可替换"设计：底栏组件只暴露 `setMaterial(模糊/半透明)`、tint、圆角、指示器动画等参数，内部实现可换。

## 五、酷安式底栏参数建议（涛涛阅读定版值）

| 参数 | 建议值 | 说明 |
|---|---|---|
| 形态 | 悬浮胶囊，左右边距 **16dp**，底部边距 = 手势导航 inset + **12dp** | 别学某些复刻版抬太高挡手势 |
| 高度 | **60dp**（含内边距），圆角 = 高度/2（全圆角） | 酷安与 Backdrop BottomBar 均为 60dp 级胶囊 |
| 内容避让 | 列表底部 padding = 栏高 + 底边距 + **16dp** | 保证最后一行能滚出胶囊下方 |
| 模糊半径 | BlurView `setBlurRadius(20f)` 起调，API 31+ scaleFactor 取 **1–2** 保边缘锐利；<31 取 **4** | BlurView 半径语义与降采样耦合，31+ 上 radius 20 × scale 3 ≈ radius 60 × scale 1 |
| tint | 浅色 `#FAFAFA` alpha **40%**（`blurOverlayColor = #66FAFAFA`）；深色 `#121212` alpha **45%** | 直接采用 Backdrop barContainer 原值，深色略加深保对比度 |
| 描边 | **0.7dp** 白色渐变描边：顶部 alpha 0.55 → 两侧 0.18 → 底部 0.08 | GradientDrawable 做不了渐变描边，在底栏 View 的 onDraw 里用 LinearGradient + stroke 圆角矩形自绘 |
| 顶部高光 | 内侧顶部一道白色渐变（alpha 0.22 → 0，高约栏高 45%） | 与描边一起画，模拟玻璃上缘受光 |
| 投影 | elevation **10dp**，或自绘向下 8dp、黑色 alpha 15% 的柔和阴影 | 让胶囊浮起来；用 elevation 需给 BlurView 设 outline |
| 选中指示器 | 内嵌胶囊，高 **42dp**，浅色 tint Black **9%** / 深色 White **10%**（或品牌色 14%） | 对齐 Backdrop selectionIndicator 的 tint 量级 |
| 指示器动效 | SpringAnimation（stiffness ~380、dampingRatio ~0.78）滑动；支持**拖拽跟手**，拖动时指示器放大至 1.06 并触发一次轻触觉反馈，松手弹簧归位 | 复刻酷安/Backdrop 的招牌交互；View 体系用 DynamicAnimation 的 SpringAnimation（需 AndroidX）——无 AndroidX 时用 Spring 物理公式手写 ValueAnimator 驱动，约 60 行 |
| 图标/文字 | 图标 24dp，标签 10.5sp，选中色品牌绿/深灰，未选 55% 透明度 | 酷安为图标+小字形态 |
| 帧率保护 | 滚动帧率持续 <50fps 时自动把 scaleFactor 升一档；仍不行提示切半透明档 | 阅读 App 长时运行，功耗优先 |

## 六、来源

- 酷安 v16.6.1 官方更新日志（液态玻璃致谢 Kyant0、三档材质、需 Android 13+）：https://www.139y.com/android/512289.html
- Kyant0/AndroidLiquidGlass（Backdrop）：https://github.com/Kyant0/AndroidLiquidGlass ；文档 https://kyant.gitbook.io/backdrop
- Backdrop 源码走读与材质配方表（BottomBar blur 8dp / lens 24·24 / barContainer 40% 等）：https://sitong-zhang.github.io/apple-liquid-glass-guide/docs/09-How-Liquid-Glass-Is-Implemented.html ；https://sitong-zhang.github.io/apple-liquid-glass-guide/docs/04-Material-Recipe-Table.html
- 第三方复刻酷安底栏的开发者讨论（拖拽折射、集成 Kyant0 源码）：https://linux.do/t/topic/3019597
- Dimezis BlurView 仓库（4,075 stars、v4.0.0、三后端与圆角用法）：https://github.com/Dimezis/BlurView ；3.0 变更说明：https://github.com/Dimezis/BlurView/blob/master/BlurView_3.0.md ；OpenGL 后端 PR：https://github.com/Dimezis/BlurView/pull/265
- Android 官方窗口模糊文档（OEM 开关、运行时禁用、回退要求）：https://source.android.com/devices/tech/display/window-blurs?hl=zh-cn
- 华为开发者论坛实测讨论（窗口模糊在国内机型不生效、RenderEffect 只模糊自身）：https://developer.huawei.com/consumer/cn/forum/topic/0204229981802452211
- 背景模糊路线综述（setBackdropRenderEffect 的 API 37.2 时间表、BlurTarget 路线论证）：https://github.com/lvlrsajjad/react-native-blur-overlay/blob/HEAD/docs/live-blur/RESEARCH-2026-09-16.md
