package com.chainstore.fulfillment.api.dto;

import com.chainstore.common.web.PageQuery;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 已核销记录分页查询参数。
 *
 * <p>{@code locationIds} 为 {@code null} 时查询当前商户全部门店；为空集合时直接返回空页。
 * {@code verifiedFrom} 含边界（{@code >=}），{@code verifiedTo} 不含边界（{@code <}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupRecordQueryDTO {

    private List<Long> locationIds;
    private LocalDateTime verifiedFrom;
    private LocalDateTime verifiedTo;

    @Builder.Default
    private int pageNo = 1;

    @Builder.Default
    private int pageSize = PageQuery.DEFAULT_PAGE_SIZE;
}
