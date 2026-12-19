package com.chainstore.mock.wechatpay.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 模拟子商户（{@code sub_merchant}）。 */
@Data
@TableName("sub_merchant")
public class SubMerchant {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String subMchid;
    private String name;
    private LocalDateTime createdAt;
}
