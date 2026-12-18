package com.chainstore.order.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页——今日概况指标汇总。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardTodayRspDTO {

    @Schema(description = "今日实付金额（分）：按 Asia/Shanghai 当日 [00:00:00, 次日 00:00:00) pay_time 统计所有支付成功 SHOP 单（status IN PAID/SHIPPED/RECEIVED/COMPLETED/CLOSED，不含未支付 CREATED/CANCELED）的 pay_amount 之和")
    private long paidAmount;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "今日已支付 SHOP 单数：按 Asia/Shanghai 当日 pay_time 统计所有支付成功 SHOP 单（status IN PAID/SHIPPED/RECEIVED/COMPLETED/CLOSED，不含未支付 CREATED/CANCELED）")
    private long orderCount;

    @Schema(description = "今日客单价（分）：orderCount == 0 时为 0，否则为 paidAmount / orderCount（整除）")
    private long avgOrderAmount;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    @Schema(description = "今日新增会员数（商户级，不按门店过滤；按 mbr_member.joined_at 落在 Asia/Shanghai 当日统计，与会员列表 joinedFrom/joinedTo 口径一致）")
    private long newMemberCount;
}
