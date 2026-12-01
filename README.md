# 涛涛阅读

涛涛的专属 Android 阅读软件（Java + 原生 View 自绘）。

- 包名：`com.taotao.reading`
- 当前版本：`1.0.6`（versionCode 17），主线分支 `main`
- 构建：Windows 下运行 `.\build.ps1`，默认先跑 JVM 自测再生成 `TaotaoReading.apk`（debug 签名）。`-SkipTests` 只构建，`-SkipBuild` 只自测；Android Studio 可直接使用仓库内 Gradle Wrapper。
- 依赖：构建脚本从 Maven Central 下载固定版本依赖到 `.build/cache/` 并进行 SHA-256 校验，不向仓库提交 jar。
- 环境：JDK 17+、Android SDK Build-Tools 35、compileSdk 35（本机无 35 平台时使用已安装的更高版本 android.jar）；minSdk 26 / targetSdk 35。

## 已实现功能

### 页面与导航
- 书架、发现、书源、我的四个 Tab，主界面支持左右滑动切页。
- 书籍详情页、阅读器、净化规则管理页、主题选择页。
- 弹窗统一为 GlassDialog 玻璃组件，提示条统一走 Widgets。
- 净化规则页导入/导出三按钮等高单行、不折行。
- 书籍封面 3:4 卡片：在线封面按 centerCrop 缩放铺满；位图专用画笔与描边/进度画笔分开，避免 Paint alpha 跨帧残留导致封面发白；无图时按书名生成稳定渐变占位封面与底部进度线。
- 本地导入入口在无 DocumentsUI 文件选择器的设备上捕获 `ActivityNotFoundException`，给出提示而不闪退。
- 弹窗内多行输入框统一限高（屏幕高 40%）并开启内部滚动，长文本粘贴不会把按钮行挤出窗口。
- 书名、简介等文本截断走 TextTruncate，截断点不切断 emoji 等增补平面字符的高/低代理对，避免孤立代理渲染成坏字形。
- 净化规则存量迁移：首次启动在后台按内置 28 条标题/目录专用规则名单精确剔除旧版误入的规则，单事务提交；Prefs 标记保证只跑一次，失败不阻塞启动并在下次重试；新导入在源头跳过 `scopeContent=false` 的标题专用规则。

### 阅读器
- TXT 导入与智能分章；EPUB 导入解析。
- Canvas 排版分页、翻页动画、点击分区与阅读进度。
- 阅读设置：字号、行距、边距、纸色等全局与单书偏好。
- 整本下载：章节串行抓取、断点续下、失败章重试与汇总、取消后保留已下内容；阅读时按「永久下载 > 临时缓存 > 在线抓取」取正文，下载完成后可离线阅读。
- 听书：系统 TTS 朗读，含文本分段；朗读片段按代次隔离，过期会话结果不上屏。
- 章节加载失败时错误层铺满且不透明，消息、提示与重试按钮拆为独立视图，不与底层残留绘制叠在一起。

### 书源引擎（Legado 兼容）
- 书源导入、管理、分组与折叠状态持久化。
- 规则解析：Default / CSS / XPath / JSONPath / Regex / JS 分发，替换与组合规则。
- 单步提取器兼容 Legado 写法：`text`/`href` 等直接作用于列表项元素自身（修复条目本身即 `<a>` 时目录名/链接判空）；目录自动跳过 `javascript:`/`data:`/`#` 伪链接。
- 多源并发搜索、书籍详情、目录、正文抓取与分页拼接、换源。
- 正文缓存；净化规则导入导出与预览。
- 发现页按书源 explore 分类，搜索结果去重、状态文案状态机；搜索准备后台化；状态区上下两行布局，长错误文案与「← 分类」入口 chip 互不重叠。
- 搜索/换源扇出走独立搜索池，交互任务走独立交互池；搜索 45s 总预算到点强制收尾，已过截止期的排队任务免跑；单源 JS 累计预算 25s，到点该源后续 JS 直接超时收尾。
- 发现分类出口统一清洗：丢弃空 URL、含 undefined、非 URL 装饰行与纯符号标题行；坏 JSON 条目逐条抢救、坏条目跳过不拖垮整源；「全部」按 URL 末段回退命名，同名条目加序号消歧。

### 主题与视觉
- 自研主题系统：晴空、夜间两套内置主题，在「我的 → 外观 → 主题」即时切换；旧版 Kitty 主题标识和纸色下标会安全回落到默认值。
- 间距、字号等视觉常量收编进 Design；全 App 线性图标程序化绘制并随主题取色。
- 阅读器纸色独立设置，旧版异常下标夹回合法范围；主题指纹按 Activity 实例比对，避免跨页面互相污染。

