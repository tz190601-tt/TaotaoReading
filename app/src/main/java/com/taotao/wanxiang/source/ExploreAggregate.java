package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ExploreAggregate {

private ExploreAggregate() {
}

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

public static String pageFingerprint(List<SearchBook> batch) {
if (batch == null || batch.isEmpty()) {
return "";
}
StringBuilder sb = new StringBuilder();
for (SearchBook b : batch) {
if (b == null) {
continue;
}
sb.append(dedupKey(b)).append('\u0002')
.append(b.bookUrl == null ? "" : b.bookUrl.trim()).append('\u0003');
}
return sb.toString();
}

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
results.set(at, b);
}
}
}
return added;
}

public static final class Pager {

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

active[index] = false;
emptied++;
} else {
nextPage[index]++;
}
}

public int failedCount() {
return failed;
}

public int emptiedCount() {
return emptied;
}
}

public static Map<String, Integer> newIndex() {
return new HashMap<>();
}
}
