package com.chainstore.order.convert;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.dto.AfterSaleCreateItemReqDTO;
import com.chainstore.order.dto.AfterSaleCreateReqDTO;
import com.chainstore.order.dto.AfterSaleCreateRspDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.util.List;
import org.junit.jupiter.api.Test;

class AfterSaleCreateConvertTest {

    @Test
    void convertsSelectionsNormalizesTextAndBuildsResponse() {
        var first = new AfterSaleCreateItemReqDTO();
        first.setItemOrderId(101L);
        first.setQuantity(2);
        var second = new AfterSaleCreateItemReqDTO();
        second.setItemOrderId(102L);
        second.setQuantity(1);

        var request = new AfterSaleCreateReqDTO();
        request.setShopOrderId(100L);
        request.setType("REFUND_ONLY");
        request.setItems(List.of(first, second));
        request.setReason("  不想要了  ");
        request.setDescription("  未发货取消  ");

        assertThat(AfterSaleCreateConvert.selections(request))
                .containsExactly(new AfterSaleSelectionBO(101L, 2), new AfterSaleSelectionBO(102L, 1));
        assertThat(AfterSaleCreateConvert.normalizeReason(request.getReason())).isEqualTo("不想要了");
        assertThat(AfterSaleCreateConvert.normalizeReason(null)).isNull();
        assertThat(AfterSaleCreateConvert.normalizeDescription(request.getDescription())).isEqualTo("未发货取消");
        assertThat(AfterSaleCreateConvert.normalizeDescription("  \t\n ")).isNull();
        assertThat(AfterSaleCreateConvert.normalizeDescription(null)).isNull();

        var app = new AfterSaleApplicationBO(200L, "AS202612190001", 99L, AfterSaleStatus.REFUNDING, 3300L, 15, true);
        AfterSaleCreateRspDTO rsp = AfterSaleCreateConvert.response(app, AfterSaleType.REFUND_ONLY,
                AfterSaleStatus.REFUNDED);
        assertThat(rsp).isEqualTo(AfterSaleCreateRspDTO.builder()
                .id(200L)
                .afterSaleNo("AS202612190001")
                .type(AfterSaleType.REFUND_ONLY)
                .status(AfterSaleStatus.REFUNDED)
                .refundAmount(3300L)
                .refundPoints(15)
                .build());
    }
}
