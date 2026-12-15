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
}
