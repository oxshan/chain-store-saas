package com.chainstore.mock.map.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 测试 POI（{@code test_poi}）。 */
@Data
@TableName("test_poi")
public class TestPoi {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String type;
    private String typecode;
    /** 所在区县编码 */
    private String adcode;
    /** 详细地址，不含省市区 */
    private String address;
    private BigDecimal lng;
    private BigDecimal lat;
    private String tel;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
