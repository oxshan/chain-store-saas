package com.chainstore.mall.service.impl;

import com.chainstore.product.api.dto.FulfillmentType;
import java.util.ArrayList;
import java.util.List;

/** 商品履约方式标签与提前预订提示文案格式化。 */
final class FulfillmentHintFormatter {

    private FulfillmentHintFormatter() {
    }

    static List<String> fulfillmentLabels(FulfillmentType type, boolean expressEnabled, boolean pickupEnabled) {
        List<String> labels = new ArrayList<>(2);
        if (type == null) {
            return labels;
        }
        switch (type) {
            case EXPRESS_ONLY -> {
                if (expressEnabled) {
                    labels.add("仅快递");
                }
            }
            case PICKUP_ONLY -> {
                if (pickupEnabled) {
                    labels.add("仅自提");
                }
            }
            case BOTH -> {
                if (expressEnabled && pickupEnabled) {
                    labels.add("快递");
                    labels.add("自提");
                } else if (expressEnabled) {
                    labels.add("仅快递");
                } else if (pickupEnabled) {
                    labels.add("仅自提");
                }
            }
        }
        return labels;
    }

    /** 生成提前预订 / 发货提示文案；现货（0 或 null）返回 null。 */
    static String presaleHint(FulfillmentType type, Integer leadMinutes) {
        if (leadMinutes == null || leadMinutes <= 0) {
            return null;
        }
        String duration = formatDuration(leadMinutes);
        if (type == FulfillmentType.EXPRESS_ONLY) {
            return "预计 " + duration + "后发货";
        }
        if (type == FulfillmentType.PICKUP_ONLY) {
            return "需提前 " + duration + "预订（仅到店自提）";
        }
        return "需提前 " + duration + "预订";
    }

    private static String formatDuration(int minutes) {
        if (minutes % 1440 == 0) {
            return (minutes / 1440) + " 天";
        }
        if (minutes % 60 == 0) {
            return (minutes / 60) + " 小时";
        }
        if (minutes > 60) {
            int hours = minutes / 60;
            int rem = minutes % 60;
            return hours + " 小时 " + rem + " 分钟";
        }
        return minutes + " 分钟";
    }
}
