# 涛涛阅读 v1.3.0 全项目审查报告（AUDIT）

- 审查时间：2026-12-04 凌晨
- 基线：v1.2.0（TaotaoReading-v120，versionCode 29），复制为 TaotaoReading-v130 后在其上改造
- 产出：versionCode 30 / versionName 1.3.0；APK 1,939,310 字节，MD5 `b42ea64867a4d6216d3139b1c219d0d1`；签名证书 SHA-256 `657928b9…e363b8e6`（与历史一致）
- GitHub 基线核查：动手前只读查 tz190601-tt/TaotaoReading，最新提交仍为我方 v1.1.4 的 `63bca83`，**无第三方新提交**，无需 diff 合并。
- 验证：构建脚本自测前置门禁通过（JVM 自测 36 类全绿，见第 6 节）；图标守卫通过（15 PNG、无矢量 foreground）；aapt badging 双写一致（30 / 1.3.0）。

处置图例：= 不改变用户可见行为、已直接改并通过自测；= 查过且有明确理由不动；= 涉及行为/默认值/数据语义或大风险，只记录未擅改（汇总在最后一节）。

---

## 1. 结构与分层

现状：88 个主源文件、约 2.3 万行，按 ui / reader / source / data / glass / util 六包分层，纯逻辑类（Paginator、CurlRoll、CurlMesh、SearchRanker、CharsetDecider 等）与 Android 依赖隔离、可 JVM 自测，分层纪律良好。超大类：AnalyzeRule 1866 行、ReaderActivity 1560 行、SourceEngine 1403 行、ReaderView 1142 行。

- ReaderActivity 的内部类 `BoundedScrollView`（限高滚动容器，约 20 行、自包含）抽为同包独立类 `reader/BoundedScrollView.java`，行为逐字一致，ReaderActivity 相应瘦身。为什么：内部类与 Activity 编排职责无关，独立后可被其他弹窗复用、也便于单独阅读。验证：编译 + 全量自测通过；该类无状态、无对外部类的隐式引用，抽取为纯机械移动。
- ReaderView 的网格分遍顶点准备（fillMeshPass/shade 计算）与 ReaderActivity 的菜单构建、SourceEngine 的抓取编排仍偏集中。进一步拆分（如 CurlMeshRenderer、ReaderMenuController）属于跨文件大重构，收益是可读性、风险是翻页热路径回归，列入待拍板第 3、4、5 项。
- AnalyzeRule 1866 行是 Legado 规则语法的单文件分发器，各 eval* 方法按语法分支平行组织，拆分会切断规则求值的局部上下文，暂不动。

## 2. 重复与死代码

- `EpubImporter.readAll` 与 `TxtImporter.readAll` 是逐字相同的两份实现（打开 Uri 流、64KB 分块、50MB 上限、全量读入并关闭）。收敛为 `util/IoFiles`：纯流核心 `readAll(InputStream, long)` + Android 包装 `readAllBytes(Context, Uri, long)`；超限异常 `IoFiles.TooLargeException` 的消息口径与原实现逐字一致（整数 MB 时「文件过大，超过 50MB 上限」，非整 MB 时按字节表述）。两个导入器的 MAX_BYTES（同为 50MB）与调用点不变。TxtImporter 因此不再直接引用 ByteArrayOutputStream，已删其 import。为什么：两处上限/关闭语义若各自演化必然漂移（历史上两份代码靠人工同步）。验证：新增 IoFilesTest 钉住契约（见第 6 节），EpubImporterTest 等既有测试全绿。
- 构建脚本卫生：工程根目录积累了 v1.1.0–v1.2.0 共 7 份历史版本构建脚本（build-manual-v1100/v111/v1111/v112/v113/v114/v120.sh），已删除，只保留当前版 build-manual-v130.sh、统一入口 build-manual.sh 与 Windows 正本 build.ps1。注：推送通道（push-files）不支持删除远端文件，远端旧脚本需日后随推送时另行 delete_file 清理，本次未动远端。
- 整类死代码：逐类引用扫描，88 个类均有引用（含清单/反射外引用），无整类可删。
- 各 UI 类自带的 `dp()` 小辅助（ReaderActivity 取整、ReaderView 不取整浮点、GlassTabBar 自带一份）：语义并不完全一致（取整口径不同），强行统一到 Dimen.dp 会改变个别布局像素，属得不偿失，保留并在此记录差异来源。
- res/ 只有图标与 values（界面全代码构建），无未用布局/图片资源；`.gitignore` 已覆盖 *.apk/keystore/build 产物。

