package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SourceChanger {

private SourceChanger() {
}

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

public static double score(SearchBook cand, String name, String author) {
return scoreNormalized(cand, normalize(name), normalize(author));
}

private static double scoreNormalized(SearchBook cand, String tn, String ta) {
if (cand == null) {
return 0;
}
String cn = normalize(cand.name);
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
if (!ta.isEmpty() &&!ca.isEmpty()) {
if (ca.equals(ta)) {
s += 30;
} else if (ca.contains(ta) || ta.contains(ca)) {
s += 18;
}
}
return Math.min(100, s);
}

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

public static List<Scored> rank(List<SearchBook> cands, String name, String author,
String excludeSourceUrl) {
List<Scored> out = new ArrayList<Scored>();
if (cands!= null) {

String tn = normalize(name);
String ta = normalize(author);
for (SearchBook b: cands) {
if (b == null) continue;
if (excludeSourceUrl!= null && excludeSourceUrl.equals(b.sourceUrl)) continue;
double sc = scoreNormalized(b, tn, ta);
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

java.util.Map<String, Integer> firstIndex = new java.util.HashMap<String, Integer>();
for (int i = 0; i < normNew.size(); i++) {
if (!firstIndex.containsKey(normNew.get(i))) firstIndex.put(normNew.get(i), i);
}

String target = normalize(oldTitles.get(oi));
if (!target.isEmpty()) {
Integer hitBox = firstIndex.get(target);
int hit = hitBox == null ? -1 : hitBox;
if (hit >= 0) {
return new MapResult(hit, true);
}
}

for (int d = 1; d <= 3; d++) {
int prev = oi - d;
if (prev >= 0) {
String t = normalize(oldTitles.get(prev));
if (!t.isEmpty()) {
Integer hb = firstIndex.get(t);
int hit = hb == null ? -1 : hb;
if (hit >= 0) {
return new MapResult(clamp(hit + d, newTotal), false);
}
}
}
int next = oi + d;
if (next < oldTotal) {
String t = normalize(oldTitles.get(next));
if (!t.isEmpty()) {
Integer hb = firstIndex.get(t);
int hit = hb == null ? -1 : hb;
if (hit >= 0) {
return new MapResult(clamp(hit - d, newTotal), false);
}
}
}
}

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
