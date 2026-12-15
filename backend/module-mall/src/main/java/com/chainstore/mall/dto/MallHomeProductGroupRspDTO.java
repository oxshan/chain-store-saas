package com.chainstore.mall.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端首页商品分组（已按当前门店解析出可售商品与库存）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallHomeProductGroupRspDTO {

    private String title;

    @Builder.Default
    private List<MallProductCardRspDTO> products = new ArrayList<>();
}