## 3. 异常处理纪律

全仓 222 处 catch。抽查结论：绝大多数为有意的防御式处理（TTS 关停、玻璃 setup 兜底、游标/流的 closeQuietly、DAO 的「兜底不崩溃」并带注释说明），且 v1.0.6 起确立的「写操作返回成败、迁移单事务成功才打标记」纪律在 BookDao / ReplaceRuleMigration / BookDownloader 中保持完好（下载元数据回写失败不掩盖原始错误、章节 put 返回 boolean 汇总）。

- BookDownloader 章节间节流 `Thread.sleep` 的 `catch (InterruptedException ignored) {}` 吞掉中断标志：改为恢复 `Thread.currentThread().interrupt()`。为什么：吞中断会让执行器线程带着被清掉的中断状态进入后续任务，取消语义不可靠；本类取消走 volatile 标志逐章检查，恢复中断标志不改变现有取消时序、只修正线程状态卫生。验证：DownloadLogicTest 等自测全绿。
- `printStackTrace`（11 处）与 JsEngine/SourceEngine 的 `System.out.println` 诊断日志：FriendlyError 类注释已定版口径——原始异常只进日志、界面用友好文案；System.out 在 Android 进 logcat、且是 JVM 自测环境唯一可见的日志通道（android.util.Log 在 JVM 桩环境会抛 Stub 异常）。若改走 Log，部分自测路径有踩桩风险，收益（日志规范化）小于风险，保留现口径并在此备案。
- ReaderSettings / ReaderActivity 中若干 `catch (Exception ignored)`（设置加载回落默认、进度落库失败不打断阅读、窗口 insets 恢复）：均为「失败即回落且不打断主流程」的明确设计，注释或上下文可考，不动。

## 4. 线程与内存

- 线程：App 双池（io 8 线程 / searchIo 24 线程，命名工厂 + 有界队列，AppPoolTest 覆盖）、BookDownloader 单线程串行 + volatile 取消标志；UI 层无 Thread.sleep、无阻塞式 Future.get（抽查命中均为 AtomicBoolean.get 与单例 getter）。JS 引擎 ThreadLocal 作用域 + 指令计数预算，隔离纪律完好。
- 静态持有：逐项扫描，无静态 Context/Activity/View 字段（命中均为方法参数与静态方法），无回调泄漏型写法。
- 位图治理：ReaderView 卷页位图在动画结束只留当前页、recycle 路径完整（onDetached / 内容切换 / OOM 熔断 curlBitmapsDisabled 回落直绘），与 v1.0.10 起的治理口径一致；CoverLoader 流关闭带 try/catch 兜底。
- 本轮无新增问题项。

## 5. 命名与注释规范

- 命名整体统一（纯类以职责命名、常量大写、布尔 is/has 前缀），未发现误导性命名。
- 失效注释本轮修正 1 处：CurlMesh 网格密度注释随 128×160 → 192×224 同步更新（数值与沿革，见渲染核查节）。几何推导、定稿决策类注释按 tao 要求保留。
- v1.2.0 的文案/注释清理清单在 v120 收尾报告中，本轮未重复清理工已清理项。

## 6. 测试

- 构建脚本前置门禁：**36 类 JVM 自测全部通过**（v1.2.0 为 35 类，新增 1 类），失败即中止打包的门禁实际生效（首轮构建曾被新增测试的编译错误拦下，修正后通过）。
- 新增 `util/IoFilesTest`（随 IoFiles 收敛补测）：全量读取内容/长度、恰达上限可读、超限抛 TooLargeException 且消息逐字一致、正常/超限/底层异常三条路径都关闭流、空流返回空数组，共 13 个断言点。
- CurlMeshTest 以符号常量引用 COLS/ROWS，网格加密后无需改断言、全绿；其余动过的文件（BookDownloader、SourceLoginActivity、BoundedScrollView 抽取）无对应纯类测试，靠编译 + 全量自测 + 模拟器冷启动覆盖（模拟器一项见「验证欠账」）。

