package com.taotao.reading.reader;

/**
 * GL 卷页（harism CurlView）与阅读器（ReaderView）之间的页索引同步决策。
 *
 * <p>背景：v1.5.0 起仿真翻页由 GL CurlView 承担绘制与手势，ReaderView 仍是
 * 分页、当前页与进度落盘的唯一状态源。两侧索引可能各自变化：
 * 用户在 GL 里拖动翻页（GL 侧变）、自动阅读/TTS/目录跳转驱动 ReaderView
 * 程序化翻页（阅读器侧变）。本类只做纯决策：给定两侧当前索引与上次已同步
 * 索引，判定本轮该把谁同步给谁；执行（setCurrentIndex / 置页）由宿主完成。</p>
 *
 * <p>规则：
 * <ul>
 *   <li>两侧一致：无动作，并把该索引记为已同步。</li>
 *   <li>从未同步过（synced&lt;0，如刚进入 GL 模式）：阅读器是真源，PUSH。</li>
 *   <li>只有 GL 侧动过：PULL（把 GL 索引回写阅读器，走正常切页回调落盘）。</li>
 *   <li>只有阅读器侧动过、或两侧都动过：阅读器优先，PUSH
 *       （GL 无程序化动画 API，宿主以 setCurrentIndex 跳切跟随）。</li>
 * </ul>
 * 索引一律先夹紧到 [0, pageCount-1] 再比较，避免切章瞬间页数变化越界。</p>
 */
public final class GlPageSync {

    public enum Action { NONE, PUSH_TO_GL, PULL_FROM_GL }

    /** 上次两侧达成一致的页索引；-1 表示尚未同步过。 */
    private int synced = -1;

    public void reset() { synced = -1; }

    public int syncedIndex() { return synced; }

    private static int clamp(int idx, int pageCount) {
        if (idx < 0) return 0;
        if (idx > pageCount - 1) return pageCount - 1;
        return idx;
    }

    /**
     * 决策本轮同步动作，并推进 synced 到达成一致后的索引。
     *
     * @param glIndex     GL 侧当前页索引（CurlView.getCurrentIndex）
     * @param readerIndex 阅读器当前页索引（ReaderView.getCurrentPageIndex）
     * @param pageCount   当前章总页数（以阅读器分页为准）
     * @return 本轮动作；PUSH 时宿主应把 {@link #targetIndex} 设给 GL，
     *         PULL 时应把 {@link #targetIndex} 置给阅读器
     */
    public Action decide(int glIndex, int readerIndex, int pageCount) {
        if (pageCount <= 0) return Action.NONE;
        int g = clamp(glIndex, pageCount);
        int r = clamp(readerIndex, pageCount);
        if (g == r) {
            synced = g;
            return Action.NONE;
        }
        if (synced < 0) {
            synced = r;
            return Action.PUSH_TO_GL;
        }
        boolean glMoved = g != synced;
        boolean readerMoved = r != synced;
        if (glMoved && !readerMoved) {
            synced = g;
            return Action.PULL_FROM_GL;
        }
        // 阅读器侧动过（含两侧都动）：阅读器是进度真源，优先 PUSH
        synced = r;
        return Action.PUSH_TO_GL;
    }

    /** 本轮动作要应用到的目标索引（decide 之后即 synced）。 */
    public int targetIndex() { return synced; }
}
