package com.chainstore.mock.map.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import lombok.Data;

/** 省市区中心点（{@code region_center}），只由迁移脚本写入。 */
@Data
@TableName("region_center")
public class RegionCenter {

    public static final int LEVEL_PROVINCE = 1;
    public static final int LEVEL_CITY = 2;
    public static final int LEVEL_DISTRICT = 3;

    @TableId(type = IdType.INPUT)
    private String adcode;
    private String parentAdcode;
    private String name;
    private Integer level;
    private String pinyin;
    private BigDecimal lng;
    private BigDecimal lat;
    /** 数据集里没有该区划坐标、用的是上级中心点 */
    private Boolean approximate;
}