## 7. 构建可复现

- 依赖：7 个 jar 版本固定 + SHA-256 逐一校验（构建脚本内钉死，与 build.ps1 同表），本轮构建校验全过。
- 版本双写：build.gradle 与 AndroidManifest 同为 30 / 1.3.0，aapt badging 回读一致；构建脚本有版本一致性与图标守卫。
- README 三处与实现脱节的旧述（见第 9 节）。
- Gradle 在本 VM 无法运行（守护进程回环 TCP 被网络守卫重置，已定论），手册管线（aapt2/javac/d8/zipalign/apksigner）是本机正本路径；build.ps1 与 build-manual-v130.sh 语义等价、签名 keystore 不同（Windows 侧自生成、不可与本机历史证书混装覆盖），脚本头注释已写明。

## 8. 安全配置

- 权限：Manifest 仅 INTERNET + ACCESS_NETWORK_STATE，最小化达标；除 Launcher 外全部 Activity `exported=false`。
- 登录 WebView（SourceLoginActivity）收紧：新增 `setAllowFileAccess(false)`、`setAllowContentAccess(false)`、显式 `setMixedContentMode(MIXED_CONTENT_NEVER_ALLOW)`。为什么：loginUrl 来自用户导入的书源 JSON，恶意源理论上可把 loginUrl 或页内跳转指向 file:/// 本地文件；登录页只走 http/https，关掉文件/内容访问不影响任何正常登录流程（JS、DOM 存储、第三方 Cookie 均保留）。混合内容显式写明是防 targetSdk 升级后平台默认漂移。
- `usesCleartextTraffic="true"` 与 Http 的宽松 SSL（信任链 + 主机名放宽）：均为书源兼容的既定取舍（大量源站仅 http 或证书不规范），Http 类注释已备案理由。收紧会直接改变可用源范围，列入待拍板第 1、2 项。
- JsEngine 的 Rhino 白名单 ClassShutter + 指令预算沙箱维持现状（README 安全节描述与实现一致）。

## 9. 文档

- README 更新至 1.3.0 并纠偏三处旧述：①阅读器节的翻页描述还停留在 v1.1.1 条带/透印口径 → 改为网格曲面口径；②搜索节「流式不重排、收尾排一次 / 45s 总预算 / 单源 JS 25s」与 v1.1.3 实现矛盾 → 改为流式重排、25s 看门狗、单源 JS 12s；③主题节「晴空、夜间两套」→ 改为晴空一套 + 夜间模式（含存量迁移说明）。
- docs/ARCHITECTURE.md 末尾新增「现状架构（v1.3.0 审查基线）」一节：实际模块图（六包职责与关键类）、四条关键链路（搜索 / 正文 / 仿真翻页 / 登录）、方案与现状的三处分歧备案。原方案正文保留作历史。
- docs/DECISIONS.md 红线（图标位图版、默认仿真翻页）本轮零触碰，构建图标守卫实测通过。

## 渲染核查（v1.2.0 遗留两项）

### A 帧卷带文字：没有丢，且比条带版更实（量化 + 裁切目检）

方法：渲染台原生分辨率（720×1280）下，对网格版 `v120_A_side_shallow.png` 与条带版 `A_side_shallow.png`（v1.1.4 口径，BACK_ALPHA=128）的卷带区域 x∈[470,630]、正文区 y∈[80,1200] 做逐列墨迹覆盖率统计（亮度 <170 计为墨迹），并裁切 x∈[440,680]、y∈[300,1000] 放大目检。

- 墨迹覆盖率：网格版 **13.56%** vs 条带版 **7.66%**（约 1.8 倍）；核心带 x∈[500,600]：15.94% vs 8.17%。
- 裁切目检：条带版卷带内正面字与镜像字同区叠印、右半带近乎空白灰帘；网格版卷带内只有纸背镜像字、笔画深而单层，正面字在折线处干净终止。
- 结论：文字「在且更实」。主 agent 在缩放图上觉得偏淡，是缩略图缩放 + 网格版卷带明暗更平滑（中灰占比 54.9% vs 条带版 79.5%）造成的观感误差。**无需改代码**，CurlMesh 遍序/归类正确。

