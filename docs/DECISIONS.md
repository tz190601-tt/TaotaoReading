# 定稿决策（不要擅自更改）

1. **应用图标 = 位图版**：采用「晴空蓝底 + 底部大面积展开书页」的极简方向：高明度蓝色背景、单个暖白主形、无玻璃纹理/描边/阴影/额外小符号，以五档位图 PNG（mipmap-mdpi～xxxhdpi 的 ic_launcher*.png）+ anydpi 自适应图标 XML 形式存在。2026-12-09 起由 `tools/generate_launcher_icons.ps1` 确定性生成。**禁止改回矢量前景**（不得新增 ic_launcher_foreground.xml 矢量文件、不得给 ic_launcher.xml / ic_launcher_round.xml 加指向矢量的条目）。Windows 与 POSIX 构建脚本均带图标守卫：res 下出现矢量 ic_launcher_foreground.xml 或 PNG 不齐时构建直接失败。
2. **默认翻页 = 仿真翻页**：这是产品要求，新装默认 PAGE_ANIM_CURL，不得改回滑动默认。
3. **发布签名 = 独立长期身份**：v2.3.3 起使用仓库外的 4096 位 RSA 发布密钥，密码仅存于被忽略的本机配置。禁止提交密钥、密码或把正式构建退回临时 Debug 身份；旧 Muse 安装需卸载后全新安装。
