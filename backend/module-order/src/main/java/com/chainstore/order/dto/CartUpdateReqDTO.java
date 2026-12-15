package com.chainstore.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class CartUpdateReqDTO extends CartStoreReqDTO {

    @Positive(message = "商品件数必须为正数")
    @Max(value = CartAddReqDTO.MAX_QTY, message = "商品件数不能超过 999")
    private Integer qty;
    private Boolean selected;

    @JsonIgnore
    @AssertTrue(message = "请填写件数或勾选状态")
    public boolean isChangePresent() {
        return qty != null || selected != null;
    }
}
