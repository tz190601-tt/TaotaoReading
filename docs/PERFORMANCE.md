# 性能与本地验收基线

## 当前回归方法

使用独立测试设备与合成数据，记录设备、系统、构建类型、是否预热和查询耗时。功能一致性是前提，同设备重复测试后再比较耗时。

- 分别构造一个含 1,000 首曲目的歌单和 100 个各含 100 首曲目的歌单。比较批量封面结果与单歌单查询的前 12 首，检查同序号的曲目排序。
- 用 10,000 个 ID 加入重复与缺失项，核对恢复顺序和当前曲目。反复刷新播放进度时复用队列快照，更新元数据后验证标题和封面。
- 万象首页区分初次进入、切回、搜索曲库和仅搜索书籍。记录完整曲库读取次数，核对搜索取消后是否仍更新旧结果。
- 播放和预载同时读缓存时尝试清理与调整容量。确认最后一个读取者关闭后可以清理。解析期间测试暂停、拖动、继续和切歌。

## 历史数据 · v2.3.3

以下仅保留早期设备及构建的验收记录。

## 环境

- Android Emulator API 37，x86_64，AEHD 硬件加速
- 1080×2400，420 dpi，2 GB RAM，SwiftShader 渲染
- Release APK，`2.3.3 / 57`，独立发布签名
- 本地 TXT 样本，5 页

该环境适合比较回归方向和内存趋势，不代表真实手机的绝对帧率。

## 冷启动

五次 `am start -W -S` 的 TotalTime：

| 版本 | 结果（ms） | 均值 |
|---|---:|---:|
| 优化前 | 4425, 4352, 2889, 3031, 3524 | 3644 |
| 四 Tab 懒加载后 | 2961, 2784, 2979, 2963, 3026 | 2943 |

主界面 PSS 约从 24.7 MB 降至 22.5 MB。优化内容：

- 启动时只创建当前书架页。
- 发现、书源、我的在第一次切换时创建，并立即补发已收到的 insets。

## 阅读器与 GL 卷页

- 进入本地阅读器后，PSS 约从 63.3 MB 降至 39.9 MB；TTS 控制条改为按需创建后进一步降至约 36.9 MB。
- 连续翻页 20 次后的 PSS 约从 87.7 MB 降至 71.7 MB。
- 继续双向翻页 40 次后约 88.5 MB，未出现 OOM 或崩溃；该数值作为后续 GL 纹理治理基线。

优化内容：

- 1080×2400 页图不再复制到 2048×4096 的二次幂 Bitmap；直接使用满足 CLAMP_TO_EDGE、无 mipmap 条件的 NPOT 纹理。
- TTS 玻璃控制栏与按钮只在首次朗读时创建。

## 功能冒烟

- 本地 TXT 导入成功，5 页分页与连续翻页可用。
- 书架、发现、书源、我的四个 Tab 可依次首次创建并显示。
- Legado 漫画源包导入成功：33 个漫画源，32 个启用。
- 搜索可返回结果并进入详情页。

## 外部源兼容进展

- v2.3.3 基线上，MoomooDairy 条目图片链失败；漫畫狗书 `One Day` 详情成功但目录被误判为空。
- v2.3.4 补充 Legado `!N` 排除索引与多命中属性转 JS 后，漫畫狗书目录恢复正常，正文菜单显示 `1 / 12`，首图正常显示，后续失败页保留点按重试入口。
- v2.3.5 补齐 `ruleBookInfo.init` 与跨详情/目录/正文的 `java.put/get` 状态，状态按书源和书籍 URL 隔离，最多 64 本。
- v2.3.6 补齐 `toURL/base64DecodeToByteArray/getWebViewUA/toast/longToast/cacheFile`，降低成熟源 JS 方法缺失导致的静默失败。
- v2.3.7 补齐 source 变量/登录头、Cookie 助手、时间/UUID 和受控 AES 解密桥。
- v2.3.8 增加书源导入兼容体检与批量摘要，未知 JS 桥不再只能靠运行失败发现。
- MoomooDairy 图片链仍需按真实请求头与图片 URL 继续定位。
- 不能仅凭搜索结果判源可用；后续按“搜索 → 详情 → 目录 → 正文/图片”逐级留痕。

## 复测命令

```powershell
.\gradlew.bat --no-daemon :app:testDebugUnitTest :app:assembleRelease
adb install -r app\build\outputs\apk\release\app-release.apk
adb shell am start -W -S -n com.taotao.reading/.MainActivity
adb shell dumpsys meminfo com.taotao.reading
```

SurfaceView 在无窗口 SwiftShader 模拟器中可能无法截到 GL 内容；以 `uiautomator dump` 的文本/页码和 logcat 崩溃检查交叉验证。
