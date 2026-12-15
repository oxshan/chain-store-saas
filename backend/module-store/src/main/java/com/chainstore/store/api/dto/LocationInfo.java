package com.chainstore.store.api.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 库存点（门店或仓库）的完整信息，供商品、库存、订单、C 端浏览等模块使用。
 *
 * <p>可为 null 的字段在各自注释里写明，其余字段不为 null。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LocationInfo {

    /** 库存点 ID（{@code store_location.id}） */
    private Long id;

    /** 门店 / 仓库 */
    private LocationType type;

    /** 名称 */
    private String name;

    /** 编码，商户内唯一 */
    private String code;

    /** 是否开放到店自提；仓库固定 false */
    private Boolean pickupEnabled;

    /** 状态；只有 {@link LocationStatus#ACTIVE} 能接单、能预约自提 */
    private LocationStatus status;

    /** 是否共享库存模式的总部仓（每商户最多 1 个） */
    private Boolean hqWarehouse;

    /** 省编码（6 位），未填写时为 null */
    private String provinceCode;

    /** 市编码，未填写时为 null */
    private String cityCode;

    /** 区编码，未填写或不设区的市为 null */
    private String districtCode;

    /** 详细地址，未填写时为 null */
    private String address;

    /** 纬度，未填写时为 null（C 端就近排序时排在最后） */
    private BigDecimal lat;

    /** 经度，未填写时为 null */
    private BigDecimal lng;

    /** 联系电话，可为 null */
    private String phone;

    /** 营业时间，按 weekday 升序；未设置为空列表（不是 null） */
    @Builder.Default
    private List<BusinessHours> businessHours = new ArrayList<>();
}
