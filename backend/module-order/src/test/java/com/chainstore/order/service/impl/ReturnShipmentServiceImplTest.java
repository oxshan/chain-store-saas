package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateReturnShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.model.AfterSale;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReturnShipmentServiceImplTest {

    private final AfterSale sale = new AfterSale();
    private final CreateReturnShipmentCmd command = new CreateReturnShipmentCmd(10L, 11L, "sf", "123", 12L,
            List.of(new ShipmentItemCmd(13L, 2), new ShipmentItemCmd(14L, 1)));
    private final ShipmentDTO saved = ShipmentDTO.builder().id(15L).shipmentType(ShipmentType.RETURN)
            .shopOrderId(10L).afterSaleId(11L).companyCode("SF").waybillNo("123").shippedBy(12L)
            .items(List.of(new ShipmentItemDTO(16L, 15L, 14L, 1), new ShipmentItemDTO(17L, 15L, 13L, 2))).build();

    ReturnShipmentServiceImplTest() {
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setStatus(AfterSaleStatus.PENDING_RECEIVE);
        sale.setReturnCompanyCode("SF");
        sale.setReturnWaybillNo("123");
    }

    @Test
    void replaysSameParcelRegardlessOfLineOrderAndCompanyCodeCase() {
        var response = ReturnShipmentServiceImpl.replay(sale, command, saved);
        assertThat(response.getShipmentId()).isEqualTo(15L);
        assertThat(response.getStatus()).isEqualTo(AfterSaleStatus.PENDING_RECEIVE);
        assertThat(response.getCompanyCode()).isEqualTo("SF");
    }

    @Test
    void rejectsMismatchedShipmentOwnerAndItemQuantity() {
        saved.setShippedBy(23L);
        assertConflict();
        saved.setShippedBy(12L);
        saved.getItems().getFirst().setQuantity(2);
        assertConflict();
    }

    @Test
    void rejectsLostOrDuplicatedLines() {
        saved.setItems(List.of(saved.getItems().getFirst()));
        assertConflict();
        saved.setItems(List.of(saved.getItems().getFirst(), saved.getItems().getFirst()));
        assertConflict();
    }

    private void assertConflict() {
        assertThatThrownBy(() -> ReturnShipmentServiceImpl.replay(sale, command, saved))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT));
    }
}
