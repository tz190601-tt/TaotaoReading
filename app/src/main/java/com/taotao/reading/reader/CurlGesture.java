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
