# 涛涛阅读 v1.0.6（commit ceb9e1f）对比分析

- 基线：我们 v1.0.5（远端 5162535 + 2305d29），本地目录 `~/workspace/android-projects/TaotaoReading/`
- 对象：另一位 AI agent 的提交 ceb9e1fe779504fdfa14065ea8583b7c2027df45「v1.0.6 工程加固：可复现构建与全链路自测」，父提交正是 2305d29，无分叉
- 方法：经 GitHub API 递归拉取该提交全部 120 个文件（字节数与清单逐一核对一致）到本目录，与 v1.0.5 逐文件 diff；再用本机手动管线复刻构建并实测
- 结论先行：**这是一次真实、克制、质量过硬的工程加固提交。commit message 五条自述全部属实，无夹带未声明的功能改动；v1.0.5 四项成果完好无损；版本号正确递增到 17/1.0.6；无新权限、无新运行时依赖类别、无签名相关改动。** 值得学的有 7 条（见第三节），要注意的点有 5 条（见第四节）。

---

## 一、对方具体改了什么（逐条核实）

### 1. 构建体系（新增/替换）
- **新增 `build.ps1`（约 420 行 PowerShell）**：一条命令完成「依赖下载+SHA-256 校验 → JVM 自测（失败即中止构建）→ aapt2/javac/d8/zipalign/apksigner → badging 核对」的完整管线。细节扎实：
  - 7 个依赖 jar 全部写死 Maven Central 地址 + SHA-256，缓存命中也先验哈希再用；
  - 构建前交叉核对 `app/build.gradle` 与 `AndroidManifest.xml` 的 versionCode/versionName，不一致直接失败；
  - 清理工作目录前有路径越界防护（拒绝清理 `.build/` 之外的路径）；
  - v1.0.6 的 Manifest 按 AGP 约定去掉了 `package` 属性和 `<uses-sdk>` 元素，build.ps1 在临时副本里注入 package、并给 aapt2 link 传 `--min-sdk-version/--target-sdk-version`，处理得干净；
  - 编译带 `-Xlint:all,-deprecation`。
