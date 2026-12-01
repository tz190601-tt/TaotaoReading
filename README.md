# 涛涛阅读

涛涛的专属 Android 阅读软件（Java + 原生 View 自绘）。

- 包名：`com.taotao.reading`
- 当前版本：`0.8`（versionCode 10），主线分支 `main`
- 构建：本环境 Gradle 守护进程不可用，运行 `./build-manual.sh`，用 Android SDK 工具链（aapt2 / javac / d8）手动打包，产出 `TaotaoReading.apk`（debug 签名）。
- 环境：JDK 21 + Android SDK 35，位于 `~/tools/`；minSdk 26 / targetSdk 35。

## 已实现功能

### 页面与导航
- 书架、发现、书源、我的四个 Tab，主界面支持左右滑动切页。
- 书籍详情页、阅读器、净化规则管理页、主题选择页。
- 弹窗统一为 GlassDialog 玻璃组件，提示条统一走 Widgets。

### 阅读器
- TXT 导入与智能分章；EPUB 导入解析。
- Canvas 排版分页、翻页动画、点击分区与阅读进度。
- 阅读设置：字号、行距、边距、纸色等全局与单书偏好。
- 听书：系统 TTS 朗读，含文本分段。

### 书源引擎（Legado 兼容）
- 书源导入、管理、分组与折叠状态持久化。
- 规则解析：Default / CSS / XPath / JSONPath / Regex / JS 分发，替换与组合规则。
- 多源并发搜索、书籍详情、目录、正文抓取与分页拼接、换源。
- 正文缓存；净化规则导入导出与预览。
- 发现页按书源 explore 分类，搜索结果去重、状态文案状态机。

### 主题与视觉
- 自研主题系统：晴空、夜间、Hello Kitty 三套内置主题，在「我的 → 外观 → 主题」即时切换。
- 间距、字号等视觉常量收编进 Design；Kitty 蝴蝶结、简笔小猫、爱心由 Canvas / Path 代码自绘。
- 阅读器纸色与主题联动；手动选过纸色后不再被主题强改。

### 数据层
- SQLite 存储书架、阅读进度、书源、净化规则；正文按「书源 + 章节 URL」落盘缓存。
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
└── util/                     # 通用工具
```

## 合规

不内置任何书源、不提供书源合集；书源由用户自行导入。应用定位为纯阅读工具。

## 文档

- `docs/ARCHITECTURE.md`：技术选型、分层架构、开发阶段与设计原则
- `docs/design-research.md`：界面设计调研
- `docs/opensource-research.md`：开源方案调研
- `docs/coolapk-glass-research.md`：液态玻璃材质调研与参数定版
