package com.taotao.reading.reader;

/**
 * 仿真翻页的手势分发纯逻辑（v1.0.9）：横向拖动判定与卷起角选择，JVM 可测。
 *
 * <p>要求 D「任意位置滑动都有卷页效果」：手指在页面任意位置（中部、左右
 * 边缘、上下角）起拖，横向拖动即起卷。卷起角按方向取左/右边缘、按起拖点
 * 所在半区取上/下角，中部起拖与边缘起拖共用同一套几何（{@link CurlRoll}
 * 本就支持任意触点 P）。点按与拖动用同一阈值区分：
 * 阈值内松手仍走 tap 三分区；竖向占优的滑动不触发翻页。</p>
 */
public final class CurlGesture {

    private CurlGesture() {}

    /** 是否已进入横向拖动：横向位移过阈值且横向占优。 */
    public static boolean isHorizontalDrag(float dx, float dy, float slopPx) {
        return Math.abs(dx) > slopPx && Math.abs(dx) > Math.abs(dy);
    }

    /** 是否仍算点按（阈值内松手走 tap 分区，不起卷、不滑动）。 */
    public static boolean isTap(float dx, float dy, float slopPx) {
        return Math.abs(dx) <= slopPx && Math.abs(dy) <= slopPx;
    }

    /** 拖动方向：-1 = 下一页（向左拖），+1 = 上一页（向右拖）。 */
    public static int dirForDx(float dx) {
        return dx < 0 ? -1 : 1;
    }

    /** GL 翻页提交阈值：拖满屏宽的比例即视为已决定翻页（v1.5.2）。 */
    public static final float COMMIT_RATIO = 0.25f;

    /** GL 翻页速度提交阈值（px/s）：快划达此速度按已决定翻页处理（v1.5.3）。 */
    public static final float FLING_COMMIT_PX_PER_SEC = 800f;

    /**
     * GL 卷页 UP 事件的 x 改写目标（v1.5.2 距离判据 + v1.5.3 速度判据）：
     * 上游 CurlView 在 ACTION_UP 时以「指针越过屏幕中线」判定完成翻页，
     * 用户必须拖过半屏才翻页、否则回弹。宿主网关的解法：满足任一判据
     * 时，把转发给上游的 UP 事件 x 改写到中线另一侧（向左拖→0.40w，
     * 向右拖→0.60w），由上游自己的判定完成翻页；都不满足返回 NaN，
     * UP 原样转发（保持原版回弹/越线判定）。width 非正同样返回 NaN。
     * <ul>
     *   <li>距离判据（v1.5.2）：|dx| 达到屏宽 {@link #COMMIT_RATIO}。</li>
     *   <li>速度判据（v1.5.3）：快速轻划速度高但位移短，纯距离判据会
     *       漏判回弹（tao 真机反馈「有概率翻不过去」）。|vx| 达到
     *       flingThresholdPxPerSec、|dx| 不小于 minFlingDistPx（防抖动
     *       误触）、且速度与位移同向（sign(vx)==sign(dx)、dx≠0）时，
     *       同样视为已决定翻页。</li>
     * </ul>
     */
    public static float commitRewriteX(float dx, float vx, float width,
                                       float flingThresholdPxPerSec,
                                       float minFlingDistPx) {
        if (!(width > 0)) return Float.NaN;
        if (Math.abs(dx) >= width * COMMIT_RATIO) {
            return dx < 0 ? width * 0.40f : width * 0.60f;
        }
        if (dx != 0f
                && Math.abs(vx) >= flingThresholdPxPerSec
                && Math.abs(dx) >= minFlingDistPx
                && Math.signum(vx) == Math.signum(dx)) {
            return dx < 0 ? width * 0.40f : width * 0.60f;
        }
        return Float.NaN;
    }

    /**
     * 未进入拖动态的快速轻划判定（v1.5.3）：极快划动可能在横移攒够拖动
     * 判定阈值前就抬手，网关既没转发给上游、又不算点按，原先直接吞掉，
     * 是「快划翻不过去」的第二条路径。满足速度阈值、最小横向位移且
     * 横向主导（|dx|&gt;|dy|）时，网关按划动方向合成一次划页翻页。
     */
    public static boolean isFlingTurn(float dx, float dy, float vx, float minFlingDistPx) {
        return Math.abs(vx) >= FLING_COMMIT_PX_PER_SEC
                && Math.abs(dx) >= minFlingDistPx
                && Math.abs(dx) > Math.abs(dy);
    }

    /** 角部起拖判定带：起拖点距上/下边缘的距离（页高比例）。 */
    public static final float CORNER_BAND_RATIO = 0.16f;
    /**
     * 角部斜向修正的最小横向分量：角部起拖时 C-&gt;P 方向的 |nx| 不低于
     * 此值（约 63° 以内），保证折线斜向、卷轴锚在角部（v1.1.4）。
     */
    public static final float MIN_OBLIQUE_X = 0.45f;

    /** 起拖点是否落在角部带（上/下边缘 CORNER_BAND_RATIO 以内）。 */
    public static boolean isCornerAnchorBand(float downY, float h) {
        if (!(h > 0)) return false;
        float band = h * CORNER_BAND_RATIO;
        return downY <= band || downY >= h - band;
    }

    /**
     * 角部起拖的触点斜向修正（v1.1.4）：从底部/顶部角区起拖又近乎竖直
     * 上/下拖时，C-&gt;P 方向近竖直、折线近水平，整片材料退化成一块
     * 整页宽的平板（图3 实测）。修正把触点绕卷起角 C 旋转（保持 |P-C|
     * 不变，即拖动深度与进度手感不变），使方向横向分量不低于
     * MIN_OBLIQUE_X，折线恢复斜向、垂落段收束在角部一侧。非角部起拖
     * 或方向本身已够斜时原样返回。结果写 out[0..1]（零分配）。
     */
    public static void effectiveTouch(boolean cornerAnchored, float cx, float cy,
                                      float fx, float fy, float w, float h, float[] out) {
        out[0] = fx;
        out[1] = fy;
        if (!cornerAnchored) return;
        float vx = fx - cx, vy = fy - cy;
        float len = (float) Math.hypot(vx, vy);
        if (!(len > 1f)) return;
        if (Math.abs(vx) / len >= MIN_OBLIQUE_X) return;
        float sx = vx < 0 ? -1f : vx > 0 ? 1f : (cx > w / 2f ? -1f : 1f);
        float sy = vy < 0 ? -1f : vy > 0 ? 1f : (cy > h / 2f ? -1f : 1f);
        float ny = (float) Math.sqrt(1f - MIN_OBLIQUE_X * MIN_OBLIQUE_X);
        out[0] = cx + sx * MIN_OBLIQUE_X * len;
        out[1] = cy + sy * ny * len;
    }

    /**
     * 卷轴锚点 {cx, cy}：横向取拖向对侧边缘，纵向跟随起拖位置，并随触点
     * 偏离中线程度给出不超过页高 1.8% 的轻微收束。抓页角时折痕略有倾斜，
     * 抓页中段时仍是竖直的；不会出现固定角偏置放大到整屏的大斜角。
     */
    public static float[] cornerFor(int dir, float downY, float w, float h) {
        float cx = dir < 0 ? w : 0f;
        float middle = h / 2f;
        float away = Math.abs(downY - middle);
        float twist = Math.min(h * 0.018f, away * 0.04f);
        float cy = downY + (downY < middle ? -twist : downY > middle ? twist : 0f);
        if (cy < 0f) cy = 0f;
        if (cy > h) cy = h;
        return new float[]{cx, cy};
    }
}
