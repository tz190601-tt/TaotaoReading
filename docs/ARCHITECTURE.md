# 涛涛阅读 · 技术方案与路线图

目标：对标并超越商业级阅读软件（微信读书 / Moon+ Reader 级别体验），支持 Legado 兼容的自定义书源，界面采用苹果「液态玻璃」设计语言。原则：质量优先，不赶工降质。

## 技术选型（结合本机构建约束）

- 语言/框架：Java + Android 原生 View 体系自绘。项目提供 Gradle Wrapper，同时保留 SDK 手动管线（aapt2/javac/d8），用于无法启动 Gradle 的环境；不引入 Compose 与 AndroidX。原生 View + Canvas 自绘更适合阅读器的排版、翻页和玻璃采样。
- 依赖策略：只引入可独立打包的纯 Java 库；Gradle 从 Maven Central 解析，Windows 手动构建脚本按固定版本下载到 `.build/cache/` 并校验 SHA-256：
  - Jsoup（HTML 解析 + CSS 选择器）
  - JsoupXpath（XPath 规则）
  - Rhino（JS 规则引擎，与 Legado 生态 100% 兼容的决定性选择）
  - JSON 解析优先用 Android 内置 org.json；JSONPath 视需要再引 Jayway
  - 网络用 HttpURLConnection 自封装（超时、限速、CookieJar、GBK 等编码处理）
- 数据：SQLite（框架 SQLiteOpenHelper）存书架/进度/书源/规则/整本下载；临时正文按「书源+章节URL」缓存，永久下载正文独立保存。

## 分层架构

- `ui`：书架 / 发现 / 书源 / 我的 四 Tab；阅读页；设置 Sheet；液态玻璃组件库（GlassView 家族）。
- `reader`：排版分页引擎（字符偏移进度模型）、翻页动画（可插拔 PageAnim：滑动/覆盖/滚动/仿真/无动画）、阅读设置（全局默认 + 单书覆盖、主题预设可保存）。
- `source`：Legado 兼容规则引擎——AnalyzeUrl（URL 模板 + `,{}` 选项）、AnalyzeRule（Default/CSS/XPath/JSONPath/Regex/JS 五种分发 + `##` 替换 + `&&/||/%%` 组合）、多源并发搜索（单源限速+超时隔离）、详情/目录/正文抓取与分页拼接、换源。
- `data`：书架与进度、本地导入（TXT 智能分章、EPUB 解析）、净化规则、临时缓存、整本下载与离线正文、WebDAV 备份（后置）。

## 液态玻璃落地（控件层专用，正文层不用）

- 用在：底部 Tab 胶囊栏、阅读菜单顶/底栏、排版设置 Sheet、搜索框、悬浮按钮、详情页底部操作条、弹窗。
- 实现路线（2026-11-30 酷安调研定版，详见 `docs/coolapk-glass-research.md`）：酷安 v16.6.1 用的是 Kyant0 的 Backdrop（Compose，本项目用不了其代码），但其材质配方数值可 1:1 抄。View 体系用 **vendor Dimezis BlurView 源码**（纯 Java、Apache-2.0、改包名 `com.taotao.reading.glass`）：BlurTarget 把内容层录制到 RenderNode，BlurView 用 RenderEffect 链加工后重绘，采样近零开销；三后端覆盖 API 26+（31+ RenderEffect / 29–30 OpenGL / <29 RenderScript 降采样）。
- 真折射（lens）在 View 体系无公开 API，第一版不做；做扎实「背景模糊 + tint + 边缘高光 + 弹簧指示器」档——正是酷安三档材质中的第二档。组件接口按"材质可替换"设计，未来可换引擎。
- 材质三档做成设置项（对齐酷安）：背景模糊（默认）/ 半透明（省电或低端机）/ 液态玻璃（预留）。帧率持续 <50fps 时自动升降采样档并提示切半透明。
- 底栏定版参数：悬浮胶囊左右边距 16dp、底部 inset+12dp、高 60dp 全圆角；模糊半径 20 起调；tint 浅色 #FAFAFA@40%、深色 #121212@45%；0.7dp 白色渐变描边（顶部 0.55→底部 0.08）+ 内侧顶部高光；elevation 10dp；选中指示器 42dp 胶囊、可拖拽跟手、弹簧动效（stiffness ~380、dampingRatio ~0.78）。
- 排版默认：字号 17–18sp、行距 1.7、边距 20dp、段距 0.5em 与首行缩进二选一；主题五档（纯白/纸皮黄/护眼绿/浅灰/夜间深灰）+ 自定义；页眉页脚弱显示（章节名、页码、时间、电量）。

## 开发阶段

1. **地基**：项目分层骨架、液态玻璃组件库、四 Tab 导航框架、书架 UI（网格/列表双视图、3:4 封面、进度与更新角标）、SQLite 数据层。
2. **阅读器内核**：TXT 导入与智能分章、Canvas 分页排版引擎、滑动/滚动翻页、点击三分区、菜单与进度条、设置面板（Kindle 三组结构 + 主题预设）、夜间/护眼。
3. **书源引擎**：Legado 书源导入/管理、规则引擎全语法、并发搜索、详情/目录/正文、换源、正文缓存与预下载。
4. **进阶格式与体验**：EPUB 解析、仿真翻页、发现页（书源 explore）、净化规则、划线笔记、听书（系统 TTS）。
5. **打磨发布**：动效与性能优化、降级与无障碍、应用图标、正式签名与发布检查。

## 合规

不内置任何书源、不提供书源合集；书源由用户自行导入。应用定位为阅读工具。
