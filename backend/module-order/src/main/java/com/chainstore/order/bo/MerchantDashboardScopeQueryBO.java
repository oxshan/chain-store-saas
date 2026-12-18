package com.chainstore.order.bo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页订单统计查询条件。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardScopeQueryBO {

    /** 可选指定门店 / 库存点 ID（已校验归属当前商户且在当前员工可见范围内） */
    private Long requestedLocationId;

    /** 员工可见门店范围；{@code null} 表示全门店权限 */
    private Collection<Long> scopeLocationIds;

    /** 当前业务日期（Asia/Shanghai），用于自提超期实时判定 */
    private LocalDate nowDate;

    /** 当前业务时刻（Asia/Shanghai），用于自提超期实时判定 */
    private LocalTime nowTime;

    /** 今日起始时间（含，Asia/Shanghai 00:00:00） */
    private LocalDateTime startInclusive;

    /** 次日起始时间（不含，Asia/Shanghai 次日 00:00:00） */
    private LocalDateTime endExclusive;
}
