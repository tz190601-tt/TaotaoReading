# 开源阅读软件技术调研（摘要）

调研时间：2026-11-30。完整结论已融入 `docs/ARCHITECTURE.md`，此处留要点与来源。

## Legado（阅读 3.0）书源体系

- 原仓库 gedoor/legado 约 47.3k stars，原作者已停更，代码在 fork 中流传；以其随附帮助文档（ruleHelp.md / jsHelp.md）为规范来源。
- 书源 = 一个 JSON 对象：基本信息（bookSourceUrl 唯一标识、bookSourceName、bookSourceGroup、bookSourceType）、请求配置（searchUrl 模板 + `,{}` 选项、exploreUrl、header、loginUrl/loginUi、jsLib、concurrentRate、respondTime、enabledCookieJar）+ 五组规则：ruleSearch / ruleExplore / ruleBookInfo / ruleToc / ruleContent。
- 规则引擎按前缀分发：无前缀/`@@` = JSoup Default 简写；`@css:` CSS 选择器；`@XPath:`/`//` XPath（JsoupXpath）；`@Json:`/`$.` JSONPath；`:` 正则 AllInOne；`<js>`/`@js:` Rhino JS；`{{...}}` 内嵌 JS 表达式。组合符：`&&` 合并、`||` 回退、`%%` 交叉合并；尾部 `##正则##替换` 做替换净化。
- 分页：ruleToc.nextTocUrl、ruleContent.nextContentUrl 循环抓取拼接。
- 并发搜索：多源并行、单源限速+超时隔离、结果按 weight 排序回填；正文落盘缓存、换源、目录增量更新。
- 生态：订阅源（RssSource）、替换净化规则（ReplaceRule）、TXT 目录规则、主题、阅读配置都可 JSON 导入（legado://import/...）。**App 不预置任何书源，用户自行导入。**

## 其他参考项目

- KOReader（约 31.4k）：排版引擎思想（流式重排、断词、进度同步）。
- AnxReader（约 9.3k）：现代 UI 审美与动效、全格式、WebDAV 同步，最接近"华丽商业级"的开源参照。
- Librera（约 5.1k）：格式兼容广度、OPDS。
- any-reader（约 1.2k）：把 Legado 规则管线抽成独立引擎库的分层参考。

## 排版与翻页

- Canvas 自绘分页：预处理（净化→分段，保留字符偏移映射）→ Paint.breakText 断行（标点禁则）→ 按行高分页 → 每页记录起止字符偏移；进度按字符偏移存，不按页码；分页结果按"章节+排版参数 hash" LRU 缓存。
- 仿真翻页：贝塞尔卷页几何（触点+固定角算控制点），三区域绘制（当前页/页背/下一页）+ 渐变阴影与高光；翻页动画做成可插拔接口（仿真/覆盖/滑动/滚动/无动画）。

## 关键来源

- https://github.com/gedoor/legado ；fork：https://github.com/821938089/legado
- https://deepwiki.com/mctiantian2501314/legado/5.1-book-source-rules
- https://github.com/koreader/koreader ；https://github.com/Anxcye/anx-reader ；https://github.com/foobnix/LibreraReader