### 稳定性与安全加固
- **JS 沙箱**：Rhino 引擎装白名单 ClassShutter，第三方书源脚本仅可见 jsoup 解析对象、Java 桥工具与少量安全 JDK 类型，Runtime / 文件系统 / 反射 / ClassLoader / Android API 一律不可见；指令计数观察者限制单次求值时长，搜索场景另设单源 25s JS 累计预算，Java 桥网络调用超时随本次 deadline 收缩。
- **正则防护**：RegexGuard 给输入包一层带截止时间的 CharSequence，灾难性回溯超时即中止该条规则，按规则失败跳过处理。
- **调度隔离**：交互池（固定 8 线程）只跑详情、目录、正文、书架读写、换源外层等用户在等的任务；搜索池（固定 24 线程）专供发现页搜索与换源候选全源扇出，队列再长也只堵自己；两池均为守护线程。换源候选 30s 等待上限，收尾后先拷贝稳定快照再排序，迟到结果自然丢弃。
- **网络**：响应体（含 gzip 解压后）16MB 上限；读体设绝对截止期（不少于 30s，且为连接/读取超时的 3 倍），防慢速滴漏型服务器拖长连接；带 body 请求手动处理 301/302/303 转 GET、307/308 保持方法与 body，最多跟随 5 次；字符集在「声明（Content-Type > meta 嗅探）→ UTF-8 → GB18030」候选中按替换符计数择优，GB2312 映射为 GBK。书源与封面请求放宽 SSL 信任链与主机名校验（仅本工具类的网络行为，不影响 App 其他请求）；IOException 瞬时错误自动重试一次，本地校验与响应上限类错误不重试。
- **错误提示**：底层异常经 FriendlyError 翻译为简短人话（证书、SSL、超时、解析、拒绝、连接重置等分类映射）；原始异常只进日志，界面不暴露异常类名、OpenSSL 错误码与十六进制句柄。
- **解析与导入**：JSON 嵌套深度 256 上限；EPUB 原始 50MB、解压总量 100MB、条目 5000、DOM 深度 256 封顶；TXT 50MB 上限，编码按 BOM → 严格 UTF-8 → 严格 GBK 探测，识别失败明确报错，不静默产出乱码。
- **阅读链路**：章节加载带单调序号，快速连切时旧请求回调直接丢弃，不上屏、不写旧进度；本地书落盘恒为 UTF-8，读取恒按 UTF-8 解码，修复旧编码标记导致的 GBK 导入乱码；vendor BlurView 控制器监听泄漏已修复。
- **本地大文件**：全文读取去除中间字节缓冲复制，并在分配前按设备堆预算拒绝无法稳定承载的文件，降低峰值内存与 OOM 风险。
- **打包**：JVM 自测类位于 `app/src/test/java`，不参与 APK 编译；构建脚本统一执行依赖校验、资源生成、Java 编译、D8、签名和 APK 元数据校验。

### 数据层
- SQLite 存储书架、阅读进度、书源、净化规则和整本下载；临时正文按「书源 + 章节 URL」缓存（7 天 TTL，超 2000 条最旧淘汰），永久下载正文独立保存。
- DAO：BookDao、SourceDao、ReplaceDao、DownloadedStore；下载调度 BookDownloader / DownloadLogic；本地导入 TxtImporter、EpubImporter；规则迁移 ReplaceRuleMigration。

## 目录结构

```
app/src/main/java/com/taotao/reading/
├── MainActivity.java        # 主界面与 Tab 容器
├── ui/                       # 页面、主题、下载面板、玻璃组件与图标
├── reader/                   # 分页、阅读器、阅读设置、TTS 听书
├── source/                   # Legado 规则引擎、书源搜索/详情/目录/正文、换源
├── data/                     # SQLite DAO、书籍/章节模型、导入器、缓存与整本下载
├── glass/                    # 液态玻璃模糊组件（vendor BlurView 改造）
└── util/                     # HTTP、JSON、Prefs、正则防护、替换规则、截断工具、规则迁移等通用工具

app/src/test/java/            # 20 个零框架 JVM 自测类，由 build.ps1 统一运行
teststubs/                    # 自测专用的最小 Android 功能桩，不进入 APK
```

## 验证

```powershell
.\build.ps1                  # 20 类 JVM 自测 + 手动 APK 构建与签名校验
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintDebug
```

真实书源与净化规则统计用例需要 `testdata/books.json`、`explore_*.html` 和 `clean_rules.json`；夹具缺失时打印 SKIP，不计为通过。

## 合规

不内置任何书源、不提供书源合集；书源由用户自行导入。应用定位为纯阅读工具。

## 文档

- `docs/ARCHITECTURE.md`：技术选型、分层架构、开发阶段与设计原则
- `docs/design-research.md`：界面设计调研
- `docs/opensource-research.md`：开源方案调研
- `docs/coolapk-glass-research.md`：液态玻璃材质调研与参数定版
