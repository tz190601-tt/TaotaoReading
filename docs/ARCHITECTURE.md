# 涛涛万象 · 技术架构

现行版本见 [README](../README.md)。构建版本由 [app/build.gradle](../app/build.gradle) 声明，VersionConsistencyTest 对照 Manifest、README 和 CHANGELOG 校验。

## 运行结构

- MainActivity 管理万象、书架、影视、音乐、我的五栏，以及窗口边距和底部导航。界面使用 Java、Android 原生 View 与 Canvas，阅读器正文与玻璃控件分层。
- HomePage 先加载最近项目、收藏与歌单摘要。搜索范围包含音乐时按需读取曲库，在线结果独立刷新。书源、影视源和音乐源通过用户导入管理。
- 阅读链路由书源解析、章节抓取、离线存储、排版与进度保存组成。网络使用 HttpURLConnection 和 WebView，规则处理使用 Jsoup、JsoupXpath 和 Rhino。
- 影视列表与全局搜索共用 CmsPages 过滤分类和翻页。站点配置变更后丢弃分类缓存。视频和音乐播放使用 AndroidX Media3，支持 HLS。
- MusicSearchTasks 限制并发并取消过期搜索。MusicPlaybackService 持有播放器与媒体会话，PlaybackRequest 记录异步解析期间的播放意图，QueueRevision 区分队列顺序和曲目资料变更。
- SQLiteOpenHelper 管理书架、离线正文、来源、影视记录、音乐曲库和队列。BackupStore 负责数据导入与恢复。聚合导入沿用本机已有书源开关，新书源启用。
- 日常构建使用项目 Gradle Wrapper。Windows 入口为 build.ps1，CI 执行 JVM 自测及 Lint。手动构建路径的限制见 README。

---

## 历史设计与决策

以下保留立项方案、早期依赖约束和旧版模块图，便于追溯。开发时请以上述运行结构和当前源码为准。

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
- 实现路线（2026-11-30 酷安调研定版）：酷安 v16.6.1 用的是 Kyant0 的 Backdrop（Compose，本项目用不了其代码），但其材质配方数值可 1:1 抄。View 体系用 **vendor Dimezis BlurView 源码**（纯 Java、Apache-2.0、改包名 `com.taotao.reading.glass`）：BlurTarget 把内容层录制到 RenderNode，BlurView 用 RenderEffect 链加工后重绘，采样近零开销；三后端覆盖 API 26+（31+ RenderEffect / 29–30 OpenGL / <29 RenderScript 降采样）。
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

## 历史架构（v1.3.0 审查基线，2026-12-04）

> 上文是立项方案；本节记录实现现状，供后续维护对齐。方案与现状的主要分歧：
> 玻璃材质三档设置项已于 v1.2.0 按产品定版取消（恒开液态玻璃）；主题由五档
> 收敛为「晴空」一套 + 独立夜间模式；翻页仿真模型已经历条带（v1.1.x）→
> 网格曲面（v1.2.0）两代，本节按网格一代描述。

### 模块图（包 → 职责 → 关键类）

```
MainActivity（四 Tab 容器 + 启动迁移）
├─ ui        页面与组件：BookshelfPage / DiscoverPage / SourcesPage / MinePage、
│            BookDetailActivity、ThemeActivity、ReplaceRulesActivity、
│            SourceLoginActivity（WebView 登录）、Design（视觉常量）、
│            AppThemes（主题注册表 + 存量迁移）、Widgets / GlassDialog / Icons
├─ reader    阅读器：ReaderActivity（生命周期/菜单/TTS 编排）+ ReaderView
│            （排版绘制与翻页合成）、Paginator / ChapterSplitter / Justify（纯类）、
│            CurlGesture → CurlRoll（基准几何）→ CurlMesh（网格曲面，纯类）、
│            PageCurlGeometry（OOM 回落平面折叠）、ReaderSettings、TtsPlayer
├─ source    书源引擎：SourceEngine（抓取编排）、AnalyzeRule（规则分发）、
│            JsEngine（Rhino 沙箱）、CharsetDecider（解码择优，纯类）、
│            SearchRanker（纯类）、SourceChanger / LoginUrlResolver
├─ data      数据层：DbHelper（SQLite）、BookDao / SourceDao / ReplaceDao、
│            ContentCache / DownloadedStore、BookDownloader（单线程串行下载）、
│            TxtImporter / EpubImporter（共用 util/IoFiles 读 Uri）
├─ glass     液态玻璃：vendor BlurView 家族（glass.blur）+ GlassBar /
│            GlassTabBar / GlassHelper / TabIconBounce（纯类）
└─ util      基础设施：App（双线程池：io / searchIo）、Http（HttpURLConnection
             封装：编码择优、Cookie、重定向、16MB 上限）、Json（自研解析）、
             SourceCookies、Prefs、FriendlyError、IoFiles、Dimen 等
```

### 关键链路

- **搜索**：DiscoverPage → App.searchIo 扇出 → SourceEngine.search（单源 8s
  请求超时 / 12s JS 预算）→ 每批结果回主线程经 SearchRanker 流式重排 →
  25s 看门狗或「免登录源全回 + 已有精确匹配」提前收尾。
- **正文**：ReaderActivity → 按「永久下载（DownloadedStore）> 临时缓存
  （ContentCache）> 在线抓取（SourceEngine.fetchContent）」取章 → Paginator
  分页 → ReaderView 绘制；进度经 BookDao.updateProgress 落库。
- **仿真翻页**：触摸 → CurlGesture（手势/角部锚定）→ CurlRoll.compute
  （折线、卷径、切点）→ CurlMesh.compute（192×224 网格顶点曲面嵌入 +
  逐顶点 facing/明暗）→ ReaderView.drawCurlMesh 分遍 drawBitmapMesh 合成；
  位图分配失败置 curlBitmapsDisabled，本次内容周期回落 PageCurlGeometry。
- **登录**：SourcesPage → SourceLoginActivity（WebView，JS/DOM 开、
  file/content 访问关）→ CookieManager 同步到 SourceCookies（per-source
  持久化）→ Http 请求自动携带并滚动吸收 Set-Cookie。

### 审查决策记录

产品级定稿决策见 `docs/DECISIONS.md`（图标、默认翻页等红线以该文件为准）。
