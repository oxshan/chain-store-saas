package com.chainstore.app.demo;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;

/** 示例表实体。商户业务表：merchant_id 由多租户插件在插入时写入、查询时过滤，代码里不赋值。 */
@TableName("sys_demo_note")
public class DemoNote extends BaseEntity {

    private Long merchantId;
    private String title;
    private DemoNoteStatus status;
    /** 金额：单位分 */
    private Long priceAmount;
    @TableLogic
    private Boolean deleted;

    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public DemoNoteStatus getStatus() {
        return status;
    }

    public void setStatus(DemoNoteStatus status) {
        this.status = status;
    }

    public Long getPriceAmount() {
        return priceAmount;
    }

    public void setPriceAmount(Long priceAmount) {
        this.priceAmount = priceAmount;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
