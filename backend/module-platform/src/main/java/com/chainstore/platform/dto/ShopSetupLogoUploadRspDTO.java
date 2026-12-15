package com.chainstore.platform.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 店铺 Logo 预签名上传地址响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupLogoUploadRspDTO {

    private String key;
    private String url;
    private String contentType;
    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long contentLength;
    private Integer expiresInSeconds;
    private String viewUrl;
}
