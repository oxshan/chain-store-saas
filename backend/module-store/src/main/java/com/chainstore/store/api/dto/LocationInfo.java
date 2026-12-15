package com.chainstore.store.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 库存点（门店或仓库）的完整信息，供商品、库存、订单、C 端浏览等模块使用。
 *
 * @param id            库存点 ID（{@code store_location.id}）
 * @param type          门店 / 仓库
 * @param name          名称
 * @param code          编码，商户内唯一
 * @param pickupEnabled 是否开放到店自提；仓库固定 false
 * @param status        状态
 * @param hqWarehouse   是否共享库存模式的总部仓（每商户最多 1 个）
 * @param provinceCode  省编码（6 位），未填写时为 null
 * @param cityCode      市编码，未填写时为 null
 * @param districtCode  区编码，未填写或不设区的市为 null
 * @param address       详细地址，未填写时为 null
 * @param lat           纬度，未填写时为 null（C 端就近排序时排在最后）
 * @param lng           经度，未填写时为 null
 * @param phone         联系电话，可为 null
 * @param businessHours 营业时间，按 weekday 升序；未设置为空列表（不是 null）
 */
public record LocationInfo(
        long id,
        LocationType type,
        String name,
        String code,
        boolean pickupEnabled,
        LocationStatus status,
        boolean hqWarehouse,
        String provinceCode,
        String cityCode,
        String districtCode,
        String address,
        BigDecimal lat,
        BigDecimal lng,
        String phone,
        List<BusinessHours> businessHours) {

    public LocationInfo {
        businessHours = businessHours == null ? List.of() : List.copyOf(businessHours);
    }

    public boolean active() {
        return status == LocationStatus.ACTIVE;
    }
}
