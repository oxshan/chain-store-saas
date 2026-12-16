package com.chainstore.fulfillment.api;

/**
 * 快递 100 的物流状态值（state 取值表）。
 *
 * <p>状态分两级：物流状态值（大类，如 {@code 3} 签收）和高级物流状态值（细分，如 {@code 301} 本人签收）。
 * 高级状态值大多是「大类 + 两位序号」，例外有：{@code 1001}–{@code 1003} 属于在途（0），{@code 14} 拒签属于退签（4）。
 */
public final class TrackStates {

    /** 在途 */
    public static final String IN_TRANSIT = "0";
    /** 揽收 */
    public static final String COLLECTED = "1";
    /** 疑难 */
    public static final String DIFFICULT = "2";
    /** 签收 */
    public static final String SIGNED = "3";
    /** 退签（寄件人已签收退回的快件） */
    public static final String RETURN_SIGNED = "4";
    /** 派件 */
    public static final String DELIVERING = "5";
    /** 退回（正在返回寄件人的途中） */
    public static final String RETURNING = "6";
    /** 转投 */
    public static final String TRANSFERRED = "7";
    /** 清关 */
    public static final String CUSTOMS = "8";
    /** 拒签：高级物流状态值，属于退签（4） */
    public static final String REJECTED = "14";

    private TrackStates() {
    }

    /**
     * 高级物流状态值所属的物流状态值（大类）。已经是大类的原样返回；不认识的也原样返回；null 返回 null。
     */
    public static String basicOf(String state) {
        if (state == null) {
            return null;
        }
        String code = state.trim();
        return switch (code) {
            case "1001", "1002", "1003" -> IN_TRANSIT;
            case "101", "102", "103" -> COLLECTED;
            case "201", "202", "203", "204", "205", "206", "207", "208", "209", "210" -> DIFFICULT;
            case "301", "302", "303", "304" -> SIGNED;
            case "401", REJECTED -> RETURN_SIGNED;
            case "501" -> DELIVERING;
            default -> code;
        };
    }

    /** 是否已签收（基础大类为 {@link #SIGNED}）。 */
    public static boolean isSigned(String state) {
        return SIGNED.equals(basicOf(state));
    }

    /** 是否异常状态（退签 / 拒签 4、退回 6）。 */
    public static boolean isAbnormal(String state) {
        String basic = basicOf(state);
        return RETURN_SIGNED.equals(basic) || RETURNING.equals(basic);
    }

    /** 状态码对应的默认中文名称（物流服务未提供状态名时兜底）。 */
    public static String defaultNameOf(String state) {
        if (state == null) {
            return null;
        }
        String code = state.trim();
        return switch (code) {
            case IN_TRANSIT -> "在途";
            case "1001" -> "到达派件城市";
            case "1002" -> "干线";
            case "1003" -> "转递";
            case COLLECTED -> "揽收";
            case "101" -> "已下单";
            case "102" -> "待揽收";
            case "103" -> "已揽收";
            case DIFFICULT, "201", "202", "203", "204", "205", "206", "207", "208", "209", "210" -> "疑难";
            case SIGNED -> "签收";
            case "301" -> "本人签收";
            case "302" -> "派件异常后签收";
            case "303" -> "代签";
            case "304" -> "投柜或站签收";
            case RETURN_SIGNED -> "退签";
            case "401" -> "已销单";
            case REJECTED -> "拒签";
            case DELIVERING -> "派件";
            case "501" -> "投柜或驿站";
            case RETURNING -> "退回";
            case TRANSFERRED -> "转投";
            case CUSTOMS -> "清关";
            default -> null;
        };
    }
}
