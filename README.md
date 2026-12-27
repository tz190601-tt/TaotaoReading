# 涛涛万象

[![Android build](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml/badge.svg)](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml)

[![License Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-32845a.svg)](app/build.gradle)

涛涛万象是一款 Android 阅读与影音应用。你可以在同一页接着读小说、看漫画、追剧或听歌，也可以按需导入内容源。项目采用 Java、原生 Android View 和 Media3。

[下载安装包](https://github.com/tz190601-tt/TaotaoReading/releases) · [版本记录](CHANGELOG.md) · [反馈问题](https://github.com/tz190601-tt/TaotaoReading/issues) · [开源许可](LICENSE)

- 包名：`com.taotao.wanxiang`（v2.3.36 起改名换包，与旧版涛涛阅读并存、数据不迁移）
- 当前版本：`2.4.5`（versionCode 134），主线分支 `main`

## 下载

安装包发布在 [Releases](https://github.com/tz190601-tt/TaotaoReading/releases) 页。v2.3.36 为新包名全新安装，与旧版并存，旧版数据不迁移；后续同包名版本可覆盖升级保留数据。

## 功能

- 万象、书架、影视、音乐、我的五栏：万象综合首页（本地搜索、手动在线搜索、继续、收藏、今日足迹、可编辑板块），书架只放书本与漫画，影视页只搜影视，音乐中心管本地与在线歌曲；记录与书源、影视源、音乐源管理收进「我的」，启动页可自选（默认万象）
- 音乐：本地音频文件/目录导入（SAF 授权、去重、元数据），歌曲/专辑/歌手/歌单/我喜欢，播放队列四种模式、迷你播放栏、全屏播放器、歌词、定时关闭、锁屏与耳机控制、后台播放；音乐源声明式 JSON 协议 v1/v2/v3（v2 字段映射适配不同曲库接口形状，v3 结构化 search/resolve 操作支持受控 POST JSON、过期刷新、过滤试听与换个来源；文件/链接/粘贴三路导入，预览列操作与媒体域名后同事务写入，不内置音乐源，不执行脚本、不保存登录凭证）
- Canvas 排版分页阅读器：仿真卷页（OpenGL）、滑动翻页，两端对齐排版
- TXT / EPUB 本地导入与智能分章
- Legado 书源兼容：Default / CSS / XPath / JSONPath / Regex / JS 规则引擎，多源并发搜索、换源、整本下载
- 漫画阅读：竖读滚动 / 分页，图片缓存与防盗链，正文失败自动跨源换源续读
- 发现页统一分类聚合（小说分类 / 漫画分类 / 榜单），多源合并去重
- 净化规则：1,132 条内置，导入导出、分组筛选、搜索
- 阅读时长记录：今日进度、每日目标、连续天数、近 15 周热力图
- 书签笔记：阅读器长按或菜单添加书签、选段划线加备注，列表跳转/删除，导出 TXT/Markdown
- 全量备份：书架进度、影视收藏历史、音乐歌单喜欢、设置与三类源配置导出/合并导入（不含凭证），删书与删歌单可撤销
- 听书：系统 TTS 朗读，多引擎探测中文
- 液态玻璃界面：全 App 一套配方，弹窗、菜单栏、底栏统一
- 影视：TVBox 配置导入（CMS 型站点，不内置影视源，导入后使用），分类/搜索/选集，Media3 播放；点播自动静默探活选线（直链清单+分片双探、解析线静态多源回退、嗅探验状态），全手势与画中画；影视流量全走内网防护，http 站点 https 探活失败即丢弃

## 最近更新

- v2.4.5 整合 Codex 26 项审查修复：备份恢复保数据、证书收紧、音乐搜索可取消与缓存保护、影视过滤与画中画、聚合导入强制启用
- v2.4.4 夜间打磨第四轮：音乐域名端口收紧（声明端口保留）、暂停曲尾不跳歌、解析期播放意图、封面重试与歌词倍速；快速切页空白、聚合部分失败如实报、影视签名/解析保留、发现页重复分页与 enabledExplore 修复
- v2.4.3 夜间打磨第三轮：音乐缓存/地址刷新/失败标记/缓冲抢声/seek/POST重定向修复，影视搜索成人屏蔽与聚合计数修正

全部版本记录见 [CHANGELOG.md](CHANGELOG.md)。

## 构建

- 环境：JDK 17+、Android SDK Build-Tools 35、compileSdk 35；minSdk 26 / targetSdk 35
- Windows 下用 PowerShell 运行 `.\build.ps1`，通过项目的 Gradle Wrapper 执行 JVM 自测并生成 `TaotaoReading.apk`。发布构建需要在本机 `local.properties` 配好原有签名。
- `.\build.ps1 -SkipBuild` 只跑自测，`.\build.ps1 -SkipTests -DebugApk` 只生成调试包，输出到 `app/build/outputs/apk/debug/`。依赖已缓存时可加 `-Offline`。
- Linux 下运行 `./build-manual.sh`：需 `ANDROID_HOME` 与 `TAOTAO_STORE_FILE/TAOTAO_STORE_PASSWORD/TAOTAO_KEY_ALIAS/TAOTAO_KEY_PASSWORD`，版本号从 AndroidManifest 读取，先跑 JVM 自测，再生成发布签名 `TaotaoWanxiang-v<版本>.apk`
- Windows 构建使用 `app/build.gradle` 中声明的依赖。Linux 手动脚本把依赖缓存在 `.build/cache/`，并校验 SHA-256。
- Android Studio 可直接使用仓库内 Gradle Wrapper（`.\gradlew.bat :app:assembleDebug`）

## 文档

- [CHANGELOG.md](CHANGELOG.md)：版本记录
- [AGENTS.md](AGENTS.md)：Muse / 小豆 / Codex 协作规范
- `docs/ARCHITECTURE.md`：技术选型与分层架构
- `docs/DECISIONS.md`：定稿决策记录
- `docs/SIGNING.md`：发布签名密钥管理
- `docs/PERFORMANCE.md`：性能与内存基线

## 开源许可

Copyright 2026 tz190601-tt and contributors

本项目的原创软件代码采用 [Apache License 2.0](LICENSE)，允许商用、修改及闭源分发。再分发时须附上许可证，保留适用的版权和[署名声明](NOTICE)，并标明对文件的修改。涛涛万象名称和潮汐图标另见[品牌使用说明](docs/BRANDING.md)。

## 第三方致谢与许可证

- [android-pagecurl](https://github.com/harism/android-pagecurl) 提供 OpenGL 卷页实现。保留 [原始声明](docs/third-party/android-pagecurl/NOTICE) 和 [Apache 2.0 许可](docs/third-party/android-pagecurl/LICENSE)。
- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) 提供 AGSL 着色器。详见[移植和高光调整记录](docs/third-party/android-liquid-glass/NOTICES.md)。
- [BlurView](https://github.com/Dimezis/BlurView) 提供背景模糊组件。项目调整了包名、资源引用及视图集成，沿用 Apache 2.0。
- [组件版本与许可清单](app/src/main/assets/licenses/Components.txt) · [MIT 与 BSD 声明](app/src/main/assets/licenses/MIT-BSD.txt) · [Rhino 许可和附加声明](app/src/main/assets/licenses/Rhino.txt)

本次提交之后构建的安装包支持在「我的 → 关于涛涛万象 → 开源许可」离线查看这些材料。

## 内容与服务

项目不内置书源、影视源或音乐源，不提供源合集。软件许可不授予第三方书籍、漫画、影视、音乐、封面或服务的使用权。请仅导入有权使用的内容和来源，并遵守相应服务条款。
