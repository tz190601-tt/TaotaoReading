package com.taotao.reading.source;

/**
 * 书源健康度判定（纯逻辑，v1.9.0 书源体检）。
 *
 * <p>体检对每个已启用书源做一次轻量探测（对 bookSourceUrl 发一个 GET、
 * 只取响应状态行即断开），据「是否拿到响应 + 耗时」给每个源定状态：</p>
 *
 * <ul>
 *   <li>{@link Status#OK} 正常：拿到 HTTP 响应且耗时 ≤ {@link #SLOW_THRESHOLD_MS}；</li>
 *   <li>{@link Status#SLOW} 慢：拿到响应但耗时超阈值；</li>
 *   <li>{@link Status#DEAD} 失效：连接失败/超时/DNS 失败等网络层错误，没拿到任何响应；</li>
 *   <li>{@link Status#UNKNOWN} 未体检：没有体检记录。</li>
 * </ul>
 *
 * <p>口径说明：任意 HTTP 状态码（含 403/404/5xx）都算「拿到响应」——服务器
 * 有应答就说明站点活着，状态码异常是规则/登录层面的事，不归健康度管；
 * 只有网络层拿不到响应才判失效。单源探测超时上限 6 秒（见
 * {@code SourceHealthChecker}），超 6 秒无响应与连不上同等对待，都判失效：
 * 对搜索而言 6 秒不给状态行的源等同不可用。</p>
 *
 * <p>搜索过滤口径：只跳过 {@link Status#DEAD}。慢源仍搜（慢不等于没有，
 * 结果可能正是要找的书）；未体检（UNKNOWN）不跳过——没有证据不误杀。
 * 体检结论只标记、供搜索跳过，绝不据此自动禁用书源：禁用与否留给用户
 * 在书源页既有开关里决定（一次探测失败可能是临时网络抖动）。</p>
 *
 * <p>状态以整数代码落库（sources 表 health_status 列），代码值定版后
 * 不得变更含义：0=未体检 1=正常 2=慢 3=失效；未知代码按未体检处理。</p>
 */
public final class SourceHealth {

    /** 健康状态。 */
    public enum Status { UNKNOWN, OK, SLOW, DEAD }

    /** 落库代码：未体检。 */
    public static final int CODE_UNKNOWN = 0;
    /** 落库代码：正常。 */
    public static final int CODE_OK = 1;
    /** 落库代码：慢。 */
    public static final int CODE_SLOW = 2;
    /** 落库代码：失效。 */
    public static final int CODE_DEAD = 3;

    /** 慢的阈值（毫秒）：拿到响应但耗时严格大于此值记慢，等于不算慢。 */
    public static final long SLOW_THRESHOLD_MS = 3000L;

    private SourceHealth() {
    }

    /**
     * 由一次探测结果定状态。
     *
     * @param responded 是否拿到 HTTP 响应（任意状态码）；false 表示网络层失败
     * @param elapsedMs 探测耗时（毫秒），负数按 0 处理
     */
    public static Status classify(boolean responded, long elapsedMs) {
        if (!responded) {
            return Status.DEAD;
        }
        return elapsedMs > SLOW_THRESHOLD_MS ? Status.SLOW : Status.OK;
    }

    /** 搜索时是否跳过该状态的源：只有失效跳过，其余（含未体检）都不跳。 */
    public static boolean shouldSkipForSearch(Status status) {
        return status == Status.DEAD;
    }

    /** 落库代码 → 状态；未知代码按未体检处理（不误杀）。 */
    public static Status statusFromCode(int code) {
        switch (code) {
            case CODE_OK:
                return Status.OK;
            case CODE_SLOW:
                return Status.SLOW;
            case CODE_DEAD:
                return Status.DEAD;
            default:
                return Status.UNKNOWN;
        }
    }

    /** 状态 → 落库代码。 */
    public static int codeOf(Status status) {
        if (status == null) {
            return CODE_UNKNOWN;
        }
        switch (status) {
            case OK:
                return CODE_OK;
            case SLOW:
                return CODE_SLOW;
            case DEAD:
                return CODE_DEAD;
            default:
                return CODE_UNKNOWN;
        }
    }
}
