package com.chainstore.order.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class CartSelectionReqDTO extends CartStoreReqDTO {

    @NotNull(message = "请选择勾选状态")
    private Boolean selected;
}