### C 帧页角白色锯齿：一轮加密后约 6px → 约 3~4px，残留如实记录

- 成因：页缘投影边界由规则网格顶点连线逼近，台阶下限 = 网格单元尺寸（128 列时单元 5.6px → 台阶约 6px）。
- 本轮处置：CurlMesh 网格 128×160 → **192×224**（单元 3.75×5.7px，顶点 43,425 < drawBitmapMesh 上限 65,536，绘制数组全预分配）。渲染台用 v130 源码同口径重渲染四帧（存为 out/v130_*.png），同区域（x∈[500,720]、y∈[230,430]）3 倍放大对比：台阶由约 5~6px 降为约 3~4px，肉眼明显变细但仍可辨。
- 残留结论：规则网格 + drawBitmapMesh 路线下台阶只能随加密渐近减小、无法根除（根除需子三角裁剪或自定义 GL 绘制，与「设备/渲染台同口径、原生 View 路线」冲突）。再加密（如 256 列）的边际收益递减且增加每帧顶点开销，**本轮停在 192×224**，残留程度即上述约 3~4px，仅在角部深拖的页缘边界可见。是否值得为它换绘制路线，列入待拍板第 6 项。

## 验证欠账（如实记录）

- 模拟器覆盖装验证：已完成。标准配方环境下按 27 → 28 → 29 → 30 顺序覆盖安装
  （guest /data/local/tmp/v115.apk → v120.apk → v130.apk），每步 pm install
  均 Success 且版本号回读正确；中途包服务曾因 TCG 环境抖动短暂死亡，等待约
  3 分钟自愈后继续，未抢占重启。v1.3.0 冷启动成功，uiautomator dump 确认
  书架页与四 Tab（书架/发现/书源/我的）正常渲染，存量书目与阅读进度
  （test-novel 已读 60%）跨四版保留完好，logcat 无 FATAL/AndroidRuntime。
- 翻页视觉的最终观感（网格加密后的手感与帧率）仍需 tao 真机验收：本 VM 模拟器帧缓冲恒黑、截不到图（截图专项已结案，环境限制），离线渲染台只能验证几何与静态帧。

---

## 待 tao 拍板（本轮未擅自更改）

1. **明文流量**：`usesCleartextTraffic="true"` 是否收紧为「仅书源域名放行明文」的 networkSecurityConfig？现状是全放行（源站兼容优先）；收紧更安全，但未知源站域名无法预枚举，可能误伤长尾 http 源。
2. **宽松 SSL**：Http 对书源请求信任全部证书 + 放宽主机名（杂站证书不规范是常态）。是否改为默认严格、仅对失败源站降级重试？会改变部分源的可用性与错误表现。
3. **ReaderView 网格分遍逻辑拆分**：把 fillMeshPass/shade 抽为 CurlMeshRenderer（纯绘制准备层），降低 ReaderView 复杂度；属翻页热路径重构，需真机手感回归配合。
4. **ReaderActivity 菜单构建拆分**：设置面板构建代码约数百行，可抽 ReaderMenuController；同上，需真机回归。
5. **SourceEngine 抓取编排拆分**：搜索/详情/目录/正文四链路可拆为独立 Fetcher 类；引擎是 Legado 兼容核心，拆分需配合书源实测回归。
6. **C 帧页角台阶根除方案**：若 3~4px 台阶仍不可接受，选项是 (a) 网格再加密到 256×288（顶点约 74k，超 drawBitmapMesh 上限，不可行）；(b) 页缘局部子三角裁剪（设备端需自绘路径，与现口径分叉）；(c) 换 OpenGL 绘制（推翻原生 Canvas 路线，与定版技术选型冲突）。建议维持现状，待真机观感反馈再定。
7. **旧版本构建脚本的远端清理**：本地已删 7 份历史脚本，GitHub 远端仍在（push 通道无删除语义）；是否在下次推送时用 delete_file 逐个清理远端旧脚本与旧 README 残留。
