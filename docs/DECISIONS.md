# 定稿决策（不要擅自更改）

1. **应用图标 = 定稿位图版**：3 号方案「极简浪花页角」（磨砂玻璃砖），以五档位图 PNG（mipmap-mdpi～xxxhdpi 的 ic_launcher*.png）+ anydpi 自适应图标 XML 形式存在。**禁止改回矢量前景**（不得新增 ic_launcher_foreground.xml 矢量文件、不得给 ic_launcher.xml / ic_launcher_round.xml 加指向矢量的条目）。v1.0.6 与 v1.0.10 两次被改回扁平矢量版均属误改，已分别在 v1.0.7、v1.0.11 纠回。手动构建脚本带图标守卫：res 下出现矢量 ic_launcher_foreground.xml 时构建直接失败。
2. **默认翻页 = 仿真翻页**：这是产品要求，新装默认 PAGE_ANIM_CURL，不得改回滑动默认。
