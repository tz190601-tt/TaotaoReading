# 定稿决策（不要擅自更改）

1. **应用图标 = Gemini 优化版位图**：tao 2026-12-12 定版，采用 Gemini 优化的「浪花+页角玻璃拟态」图标，以五档位图 PNG（mipmap-mdpi～xxxhdpi 的 ic_launcher*.png，共 15 张）+ anydpi 自适应图标 XML 形式存在。仓库内 PNG 同步待 Codex 提交（Muse/小豆通道推不了二进制）。**禁止改回矢量前景**（不得新增 ic_launcher_foreground.xml 矢量文件、不得给 ic_launcher.xml / ic_launcher_round.xml 加指向矢量的条目）。Windows 与 POSIX 构建脚本均带图标守卫：res 下出现矢量 ic_launcher_foreground.xml 或 PNG 不齐时构建直接失败。
2. **默认翻页 = 仿真翻页**：这是产品要求，新装默认 PAGE_ANIM_CURL，不得改回滑动默认。
3. **签名双线现状**：tao 手机现装 Muse 历史证书线，可覆盖升级保数据；4096 位 RSA 发布签名密钥在 tao 的 Windows 电脑上（仓库外）。禁止提交密钥、密码；未经 tao 批准不换签名、不改签名配置。Release 附件 APK 必须是与现装一致的历史证书包，CI 构建包签名不一致不得作为附件。
