# 涛涛阅读

涛涛的专属 Android 阅读软件（Java + 原生 View 自绘）。

- 包名：`com.taotao.reading`
- 当前版本：`1.0.1`（versionCode 12），主线分支 `main`
- 构建：本环境 Gradle 守护进程不可用，运行 `./build-manual.sh`，用 Android SDK 工具链（aapt2 / javac / d8）手动打包，产出 `TaotaoReading.apk`（debug 签名）。
- 环境：JDK 21 + Android SDK 35，位于 `~/tools/`；minSdk 26 / targetSdk 35。

## 已实现功能

### 页面与导航
- 书架、发现、书源、我的四个 Tab，主界面支持左右滑动切页。
- 书籍详情页、阅读器、净化规则管理页、主题选择页。
- 弹窗统一为 GlassDialog 玻璃组件，提示条统一走 Widgets。
- 净化规则页导入/导出三按钮等高单行、不折行。

### 阅读器
- TXT 导入与智能分章；EPUB 导入解析。
- Canvas 排版分页、翻页动画、点击分区与阅读进度。
- 阅读设置：字号、行距、边距、纸色等全局与单书偏好。
- 听书：系统 TTS 朗读，含文本分段；朗读片段按代次隔离，过期会话结果不上屏。

### 书源引擎（Legado 兼容）
- 书源导入、管理、分组与折叠状态持久化。
- 规则解析：Default / CSS / XPath / JSONPath / Regex / JS 分发，替换与组合规则。
- 多源并发搜索、书籍详情、目录、正文抓取与分页拼接、换源。
- 正文缓存；净化规则导入导出与预览。
- 发现页按书源 explore 分类，搜索结果去重、状态文案状态机；搜索准备后台化。
- 搜索/换源扇出走独立搜索池，交互任务走独立交互池；搜索 45s 总预算到点强制收尾，已过截止期的排队任务免跑；单源 JS 累计预算 25s，到点该源后续 JS 直接超时收尾。
- 发现分类出口统一清洗：丢弃空 URL、含 undefined、非 URL 装饰行与纯符号标题行；坏 JSON 条目逐条抢救、坏条目跳过不拖垮整源；「全部」按 URL 末段回退命名，同名条目加序号消歧。

### 主题与视觉
- 自研主题系统：晴空、夜间、Hello Kitty 三套内置主题，在「我的 → 外观 → 主题」即时切换。
- 间距、字号等视觉常量收编进 Design；Kitty 蝴蝶结、简笔小猫、爱心由 Canvas / Path 代码自绘。
- 全 App 线性图标程序化绘制、颜色随主题；Kitty 主题下为加粗圆头风格，底栏选中项图标右上角带小蝴蝶结装饰，主题卡内嵌猫脸与蝴蝶结插图。
- 阅读器纸色与主题联动；手动选过纸色后不再被主题强改；主题指纹按 Activity 实例比对，避免跨页面互相污染。

### 稳定性与安全加固
- **JS 沙箱**：Rhino 引擎装白名单 ClassShutter，第三方书源脚本仅可见 jsoup 解析对象、Java 桥工具与少量安全 JDK 类型，Runtime / 文件系统 / 反射 / ClassLoader / Android API 一律不可见；指令计数观察者限制单次求值时长，搜索场景另设单源 25s JS 累计预算，Java 桥网络调用超时随本次 deadline 收缩。
- **正则防护**：RegexGuard 给输入包一层带截止时间的 CharSequence，灾难性回溯超时即中止该条规则，按规则失败跳过处理。
- **调度隔离**：交互池（固定 8 线程）只跑详情、目录、正文、书架读写、换源外层等用户在等的任务；搜索池（固定 24 线程）专供发现页搜索与换源候选全源扇出，队列再长也只堵自己；两池均为守护线程。换源候选 30s 等待上限，收尾后先拷贝稳定快照再排序，迟到结果自然丢弃。
- **网络**：响应体（含 gzip 解压后）16MB 上限；读体设绝对截止期（不少于 30s，且为连接/读取超时的 3 倍），防慢速滴漏型服务器拖长连接；带 body 请求手动处理 301/302/303 转 GET、307/308 保持方法与 body，最多跟随 5 次；字符集按参数 → Content-Type → meta 嗅探 → UTF-8 解码，GB2312 映射为 GBK。
- **解析与导入**：JSON 嵌套深度 256 上限；EPUB 原始 50MB、解压总量 100MB、条目 5000、DOM 深度 256 封顶；TXT 50MB 上限，编码按 BOM → 严格 UTF-8 → 严格 GBK 探测，识别失败明确报错，不静默产出乱码。
- **阅读链路**：章节加载带单调序号，快速连切时旧请求回调直接丢弃，不上屏、不写旧进度；本地书落盘恒为 UTF-8，读取恒按 UTF-8 解码，修复旧编码标记导致的 GBK 导入乱码；vendor BlurView 控制器监听泄漏已修复。
- **打包**：JVM 自测类（`*Test`）只参与本地自测，构建脚本在 d8 阶段排除，不编入 APK。

### 数据层
- SQLite 存储书架、阅读进度、书源、净化规则；正文按「书源 + 章节 URL」落盘缓存（7 天 TTL，超 2000 条最旧淘汰）。
- DAO：BookDao、SourceDao、ReplaceDao；本地导入 TxtImporter、EpubImporter。

## 目录结构

```
app/src/main/java/com/taotao/reading/
├── MainActivity.java        # 主界面与 Tab 容器
├── ui/                       # 页面、主题、玻璃组件、图标与装饰
├── reader/                   # 分页、阅读器、阅读设置、TTS 听书
├── source/                   # Legado 规则引擎、书源搜索/详情/目录/正文、换源
├── data/                     # SQLite DAO、书籍/章节模型、导入器、正文缓存
├── glass/                    # 液态玻璃模糊组件（vendor BlurView 改造）
└── util/                     # HTTP、JSON、Prefs、正则防护、替换规则等通用工具
```

## 合规

不内置任何书源、不提供书源合集；书源由用户自行导入。应用定位为纯阅读工具。

## 文档

- `docs/ARCHITECTURE.md`：技术选型、分层架构、开发阶段与设计原则
- `docs/design-research.md`：界面设计调研
- `docs/opensource-research.md`：开源方案调研
- `docs/coolapk-glass-research.md`：液态玻璃材质调研与参数定版