- **新增 Gradle Wrapper**（gradlew/gradlew.bat/gradle/wrapper/*）与 `app/build.gradle` 依赖声明（jsoup 1.18.3、JsoupXpath 2.5.3、rhino 1.7.15、slf4j-nop 1.7.36），`gradle.properties` 增加 `android.overridePathCheck=true`（Windows 路径检查的已知 workaround）。仓库不再 vendor jar（`app/libs/` 整体消失）。
- **`build-manual.sh` 被替换成一个 10 行的转发壳**：检查 pwsh 存在后转调 build.ps1（见第四节风险 1）。
- 新增 `.gitignore`（排除 build/、*.apk、*.keystore、local.properties 等）。

### 2. 测试源集迁移（属实）
- 20 个 `*Test.java` 从 `app/src/main/java` 迁到标准位置 `app/src/test/java`，主源集从此零测试类（我们 v1.0.5 是靠构建脚本按文件名排除，迁源集后结构本身就干净）。
- 5 个测试文件的 diff 只有类注释里的运行说明改为 `.\build.ps1 -SkipBuild`，**断言零改动**（已逐个核对：ThemeFallbackTest、EpubImporterTest、DownloadLogicTest、SourceEngineTest、ExploreKindsTest）。

### 3. 主线程 I/O 与事务治理（属实，且是真问题真修法）
- **净化迁移后台事务化**：`MainActivity.migrateReplaceRulesOnce()` 原来在主线程逐条 `dao.delete()` 且吞掉一切异常、无论成败都打完成标记；新版移到 `App.io()` 交互池执行，新增 `ReplaceDao.deleteAll()` 单事务批量删除，**只有事务提交成功才写 Prefs 完成标记**，失败记 Log 下次启动重试。
- **本地章节处理移出主线程**：`ReaderActivity` 本地书切章原来在主线程做 substring + purify（净化规则是正则链，大章会卡 UI）；新版走 `App.io()` + 既有 `chapterLoadSeq` 序号防乱序回主线程，并补了异常分支显示错误。
- **本地全文按堆预算读取**：`readLocalText` 改为先查文件存在，再按 `Runtime.maxMemory()` 预算拦截（字节数×3 超过最大堆 60% 即明确报错），用 `Files.readAllBytes` + `StandardCharsets.UTF_8` 替代手写流拷贝；原来名存实亡的 charset 参数被删（恒 UTF-8 的语义和注释保留）。
- **下载写库/取消/删除事务加固**：
  - `DownloadedStore.put()` 改为返回 boolean，写库失败不再被 `BookDownloader` 误记为下载成功；`deleteBook()` 改为单事务 + 返回结果；
  - `BookDownloader` 新增 `cancelAndThen()`；完成度计数修正（`done = total - queue.size()`，原来用已下载索引集合大小，集合含过期索引时会算错）；`result.done` 做 `min(total, …)` 钳制；
  - `DownloadUi` 的「删除下载」原来在主线程点按回调里直接删库，新版移到 `App.io()` 并按结果给 Toast 反馈；
  - `BookshelfPage.confirmDelete()` 新增竞态处理：要删的书正在下载时先取消下载、等下载线程退出后再删，并按删除结果回 Toast（原来恒显示「已删除」）。
- **删书架同步清理离线正文**：`BookDao.delete()` 的同一事务里新增删除 `downloaded_chapters` 与 `downloads` 两表，并改为返回 boolean、仅在 DB 删除提交后才删本地文件。⚠️ 这是**行为语义变更**（v1.0.5 的设计是删书与删下载互不影响、DownloadedStore 类注释明示），commit message 有声明、不算夹带，但 tao 应知晓：以后在书架删书会连离线下载一并清掉（好处是杜绝孤儿数据占空间）。

### 4. Locale / Insets / 无障碍 / API 注解（属实）
- **Locale.ROOT 全面化**：AnalyzeRule、SourceEngine、JsEngine、Http、EpubImporter 中所有与协议/规则解析相关的 `toLowerCase()/toUpperCase()/String.format("%02x")` 全部改为 `Locale.ROOT`——防土耳其语等地区设置下 `I/i` 映射把 `@JS:`、标签名、charset 判断搞坏的经典坑。ReaderActivity 的百分比/行距显示格式则用 `Locale.getDefault()`（面向用户的本地化小数点），分工正确。
- **Insets 现代化**：ReaderActivity 删掉用 `getIdentifier("status_bar_height")` 猜状态栏高度的老办法，改用 `OnApplyWindowInsetsListener` 取真实 insets 动态设置 ReaderView 顶内边距与顶栏 margin（API 30+ 用 typed insets、低版本回退 `getSystemWindowInsetTop`）。顺带清掉 minSdk 26 下已成死代码的 `SDK_INT>=21`、`SDK_INT<17` 判断。
- **无障碍/点击规范**：GlassTabBar、ReaderView 补 `performClick()` 重写并在触摸判定为点击时调用（满足 lint 的 TouchDelegate/performClick 规范，TalkBack 等可正确触发）。
- **API 注解与杂项**：RenderNodeBlurController 补 `@TargetApi(S)`；JsEngine.JsTimeoutError、RegexGuard.RegexTimeoutException 补 `serialVersionUID`。

### 5. 资源与文档清理（属实，一处需 tao 拍板）
- **启动图标全矢量化**：删除 15 张 mipmap PNG（五档密度 × 常规/前景/圆形），新增 `ic_launcher_foreground.xml` 矢量图（白纸页 + 蓝色折角 + 两道浪花线，构图对应定版的 3 号「极简浪花页角」），并给 adaptive-icon 补了 `<monochrome>`（支持 Android 13 主题图标）。minSdk 26 全系支持 adaptive icon，删 PNG 不影响任何受支持设备。⚠️ 但这是**把定版位图图标重绘成了扁平矢量版**，磨砂玻璃质感没有了——视觉变更，建议 tao 看真机效果再定。
- **噪点纹理程序化**：`glass/blur/Noise.java` 不再解码 `blue_noise.webp`（资源随之删除），改为 xorshift 伪随机程序生成 64×64 噪点（alpha 6–21、蓝色调 0x59D7FF），两个 BlurController 的调用签名同步简化。去掉一个二进制资源和一条解码失败路径，噪点观感由「蓝噪纹理 15% 不透明」变为更 subtle 的逐像素噪点。
- README（97 行 diff）与 docs/ARCHITECTURE.md 同步更新到 1.0.6 与新依赖策略；RenderNodeBlurController 里一条 vendor TODO 注释被删（无功能影响）。

### 未发现的东西
- 无未声明的功能新增/删除：生产代码共 19 个文件有 diff，全部落在上述五类内；
- `DownloadedStore.approxSizeBytes()` 被删——已核对全仓无调用方（MinePage 用的是 ContentCache 的同名方法，完好），是干净的死代码清理；
- 权限清单与 v1.0.5 逐条比对**完全一致**（INTERNET、ACCESS_NETWORK_STATE，无新增）；
- 无签名、keystore 相关代码改动（build.ps1 的签名策略另见风险 2）。

---

## 二、v1.0.5 四项成果回归检查（全部完好）

| 成果 | v1.0.6 状态 | 证据 |
|---|---|---|
| SourceEngine 搜索路径 resolveKindUrl 相对地址修复 | ✅ 原样保留 | SourceEngine.java:1149 `buildListRequest(ctx, src, resolveKindUrl(base, raw), keyword, 1)`，该文件 diff 只有 Locale 改动 |
| ReaderActivity.showChapter 首行隐藏 errorBox | ✅ 原样保留 | ReaderActivity.java:585（showChapter 方法 584 行起），注释一字未动 |
| Kitty 主题零残留 | ✅ 保持 | 主源集 grep `kitty/DecoArt` 零命中（仅 ThemeFallbackTest 里以「已移除标识」作兜底断言，属有意保留） |
| 整本下载功能 | ✅ 完整且被加固 | BookDownloader/DownloadLogic/DownloadedStore/DownloadUi/DbHelper v3 两表都在，且写库结果、取消竞态、删书清理都比 1.0.5 更严谨（语义变更见一.3） |

版本号：Manifest 与 build.gradle 双处均为 versionCode 17 / versionName 1.0.6 ✅（且 build.ps1 有双处一致性校验）。

---

## 三、值得我们学进工作流的点（具体到证据）

1. **自测前置为构建门禁**：build.ps1 把「跑全部 JVM 自测」放在打包之前、任一失败中止构建。我们以前是「构建完再单独跑测试」，顺序倒过来后不可能再产出一个没过测试的 APK。
2. **依赖钉死 + 哈希校验**：7 个 jar 的版本与 SHA-256 写死在构建脚本里，缓存也要验哈希。我们实测：v1.0.5 的 6 个 vendor jar 与其固定值逐一吻合，另按其固定值从 Maven Central 下载 slf4j-nop，哈希同样吻合——可复现是真的做到了，不是口号。
3. **版本双写一致性校验**：versionCode/Name 在 gradle 与 manifest 两处互相校验，不一致直接构建失败，杜绝「改了一处忘另一处」。
4. **迁移类操作的三件套**：后台线程 + 单事务 + 成功才打完成标记（失败留待重试）。我们的 v1.0.3 迁移是主线程逐条删 + 吞异常 + 无条件打标记，被用户数据量放大后既卡首启又可能半途静默失败——这条最值得立刻学。
5. **写操作返回成败、UI 按结果反馈**：put/delete 从 void 改 boolean，删除失败时 Toast 明说「请稍后重试」而不是假报成功。我们多处「兜底不崩溃」的静默吞异常在写路径上会掩盖数据丢失。
6. **竞态按「先停生产者再删数据」处理**：删正在下载的书，先 cancelAndThen 等下载线程退出再删库，而不是直接删完等下载线程写回已删数据。
7. **资源程序化/矢量化瘦身**：噪点 PRNG 生成、图标全矢量，APK 因此小了约 509KB（1,931,201 → 1,422,005 字节，实测差值 509,196 与删掉的 PNG+webp 总量 507,483 基本吻合）。少一个二进制资源就少一份仓库同步负担（我们快照推送本来就推不了二进制）。
8. **Locale.ROOT 纪律**：凡是协议关键字、规则文本、十六进制格式化的大小写转换一律 Locale.ROOT，显示给人看的才用默认 Locale。我们的代码里还散着若干裸 `toLowerCase()`（本次对方已顺手清掉引擎侧的），值得定为规矩。

## 四、风险与要注意的点

1. **build-manual.sh 被转发壳取代**：对方把我们在这台 VM 上唯一可用的 POSIX 构建入口改成了「需要 pwsh」。其统一入口防漂移的意图没错，但对我们的环境是减分：本机无 pwsh、Gradle 也跑不了（守护进程回环 TCP 被网络守卫重置，既定事实，未重试）。**借鉴思路、不照搬入口**：本目录已放 `build-manual-v106.sh`，按 build.ps1 同语义（哈希校验→自测门禁→打包→badging）用 SDK 工具链复刻，实测通过。
2. **build.ps1 的签名证书与我们的不是同一把**：它在 Windows 上把 keystore 放在 `%LOCALAPPDATA%\TaotaoReading\`，首次构建会新生成——用它在 Windows 打出的 APK **不能覆盖安装**我们 ~/tools/taotao-debug.keystore 签名的历史版本（需先卸载）。本次交付的 APK 用我们的历史 keystore 签名，证书 SHA-256 `657928b9…` 与 v1.0.5 逐字一致，可直接覆盖升级。此事应提醒 tao：两个构建入口的产物不可混装。
3. **删书语义变更**（见一.3）：删书架书 = 连离线下载一起删。若 tao 习惯「删书留缓存」，需回滚这一条；否则是更合理的空间治理。
4. **图标视觉变更**（见一.5）：定版 3 号图标由位图变矢量重绘，建议真机目检后再定去留。
5. **Gradle 路线在本机仍不可用**：Wrapper 与依赖声明写得规范，但受 VM 网络守卫限制无法验证 Gradle 构建本身；其可复现性目前只由 build.ps1 路线（及我们的复刻脚本）证明。另 v1.0.6 仓库 testdata 只有 test-novel.txt，ExploreKindsTest 的真实数据夹具（books.json 等）不在仓库内、无数据时该测试是 SKIP 而非 FAIL——他们在 Windows 上的「自测全过」含这一水分，我们复跑时指向了 `~/workspace/android-projects/testdata/` 的真实夹具，全量真跑无 SKIP。

## 五、本机构建与验证结果（复刻管线实测）

- 脚本：`build-manual-v106.sh`（本目录内），依赖 7 个 jar SHA-256 全部校验通过；
- JVM 自测：**20/20 类全过，日志共 329 条 PASS、无 SKIP、无 FAIL**（ExploreKindsTest 使用真实 books.json/HTML 夹具）；
- APK：`TaotaoReading-v1.0.6.apk`，**1,422,005 字节**；aapt2 badging：package `com.taotao.reading`、versionCode 17、versionName 1.0.6、minSdk 26、targetSdk 35；apksigner verify 通过，证书与 v1.0.5 相同（`657928b9000f0b58…`）；
- 模拟器（AVD taotao_atd）：开机后先覆盖安装——首次安装时 guest 的 system_server 被 Watchdog 杀掉一次（TCG 环境的老问题，与 APK 无关），待其自恢复后 `install -r` 成功，**从 v1.0.5(16) 覆盖升级到 v1.0.6(17)**；冷启动 MainActivity 到 Resumed，uiautomator dump 核对：书架页正常渲染（原有 2 本测试书数据在升级后保留）、底部四 Tab（书架/发现/书源/我的）齐全，进程稳定无崩溃日志。在线功能（搜索/下载全链路）因 guest 无网络未验，与历史版本同一欠账。
