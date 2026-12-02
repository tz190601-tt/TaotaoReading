package com.taotao.reading.reader;

/**
 * 仿真翻页的手势分发纯逻辑（v1.0.9）：横向拖动判定与卷起角选择，JVM 可测。
 *
 * <p>要求 D「任意位置滑动都有卷页效果」：手指在页面任意位置（中部、左右
 * 边缘、上下角）起拖，横向拖动即起卷。卷起角按方向取左/右边缘、按起拖点
 * 所在半区取上/下角，中部起拖与边缘起拖共用同一套几何（{@link
 * PageCurlGeometry} 本就支持任意触点 P）。点按与拖动用同一阈值区分：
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

    /**
     * 卷起角 {cx, cy}：横向按方向取左/右边缘，纵向按起拖点所在半区
     * 取下/上角（起拖点在下半 -&gt; 下角，上半 -&gt; 上角）。
     */
    public static float[] cornerFor(int dir, float downY, float w, float h) {
        float cx = dir < 0 ? w : 0f;
        float cy = downY > h / 2f ? h : 0f;
        return new float[]{cx, cy};
    }
}
