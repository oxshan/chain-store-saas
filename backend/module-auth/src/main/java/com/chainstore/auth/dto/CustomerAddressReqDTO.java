package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新增 / 修改收货地址请求。 */
@Data
public class CustomerAddressReqDTO {

    @NotBlank(message = "请输入收货人")
    @Size(max = 30, message = "收货人最多 30 个字")
    private String receiverName;

    @NotBlank(message = "请输入手机号")
    @Pattern(regexp = CustomerDtoPatterns.PHONE, message = "手机号格式不正确")
    private String receiverPhone;

    @NotBlank(message = "请选择所在地区")
    @Size(max = 12, message = "省编码不正确")
    private String provinceCode;

    @NotBlank(message = "请选择所在地区")
    @Size(max = 12, message = "市编码不正确")
    private String cityCode;

    @Schema(description = "区县编码；不设区的市（东莞、中山、儋州）传 null")
    @Size(max = 12, message = "区编码不正确")
    private String districtCode;

    @NotBlank(message = "请输入详细地址")
    @Size(max = 120, message = "详细地址最多 120 个字")
    private String detail;

    @Schema(description = "是否设为默认地址；不传按 false")
    private Boolean isDefault;
}
