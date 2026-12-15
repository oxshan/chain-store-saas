package com.chainstore.product.service;

import com.chainstore.product.dto.FilePresignReqDTO;
import com.chainstore.product.dto.FilePresignRspDTO;
import java.util.Collection;

/** 商品图片：直传地址（Bitiful public 桶）、key 校验、查看地址。 */
public interface ProductImageService {

    /**
     * 签发直传地址，key 由后端生成并带上当前商户 ID。
     *
     * @throws com.chainstore.common.error.BizException 对象存储未启用、文件类型不支持
     */
    FilePresignRspDTO presign(FilePresignReqDTO req);

    /** 校验图片 key 都是本接口给当前商户签发的；空串忽略。 */
    void checkKeys(Collection<String> keys);

    /** 查看地址；key 为空或对象存储未启用时为 null。 */
    String urlOf(String key);
}
