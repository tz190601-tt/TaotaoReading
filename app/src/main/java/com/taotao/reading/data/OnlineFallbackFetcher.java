package com.taotao.reading.data;

import android.content.Context;

import com.taotao.reading.source.BackupSourcePicker;
import com.taotao.reading.source.BookDetail;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.ChapterAlign;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceChanger;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.TocItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 在线章节质量兜底的网络适配（v1.8.0）：为当前章找一个备用源的同章原文。
 *
 * <p>决策（是否触发、是否替换）在纯类
 * {@link com.taotao.reading.source.OnlineChapterFallback}；本类只负责
 * 「按 {@link BackupSourcePicker} 选 1 个备用源（免登录优先、同家族
 * 降序）→ 搜索同书 → 抓详情/目录 → {@link ChapterAlign} 对齐 → 抓同章
 * 原文」这一条链，解析口径与 BookDownloader 的交叉校验准备一致。</p>
 *
 * <p>纪律：同步阻塞，必须在后台线程调用；任何一步失败/超时/未对齐
 * 返回 null，调用方静默回退主源原文。整链预算 {@link #BUDGET_MS}
 * （12 秒，与既有单源 JS 预算同口径），在每个网络步骤前检查，超限
 * 立即放弃；单次请求本身由 SourceEngine/Http 的 15 秒超时兜底。</p>
 */
public final class OnlineFallbackFetcher {

    /** 「在线章节质量兜底」开关的 Prefs 键（「我的 → 下载」里拨动），默认开。 */
    public static final String PREF_KEY_ONLINE_FALLBACK = "online_chapter_fallback";

    /** 整条兜底链的总预算（毫秒）：步骤间检查点，超限放弃本次兜底。 */
    public static final long BUDGET_MS = 12_000L;

    private OnlineFallbackFetcher() {
    }

    /**
     * 抓备用源同章原文。
     *
     * @param chapters     主源完整目录（对齐需要全量标题）
     * @param chapterIndex 当前章在主目录中的下标
     * @return 备用源同章原文；选不到源/解析失败/未对齐/超时/正文为空一律 null
     */
    public static String fetchBackupText(Context ctx, Book book,
                                         List<Chapter> chapters, int chapterIndex) {
        if (ctx == null || book == null || chapters == null
                || chapterIndex < 0 || chapterIndex >= chapters.size()) {
            return null;
        }
        final long deadline = System.currentTimeMillis() + BUDGET_MS;
        try {
            SourceDao dao = new SourceDao(ctx);
            SourceDao.SourceRow mainRow = book.sourceUrl == null
                    ? null : dao.getByUrl(book.sourceUrl);
            String mainName = "";
            if (mainRow != null && mainRow.rawJson != null) {
                try {
                    BookSource ms = BookSource.parse(mainRow.rawJson);
                    if (ms != null && ms.bookSourceName != null) {
                        mainName = ms.bookSourceName;
                    }
                } catch (Exception ignored) {
                    // 主源名取不到只影响家族排序，不阻塞兜底
                }
            }
            List<SourceDao.SourceRow> rows = dao.listAll();
            List<BackupSourcePicker.SourceInfo> infos =
                    new ArrayList<BackupSourcePicker.SourceInfo>();
            Map<String, SourceDao.SourceRow> byUrl =
                    new HashMap<String, SourceDao.SourceRow>();
            int ord = 0;
            for (SourceDao.SourceRow r : rows) {
                if (r == null || !r.enabled || r.rawJson == null || r.url == null) {
                    continue;
                }
                infos.add(new BackupSourcePicker.SourceInfo(r.name, r.url, r.group, ord++));
                byUrl.put(r.url, r);
            }
            List<BackupSourcePicker.SourceInfo> picked =
                    BackupSourcePicker.pick(infos, mainName, book.sourceUrl);
            if (picked.isEmpty()) {
                return null;
            }
            // 在线兜底只试 1 个备用源：控制打开章节的等待成本
            SourceDao.SourceRow row = byUrl.get(picked.get(0).url);
            if (row == null) {
                return null;
            }
            BookSource bsrc = BookSource.parse(row.rawJson);

            if (System.currentTimeMillis() > deadline) return null;
            List<SearchBook> found = SourceEngine.search(
                    bsrc, book.name == null ? "" : book.name);
            List<SourceChanger.Scored> ranked =
                    SourceChanger.rank(found, book.name, book.author, book.sourceUrl);
            if (ranked.isEmpty()) {
                return null;
            }
            if (System.currentTimeMillis() > deadline) return null;
            BookDetail detail = SourceEngine.fetchDetail(bsrc, ranked.get(0).book);
            String tocUrl = detail.tocUrl != null && !detail.tocUrl.isEmpty()
                    ? detail.tocUrl : detail.bookUrl;
            if (System.currentTimeMillis() > deadline) return null;
            List<TocItem> toc = SourceEngine.fetchToc(bsrc, detail.bookUrl, tocUrl);
            if (toc == null || toc.isEmpty()) {
                return null;
            }
            List<String> mainTitles = new ArrayList<String>();
            for (Chapter c : chapters) {
                mainTitles.add(c.title);
            }
            List<String> bTitles = new ArrayList<String>();
            for (TocItem t : toc) {
                bTitles.add(t.title);
            }
            int[] align = ChapterAlign.align(mainTitles, bTitles);
            int bi = chapterIndex < align.length ? align[chapterIndex] : -1;
            if (bi < 0 || bi >= toc.size()) {
                return null;
            }
            TocItem item = toc.get(bi);
            if (item.url == null || item.url.isEmpty()) {
                return null;
            }
            if (System.currentTimeMillis() > deadline) return null;
            String txt = SourceEngine.fetchContent(bsrc, detail.bookUrl, item.url);
            return (txt == null || txt.isEmpty()) ? null : txt;
        } catch (Exception e) {
            // 备用链任何异常：静默降级，调用方用主源原文照常阅读
            return null;
        }
    }
}
