package com.chainstore.order.convert;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.order.dto.AfterSaleApproveReqDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.AfterSale;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class AfterSaleApproveConvertTest {
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void buildsApproveAuditLogWithStrippedReturnAddress() {
        AfterSale sale = new AfterSale();
        sale.setId(101L);
        sale.setShopOrderId(202L);
        sale.setStatus(AfterSaleStatus.PENDING_REVIEW);
        LocalDateTime now = LocalDateTime.of(2026, 12, 18, 12, 0, 0);
        String address = "址".repeat(255);

        var log = AfterSaleApproveConvert.log(sale, address, 303L, 404L, now);

        assertThat(log.getId()).isEqualTo(303L);
        assertThat(log.getOrderId()).isEqualTo(202L);
        assertThat(log.getLevel()).isEqualTo(OrderLevel.SHOP);
        assertThat(log.getOperateType()).isEqualTo("APPROVE");
        assertThat(log.getOperatorType()).isEqualTo("STAFF");
        assertThat(log.getOperatorId()).isEqualTo(404L);
        assertThat(log.getFromContent()).isEqualTo("{\"afterSaleId\":\"101\",\"status\":\"PENDING_REVIEW\"}");
        assertThat(log.getToContent()).isEqualTo("{\"afterSaleId\":\"101\",\"status\":\"PENDING_RETURN\"}");
        assertThat(log.getRemark()).isEqualTo(address);
        assertThat(log.getCreatedAt()).isEqualTo(now);
        assertThat(log.getCreatedBy()).isEqualTo(404L);
    }

    @Test
    void validatesReturnAddressBoundaries() {
        AfterSaleApproveReqDTO valid = new AfterSaleApproveReqDTO();
        valid.setReturnAddress("址".repeat(255));
        assertThat(VALIDATOR.validate(valid)).isEmpty();

        for (String invalid : new String[] {null, "", "   ", "址".repeat(256)}) {
            AfterSaleApproveReqDTO dto = new AfterSaleApproveReqDTO();
            dto.setReturnAddress(invalid);
            assertThat(VALIDATOR.validate(dto)).as("returnAddress=" + invalid).isNotEmpty();
        }
    }
}
