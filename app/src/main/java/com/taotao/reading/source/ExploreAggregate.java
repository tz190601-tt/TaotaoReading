package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
* 统一分类聚合抓取的纯逻辑（v2.3.17）：多源结果合并去重与分页轮换。
* 抓取本身（并发、超时、回调）在 ui.DiscoverPage，本类只管可单测的
* 合并口径，零 Android 依赖。
*
* <p>去重口径：同名同作者视为同一本书（跨源只留一条）；作者为空的
* 条目不跨源去重（同名不同书的误杀比重复更伤）。重复时保留健康度
* 更好的一条：已收录的是不健康源（目录/正文连续失败 ≥3，见
* {@link SourceStats#isUnhealthy}）、新到的是健康源时原位替换，
* 位置不变、来源换成健康源；健康度相同保留先到的一条。</p>
*
* <p>分页轮换：每个源入口独立记页码；某源返回空页或报错即退出
* 轮换（报错计入失败数），其余源继续翻页；全部退出才算到底。</p>
*/
public final class ExploreAggregate {

private ExploreAggregate() {
}

/** 跨源去重 key：归一化书名 + 作者；作者为空时带上来源（不跨源合并）。 */
public static String dedupKey(SearchBook b) {
if (b == null) {
return "";
}
String name = normalize(b.name);
String author = normalize(b.author);
if (author.isEmpty()) {
String origin = b.sourceUrl == null || b.sourceUrl.trim().isEmpty()
? normalize(b.sourceName): b.sourceUrl.trim();
return name + "\u0001\u0001" + origin;
}
return name + "\u0001" + author;
}

/** 归一化：去空白与常见标点、转小写，让「活着 」与「活着」同 key。 */
static String normalize(String s) {
if (s == null) {
return "";
}
StringBuilder sb = new StringBuilder(s.length());
for (int i = 0; i < s.length(); i++) {
char c = s.charAt(i);
if (Character.isWhitespace(c) || c == '\u3000' || c == '\u00B7' || c == '\u30FB'
                    || c == '\u300A' || c == '\u300B' || c == '\u300C' || c == '\u300D'
                    || c == '\u300E' || c == '\u300F' || c == '\u3010' || c == '\u3011') {
continue;
}
sb.append(Character.toLowerCase(c));
}
return sb.toString();
}

private static boolean unhealthy(SearchBook b, Map<String, SourceStats.Record> stats) {
if (stats == null || b == null || b.sourceUrl == null) {
return false;
}
return SourceStats.isUnhealthy(stats.get(b.sourceUrl));
}

/**
* 把一批结果合并进 results（主线程调用，与 index 同步维护）。
* 返回实际新增条数（原位替换不算新增）。
*
* @param results 已收录结果（会被原地追加/替换）
* @param index dedupKey → results 下标，调用方持有并在清空时同步清
* @param batch 本批新结果（单源一页）
* @param stats 真机健康统计快照，可为 null（全按健康处理）
*/
public static int merge(List<SearchBook> results, Map<String, Integer> index,
List<SearchBook> batch,
Map<String, SourceStats.Record> stats) {
if (results == null || index == null || batch == null) {
return 0;
}
int added = 0;
for (SearchBook b: batch) {
if (b == null || b.name == null || b.name.trim().isEmpty()) {
continue;
}
String key = dedupKey(b);
Integer at = index.get(key);
if (at == null || at < 0 || at >= results.size()) {
index.put(key, results.size());
results.add(b);
added++;
} else {
SearchBook existing = results.get(at);
if (unhealthy(existing, stats) &&!unhealthy(b, stats)) {
results.set(at, b); // 健康源顶替不健康源，位置不变
}
}
}
return added;
}

/**
* 聚合分页轮换状态：每个源入口的下一页码与存活标记。
* 非线程安全，由主线程在回调里推进（与 DiscoverPage 现有状态机同口径）。
*/
public static final class Pager {
/** 单源聚合分页上限（审查 L6）。 */
static final int MAX_PAGES_PER_SOURCE = 50;

private final List<ExploreCategories.Entry> entries;
private final int[] nextPage;
private final boolean[] active;
private int failed;
private int emptied;

public Pager(List<ExploreCategories.Entry> entries) {
this.entries = entries == null
? new ArrayList<ExploreCategories.Entry>()
: new ArrayList<>(entries);
this.nextPage = new int[this.entries.size()];
this.active = new boolean[this.entries.size()];
for (int i = 0; i < this.entries.size(); i++) {
nextPage[i] = 1;
active[i] = true;
}
}

public int total() {
return entries.size();
}

/** 仍在轮换（还有下一页可抓）的源数。 */
public int activeCount() {
int n = 0;
for (boolean a: active) {
if (a) {
n++;
}
}
return n;
}

public boolean allDone() {
return activeCount() == 0;
}

/** 本轮要抓的源下标（存活源），顺序即 entries 顺序。 */
public List<Integer> roundIndices() {
List<Integer> out = new ArrayList<>();
for (int i = 0; i < entries.size(); i++) {
if (active[i]) {
out.add(i);
}
}
return out;
}

public ExploreCategories.Entry entryAt(int index) {
return index < 0 || index >= entries.size() ? null : entries.get(index);
}

public int pageAt(int index) {
return index < 0 || index >= nextPage.length ? 1 : nextPage[index];
}

/**
* 记一个源本轮的结果：count&gt;0 且无错 → 页码推进、继续轮换；
* count==0（空页）→ 退出轮换；error → 退出轮换并计失败。
*/
public void mark(int index, int count, boolean error) {
if (index < 0 || index >= entries.size() ||!active[index]) {
return;
}
if (error) {
active[index] = false;
failed++;
} else if (count <= 0) {
active[index] = false;
emptied++;
} else if (nextPage[index] >= MAX_PAGES_PER_SOURCE) {
// v2.3.19 审查 L6：源忽略 page 恒返回同页时靠页数上限退出轮换
active[index] = false;
emptied++;
} else {
nextPage[index]++;
}
}

/** 已退出轮换中因报错退出的源数（状态文案用）。 */
public int failedCount() {
return failed;
}

/** 已退出轮换中因空页退出的源数。 */
public int emptiedCount() {
return emptied;
}
}

/** 便捷构造空 index（调用方持有）。 */
public static Map<String, Integer> newIndex() {
return new HashMap<>();
}
}
