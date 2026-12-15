package com.chainstore.mall.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 装修图片直传预签名响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DecorationImageUploadRspDTO {

    private String key;
    private String url;
    private String contentType;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long contentLength;

    private Integer expiresInSeconds;
}
