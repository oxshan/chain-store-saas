package com.chainstore.marketing.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 满减阶梯数据库 JSON 结构：[{"threshold":20000,"reduce":2000}]。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FullReductionTierBO {

    private long threshold;
    private long reduce;
}
