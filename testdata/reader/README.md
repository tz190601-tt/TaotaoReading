# 阅读器离线回归样本

运行项目的 `:app:runJvmTests` 即可。测试优先读取 `testdata` 根目录中的历史文件。文件缺失时，日志逐项输出 `[OFFLINE]`，汇总中的 `JVM offline sample substitutions` 单独统计替代次数。未执行的检查仍以 `[SKIP]` 或 `SKIP -` 标记。

| 历史文件 | 离线覆盖 | 未覆盖 |
| --- | --- | --- |
| books.json | explore.json 包含 4 种分类入口。两个手写 HTML 页面校验列表边界、书名和条目数 | 历史大包中 800 多个源的分布及真实网页结构 |
| baozi-naruto.html、baozi-chapter1.html | JavaBridgeCompatTest 生成 360 章目录和含干扰图的图片页，验证章节顺序、繁简转换、相对链接和懒加载 | 实际站点页面与图片下载 |
| clean_rules.json | 使用 1,132 条内置规则和 28 条标题样本，覆盖导入、预览、标题迁移、脚本替换 | 原包 1,176 条数据的完整分布和外部自定义规则 |

title-only.json 固定了 v2.4.5 迁移名单中的名称和正则。测试运行时独立读取此文件，不能从当前待测名单动态生成预期值。两个 HTML 文件是为测试手写的页面，没有抓取站点内容。

桌面 JDK 和 Android 对正则字符类的默认处理存在差异。中文段落测试在 JDK 中显式使用 Unicode 字符类，生产规则保持原样。设备结果需要在 Android 单独验证。
