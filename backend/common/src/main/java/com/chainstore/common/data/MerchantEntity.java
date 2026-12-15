package com.chainstore.common.data;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;

/**
 * 商户业务表的实体基类：在 {@link BaseEntity} 之上多一个只读的 {@code merchantId}。
 *
 * <p>{@code merchant_id} 永远由多租户插件按当前商户上下文写入，实体上的值<b>不参与</b> INSERT / UPDATE
 * （即使代码里 set 了别的商户，或者把查出来的实体复制后再插入，也不会写错商户）。查询结果里会带回这个值。
 * 所有带 merchant_id 的表的实体都必须继承本类，不要自己声明 merchantId 字段（ArchUnit 强制）。
 */
public abstract class MerchantEntity extends BaseEntity {

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private Long merchantId;

    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }
}
