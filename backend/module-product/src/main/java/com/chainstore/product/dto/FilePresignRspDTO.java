package com.chainstore.product.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

/** 直传地址：前端用 PUT 上传，必须带相同的 Content-Type；上传成功后把 key 提交给商品接口。 */
@Data
public class FilePresignRspDTO {

    private String key;
    private String url;
    private String contentType;
    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long contentLength;
    private Integer expiresInSeconds;
    /** 上传后的查看地址 */
    private String viewUrl;
}
