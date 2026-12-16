# 涛涛阅读

[![Android build](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml/badge.svg)](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml)

涛涛的专属 Android 阅读软件（Java + 原生 View 自绘，无 AndroidX）。

- 包名：`com.taotao.reading`
- 当前版本：`2.3.31`（versionCode 86），主线分支 `main`

## 下载

安装包发布在 [Releases](https://github.com/tz190601-tt/TaotaoReading/releases) 页，下载 APK 附件后覆盖安装即可，书架、进度与书源数据保留。

## 功能

- 书架、发现、书源、我的四个 Tab，左右滑动切页
- Canvas 排版分页阅读器：仿真卷页（OpenGL）、滑动翻页，两端对齐排版
- TXT / EPUB 本地导入与智能分章
- Legado 书源兼容：Default / CSS / XPath / JSONPath / Regex / JS 规则引擎，多源并发搜索、换源、整本下载
- 漫画阅读：竖读滚动 / 分页，图片缓存与防盗链，正文失败自动跨源换源续读
- 发现页统一分类聚合（小说分类 / 漫画分类 / 榜单），多源合并去重
- 净化规则：1,132 条内置，导入导出、分组筛选、搜索
- 阅读时长记录：今日进度、每日目标、连续天数、近 15 周热力图
- 听书：系统 TTS 朗读，多引擎探测中文
- 液态玻璃界面：全 App 一套配方，弹窗、菜单栏、底栏统一

## 最近更新

- v2.3.31：EPUB 章节速览卡片、阅读位置引文双锚定、登录会话隔离与内网地址防护
- v2.3.30：DSH 全项目加固（Cookie 隔离、下载代次校验、目录真重试、漫画切话回章首）
- v2.3.29：应用图标换用 Gemini 优化版「浪花+页角玻璃拟态」

全部版本记录见 [CHANGELOG.md](CHANGELOG.md)。

## 构建

- 环境：JDK 17+、Android SDK Build-Tools 35、compileSdk 35；minSdk 26 / targetSdk 35
- Windows 下运行 `.\build.ps1`：先跑 JVM 自测，再生成 `TaotaoReading.apk`；`-SkipTests` 只构建，`-SkipBuild` 只自测
- Linux 下运行 `./build-manual.sh`：需 `ANDROID_HOME` 与 `TAOTAO_STORE_FILE/TAOTAO_STORE_PASSWORD/TAOTAO_KEY_ALIAS/TAOTAO_KEY_PASSWORD`，版本号从 AndroidManifest 读取，先跑 JVM 自测，再生成发布签名 `TaotaoReading-v<版本>.apk`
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

不内置任何书源、不提供书源合集；书源由用户自行导入。应用定位为纯阅读工具。

## 第三方致谢与许可证

- **android-pagecurl**（Harri Sarsa / harism）：仿真翻页的 OpenGL 卷页实现，核心类以原包名 `fi.harism.curl` 原样收录、未作改动。许可证 **Apache License 2.0**，全文与 NOTICE 存于 `docs/third-party/android-pagecurl/`。
- 液态玻璃 AGSL 着色器移植自 Kyant0/AndroidLiquidGlass，版权行保留于 `GlassShaders` 文件头。
