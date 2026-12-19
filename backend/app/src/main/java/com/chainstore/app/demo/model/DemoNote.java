package com.chainstore.app.demo.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.app.demo.enums.DemoNoteStatus;
import com.chainstore.common.data.MerchantEntity;

/** 示例表实体。商户业务表继承 MerchantEntity：merchant_id 由多租户插件在插入时写入、查询时过滤。 */
@TableName("sys_demo_note")
public class DemoNote extends MerchantEntity {

    private String title;
    private DemoNoteStatus status;
    /** 金额：单位分 */
    private Long priceAmount;
    @TableLogic
    private Boolean deleted;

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
