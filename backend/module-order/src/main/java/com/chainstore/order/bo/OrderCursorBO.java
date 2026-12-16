package com.chainstore.order.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端订单列表游标载荷（按店铺单 ID 倒序翻页）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderCursorBO {

    private Long id;
}
