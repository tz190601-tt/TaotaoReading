# 涛涛万象

[![Android build](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml/badge.svg)](https://github.com/tz190601-tt/TaotaoReading/actions/workflows/android.yml)

涛涛的专属 Android 书漫影视音乐聚合软件（Java + 原生 View 自绘；影视播放引入 Media3）。

- 包名：`com.taotao.wanxiang`（v2.3.36 起改名换包，与旧版涛涛阅读并存、数据不迁移）
- 当前版本：`2.3.43`（versionCode 99），主线分支 `main`

## 下载

安装包发布在 [Releases](https://github.com/tz190601-tt/TaotaoReading/releases) 页。v2.3.36 为新包名全新安装，与旧版并存，旧版数据不迁移；后续同包名版本可覆盖升级保留数据。

## 功能

- 万象、书架、影视、音乐、我的五栏：万象综合首页（本地统一搜索、继续、我的收藏、可编辑板块），书架只放书本与漫画，影视页只搜影视，音乐中心管本地与在线歌曲；记录与书源、影视源、音乐源管理收进「我的」，启动页可自选（默认书架）
- 音乐：本地音频文件/目录导入（SAF 授权、去重、元数据），歌曲/专辑/歌手/歌单/我喜欢，播放队列四种模式、迷你播放栏、全屏播放器、歌词、定时关闭、锁屏与耳机控制、后台播放；音乐源声明式 JSON 协议（文件/链接/粘贴三路导入，预览确认后同事务写入，不内置音乐源）
- Canvas 排版分页阅读器：仿真卷页（OpenGL）、滑动翻页，两端对齐排版
- TXT / EPUB 本地导入与智能分章
- Legado 书源兼容：Default / CSS / XPath / JSONPath / Regex / JS 规则引擎，多源并发搜索、换源、整本下载
- 漫画阅读：竖读滚动 / 分页，图片缓存与防盗链，正文失败自动跨源换源续读
- 发现页统一分类聚合（小说分类 / 漫画分类 / 榜单），多源合并去重
- 净化规则：1,132 条内置，导入导出、分组筛选、搜索
- 阅读时长记录：今日进度、每日目标、连续天数、近 15 周热力图
- 听书：系统 TTS 朗读，多引擎探测中文
- 液态玻璃界面：全 App 一套配方，弹窗、菜单栏、底栏统一
- 影视：TVBox 配置导入（CMS 型站点，不内置影视源，导入后使用），分类/搜索/选集，Media3 播放；点播自动静默探活选线（直链清单+分片双探、解析线静态多源回退、嗅探验状态），全手势与画中画；影视流量全走内网防护，http 站点 https 探活失败即丢弃

## 最近更新

- v2.3.43：万象综合首页+音乐中心——五栏导航（万象/书架/影视/音乐/我的，默认启动页仍为书架、可自选），首页本地统一搜索/继续/收藏/板块编辑；本地音乐导入与完整播放（队列/迷你栏/全屏播放器/歌词/定时/后台与锁屏控制），音乐源三路导入与在线搜播（声明式协议、不内置源）；音乐与影视/TTS 互斥
- v2.3.42：可信度修复+大屏自适应——数据库损坏恢复不再误删原件、影视导入同事务原子写入、搜索预算传到下层、TTS 引擎可见性声明；书架/影视/选集网格列数、阅读行宽、底部弹窗与「我的」页宽度按窗口宽度自动适配（平板/折叠屏无手动设置）
- v2.3.41：影视分类屏蔽补漏——黑名单补「三级」「擦边」「里番」，分类名归一增加繁简折叠（繁体「倫理片」等同样屏蔽），其余屏蔽机制不变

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

不内置任何书源、影视源或音乐源、不提供源合集；各类源均由用户自行导入管理。应用定位为书漫影视音乐聚合工具。

## 第三方致谢与许可证

- **android-pagecurl**（Harri Sarsa / harism）：仿真翻页的 OpenGL 卷页实现，核心类以原包名 `fi.harism.curl` 原样收录、未作改动。许可证 **Apache License 2.0**，全文与 NOTICE 存于 `docs/third-party/android-pagecurl/`。
- 液态玻璃 AGSL 着色器移植自 Kyant0/AndroidLiquidGlass，版权行保留于 `GlassShaders` 文件头。
