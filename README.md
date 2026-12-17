# 涛涛万象

[![Android build](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml/badge.svg)](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml)

涛涛的专属 Android 书漫影视聚合软件（Java + 原生 View 自绘；影视播放引入 Media3）。

- 包名：`com.taotao.wanxiang`（v2.3.36 起改名换包，与旧版涛涛阅读并存、数据不迁移）
- 当前版本：`2.3.36`（versionCode 92），主线分支 `main`

## 下载

安装包发布在 [Releases](https://github.com/tz190601-tt/TaotaoReading/releases) 页。v2.3.36 为新包名全新安装，与旧版并存，旧版数据不迁移；后续同包名版本可覆盖升级保留数据。

## 功能

- 书架、影视、我的三个 Tab：书架只放书本与漫画（顶部搜索胶囊搜书漫、全部/书本/漫画分段筛选、封面角标与进度状态），影视页只搜影视；阅读/播放记录与书源、影视源管理收进「我的」
- Canvas 排版分页阅读器：仿真卷页（OpenGL）、滑动翻页，两端对齐排版
- TXT / EPUB 本地导入与智能分章
- Legado 书源兼容：Default / CSS / XPath / JSONPath / Regex / JS 规则引擎，多源并发搜索、换源、整本下载
- 漫画阅读：竖读滚动 / 分页，图片缓存与防盗链，正文失败自动跨源换源续读
- 发现页统一分类聚合（小说分类 / 漫画分类 / 榜单），多源合并去重
- 净化规则：1,132 条内置，导入导出、分组筛选、搜索
- 阅读时长记录：今日进度、每日目标、连续天数、近 15 周热力图
- 听书：系统 TTS 朗读，多引擎探测中文
- 液态玻璃界面：全 App 一套配方，弹窗、菜单栏、底栏统一
- 影视：TVBox 配置导入（CMS 型站点，内置 49 站实测样本），分类/搜索/选集，Media3 播放；点播自动静默探活选线（直链清单+分片双探、解析线静态多源回退、嗅探验状态），全手势与画中画；影视流量全走内网防护，http 站点 https 探活失败即丢弃

## 最近更新

- v2.3.36：改名涛涛万象并换包名（新图标含夜间与单色层）；三 Tab 信息架构（书架/影视/我的）与详情页重构；影视自动探活静默选线（双探+解析回退+嗅探验状态、头梯队试探），播放页全手势与画中画；内置影视样本更新为 49 站实测配置
- v2.3.35：审查修复——播放器换线与续播竞态修复，影视首页防串页与「全部」分页，凭证头作用域收紧，书封面通道统一守卫，探活判据与复探完善
- v2.3.34：影视原型链——新增影视 Tab，TVBox CMS 配置导入（文件/链接/粘贴，内置样本），站点→分类→列表→详情选集→Media3 播放全链；影视流量全走 SsrfGuard，http 站点 https 探活失败丢弃；观看历史与续播落库（DB v8 只加表）

全部版本记录见 [CHANGELOG.md](CHANGELOG.md)。

## 构建

- 环境：JDK 17+、Android SDK Build-Tools 35、compileSdk 35；minSdk 26 / targetSdk 35
- Windows 下运行 `.\build.ps1`：先跑 JVM 自测，再生成 `TaotaoReading.apk`；`-SkipTests` 只构建，`-SkipBuild` 只自测
- Linux 下运行 `./build-manual.sh`：需 `ANDROID_HOME` 与 `TAOTAO_STORE_FILE/TAOTAO_STORE_PASSWORD/TAOTAO_KEY_ALIAS/TAOTAO_KEY_PASSWORD`，版本号从 AndroidManifest 读取，先跑 JVM 自测，再生成发布签名 `TaotaoWanxiang-v<版本>.apk`
- 依赖由构建脚本从 Maven Central 下载固定版本到 `.build/cache/` 并做 SHA-256 校验，不向仓库提交 jar
- Android Studio 可直接使用仓库内 Gradle Wrapper（`.\gradlew.bat :app:assembleDebug`）

## 文档

- [CHANGELOG.md](CHANGELOG.md)：版本记录
- [AGENTS.md](AGENTS.md)：Muse / 小豆 / Codex 协作规范
- `docs/ARCHITECTURE.md`：技术选型与分层架构
- `docs/DECISIONS.md`：定稿决策记录
- `docs/SIGNING.md`：发布签名密钥管理
- `docs/PERFORMANCE.md`：性能与内存基线

## 合规

不内置任何书源、不提供书源合集；书源由用户自行导入。影视内置一份公开 CMS 样本配置仅供验证，站点由用户自行导入管理。应用定位为书漫影视聚合工具。

## 第三方致谢与许可证

- **android-pagecurl**（Harri Sarsa / harism）：仿真翻页的 OpenGL 卷页实现，核心类以原包名 `fi.harism.curl` 原样收录、未作改动。许可证 **Apache License 2.0**，全文与 NOTICE 存于 `docs/third-party/android-pagecurl/`。
- 液态玻璃 AGSL 着色器移植自 Kyant0/AndroidLiquidGlass，版权行保留于 `GlassShaders` 文件头。
