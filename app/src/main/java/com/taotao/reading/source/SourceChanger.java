package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
* 换源核心逻辑（纯 JVM、零 Android 依赖）：候选打分 / 排序过滤 / 章节映射。
* 并发搜索不在本类：UI 层用 App.io 线程池逐源调用 SourceEngine.search 汇总后，
* 把全部候选交给 {@link #rank} 过滤排序。
*/
public final class SourceChanger {

private SourceChanger() {
}

/** 带分数的候选。 */
public static class Scored {
public SearchBook book;
public double score;

public Scored() {
}

public Scored(SearchBook book, double score) {
this.book = book;
this.score = score;
}
}

/** 章节映射结果：index 为新目录中的下标（-1 表示无法映射），exact 为是否精确命中同名章节。 */
public static class MapResult {
public int index;
public boolean exact;

public MapResult() {
}

public MapResult(int index, boolean exact) {
this.index = index;
this.exact = exact;
}
}

// ------------------------------------------------------------------
// 打分
// ------------------------------------------------------------------

/**
* 候选与目标书的匹配度（0–100）：书名最高 70（相等 70 / 包含 50 / 字符集重合 0–40），
* 作者最高 30（相等 30 / 包含 18，任一为空不计分）。
*/
public static double score(SearchBook cand, String name, String author) {
if (cand == null) {
return 0;
}
String cn = normalize(cand.name);
String tn = normalize(name);
double s = 0;
if (!tn.isEmpty() &&!cn.isEmpty()) {
if (cn.equals(tn)) {
s += 70;
} else if (cn.contains(tn) || tn.contains(cn)) {
s += 50;
} else {
s += 40.0 * charOverlap(cn, tn);
}
}
String ca = normalize(cand.author);
String ta = normalize(author);
if (!ta.isEmpty() &&!ca.isEmpty()) {
if (ca.equals(ta)) {
s += 30;
} else if (ca.contains(ta) || ta.contains(ca)) {
s += 18;
}
}
return Math.min(100, s);
}

/** 两串不同字符集合的重合度：|交集| / max(|A|, |B|)，范围 0–1。 */
private static double charOverlap(String a, String b) {
Set<Character> sa = new HashSet<Character>();
for (int i = 0; i < a.length(); i++) sa.add(a.charAt(i));
Set<Character> sb = new HashSet<Character>();
for (int i = 0; i < b.length(); i++) sb.add(b.charAt(i));
if (sa.isEmpty() || sb.isEmpty()) {
return 0;
}
int inter = 0;
for (Character c: sa) {
if (sb.contains(c)) inter++;
}
return (double) inter / Math.max(sa.size(), sb.size());
}

// ------------------------------------------------------------------
// 排序过滤
// ------------------------------------------------------------------

/**
* 过滤掉源 URL 等于 excludeSourceUrl 的候选与 score &lt; 50 的候选，
* 按 score 降序返回（同分保持输入顺序）。
*/
public static List<Scored> rank(List<SearchBook> cands, String name, String author,
String excludeSourceUrl) {
List<Scored> out = new ArrayList<Scored>();
if (cands!= null) {
for (SearchBook b: cands) {
if (b == null) continue;
if (excludeSourceUrl!= null && excludeSourceUrl.equals(b.sourceUrl)) continue;
double sc = score(b, name, author);
if (sc >= 50) {
out.add(new Scored(b, sc));
}
}
}
Collections.sort(out, new Comparator<Scored>() {
@Override public int compare(Scored a, Scored b) {
return Double.compare(b.score, a.score);
}
});
return out;
}

// ------------------------------------------------------------------
// 章节映射
// ------------------------------------------------------------------

/**
* 把旧目录中的 oldIndex 映射到新目录：
* ① 归一化标题精确匹配；② oldIndex ±3 内邻近章节标题命中时按偏移推算；
* ③ 按进度比例 round(oldIndex/(oldTotal-1)*(newTotal-1)) 钳制。
* newTitles 为空返回 index=-1。
*/
public static MapResult mapChapter(List<String> oldTitles, int oldIndex, List<String> newTitles) {
if (newTitles == null || newTitles.isEmpty()) {
return new MapResult(-1, false);
}
int newTotal = newTitles.size();
if (oldTitles == null || oldTitles.isEmpty() || oldIndex < 0) {
return new MapResult(0, false);
}
int oldTotal = oldTitles.size();
int oi = Math.min(oldIndex, oldTotal - 1);

List<String> normNew = new ArrayList<String>(newTotal);
for (String t: newTitles) normNew.add(normalize(t));

// ① 精确匹配
String target = normalize(oldTitles.get(oi));
if (!target.isEmpty()) {
int hit = normNew.indexOf(target);
if (hit >= 0) {
return new MapResult(hit, true);
}
}
// ② 邻近匹配（±3）：邻章在新目录的位置 ± 偏移推算当前章位置
for (int d = 1; d <= 3; d++) {
int prev = oi - d;
if (prev >= 0) {
String t = normalize(oldTitles.get(prev));
if (!t.isEmpty()) {
int hit = normNew.indexOf(t);
if (hit >= 0) {
return new MapResult(clamp(hit + d, newTotal), false);
}
}
}
int next = oi + d;
if (next < oldTotal) {
String t = normalize(oldTitles.get(next));
if (!t.isEmpty()) {
int hit = normNew.indexOf(t);
if (hit >= 0) {
return new MapResult(clamp(hit - d, newTotal), false);
}
}
}
}
// ③ 进度比例回退
if (oldTotal <= 1) {
return new MapResult(0, false);
}
int idx = (int) Math.round((double) oi / (oldTotal - 1) * (newTotal - 1));
return new MapResult(clamp(idx, newTotal), false);
}

private static int clamp(int v, int total) {
if (v < 0) return 0;
if (v > total - 1) return total - 1;
return v;
}

// ------------------------------------------------------------------
// 归一化
// ------------------------------------------------------------------

/**
 * 去全部空白与常见书名号（《》〈〉「」『』""''等）、转小写。null 按空串处理。
 * v1.5.1 补剥半角/全角括号与连字符家族：不同源对同一章常有
 * 「第10章（上）」/「第10章(上)」/「第10章-上」之类写法差异，
 * 不剥会对不齐、精确匹配落空（两侧同经本归一化，剥除不改变相对关系）。
 */
static String normalize(String s) {
if (s == null) {
return "";
}
StringBuilder sb = new StringBuilder(s.length());
for (int i = 0; i < s.length(); i++) {
char c = s.charAt(i);
if (Character.isWhitespace(c) || c == '\u00A0' || c == '\u3000') {
continue;
}
switch (c) {
                case '\u300A': case '\u300B': case '\u3008': case '\u3009':
                case '\u300C': case '\u300D': case '\u300E': case '\u300F':
                case '\u3010': case '\u3011': case '"': case '\'':
                // v1.5.1：半角/全角括号与连字符家族（- － ‐ – —）
                case '(': case ')': case '\uFF08': case '\uFF09':
                case '-': case '\uFF0D': case '\u2010': case '\u2013': case '\u2014':
continue;
default:
sb.append(Character.toLowerCase(c));
}
}
return sb.toString();
}
}
