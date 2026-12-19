package com.chainstore.mock.logistics.enums;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 模拟服务用到的物流状态（取自快递 100 的 state 取值表）。
 *
 * <p>{@code code} 是高级物流状态值，{@code basicCode} 是它所属的物流状态值：没开 resultv2 时只给后者。
 * 例：拒签的高级状态值是 14，属于退签（4）。
 */
public enum TrackState {

    COLLECTED("1", "揽收", "1", "揽收", Area.SHENZHEN, "【深圳市】您的快件已由【南山科技园营业部】揽收"),
    IN_TRANSIT("0", "在途", "0", "在途", Area.DONGGUAN, "【东莞市】快件已到达【虎门转运中心】，即将发往【上海转运中心】"),
    ARRIVED_CITY("1001", "到达派件城市", "0", "在途", Area.SHANGHAI_HUB, "【上海市】快件已到达【上海转运中心】"),
    DELIVERING("5", "派件", "5", "派件", Area.SHANGHAI_PUDONG, "【上海市】【浦东张江营业部】的快递员正在为您派件"),
    SIGNED("301", "本人签收", "3", "签收", Area.SHANGHAI_PUDONG, "【上海市】您的快件已由本人签收，感谢使用，期待再次为您服务"),
    DIFFICULT("2", "疑难", "2", "疑难", Area.SHANGHAI_PUDONG, "【上海市】快件派送异常：无法联系到收件人，将再次派送"),
    RETURNING("6", "退回", "6", "退回", Area.SHANGHAI_PUDONG, "【上海市】快件已被退回，正在返回寄件人的途中"),
    RETURN_SIGNED("4", "退签", "4", "退签", Area.SHENZHEN, "【深圳市】退回的快件已由寄件人签收"),
    REJECTED("14", "拒签", "4", "退签", Area.SHENZHEN, "【深圳市】收件人拒绝签收，快件已退回并由寄件人签收"),
    TRANSFERRED("7", "转投", "7", "转投", Area.SHANGHAI_HUB, "【上海市】快件已转交其他快递公司继续派送");

    /** 自动推进的顺序：揽收 → 在途 → 到达派件城市 → 派件 → 签收。 */
    public static final List<TrackState> AUTO_SEQUENCE = List.of(COLLECTED, IN_TRANSIT, ARRIVED_CITY, DELIVERING, SIGNED);

    private final String code;
    private final String name;
    private final String basicCode;
    private final String basicName;
    private final Area area;
    private final String defaultContext;

    TrackState(String code, String name, String basicCode, String basicName, Area area, String defaultContext) {
        this.code = code;
        this.name = name;
        this.basicCode = basicCode;
        this.basicName = basicName;
        this.area = area;
        this.defaultContext = defaultContext;
    }

    public String code() {
        return code;
    }

    public String displayName() {
        return name;
    }

    public String basicCode() {
        return basicCode;
    }

    public String basicName() {
        return basicName;
    }

    public Area area() {
        return area;
    }

    public String defaultContext() {
        return defaultContext;
    }

    /** 签收（3）和退签（4，含拒签）之后运单结束：不再推进，监控状态变为 shutdown。 */
    public boolean terminal() {
        return basicCode.equals("3") || basicCode.equals("4");
    }

    public boolean signed() {
        return basicCode.equals("3");
    }

    /** 自动推进时的下一个状态；不在自动推进序列里（疑难、退回、转投）或已到终点时为空。 */
    public Optional<TrackState> nextAuto() {
        int index = AUTO_SEQUENCE.indexOf(this);
        return index < 0 || index + 1 >= AUTO_SEQUENCE.size() ? Optional.empty() : Optional.of(AUTO_SEQUENCE.get(index + 1));
    }

    public static Optional<TrackState> ofCode(String code) {
        for (TrackState state : values()) {
            if (state.code.equals(code)) {
                return Optional.of(state);
            }
        }
        return Optional.empty();
    }

    /** 支持按高级物流状态值（如 301、6、14）或枚举名（如 SIGNED）解析。 */
    public static Optional<TrackState> parse(String state) {
        if (state == null || state.isBlank()) {
            return Optional.empty();
        }
        String text = state.trim();
        Optional<TrackState> byCode = ofCode(text);
        if (byCode.isPresent()) {
            return byCode;
        }
        try {
            return Optional.of(valueOf(text.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** 轨迹所在的行政区域（resultv2 开启时返回）。 */
    public enum Area {
        SHENZHEN("CN440305000000", "广东,深圳市,南山区", "113.930413,22.533191", "深圳市,南山区", "nan shan qu"),
        DONGGUAN("CN441900121000", "广东,东莞市,虎门镇", "113.672552,22.814835", "东莞市,虎门镇", "hu men zhen"),
        SHANGHAI_HUB("CN310118000000", "上海,上海市,青浦区", "121.124178,31.150681", "上海市,青浦区", "qing pu qu"),
        SHANGHAI_PUDONG("CN310115000000", "上海,上海市,浦东新区", "121.544379,31.221517", "上海市,浦东新区", "pu dong xin qu");

        private final String areaCode;
        private final String areaName;
        private final String center;
        private final String location;
        private final String pinyin;

        Area(String areaCode, String areaName, String center, String location, String pinyin) {
            this.areaCode = areaCode;
            this.areaName = areaName;
            this.center = center;
            this.location = location;
            this.pinyin = pinyin;
        }

        public String areaCode() {
            return areaCode;
        }

        public String areaName() {
            return areaName;
        }

        public String center() {
            return center;
        }

        public String location() {
            return location;
        }

        public String pinyin() {
            return pinyin;
        }
    }
}
