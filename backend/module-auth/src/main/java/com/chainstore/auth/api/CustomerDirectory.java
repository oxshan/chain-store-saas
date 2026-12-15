package com.chainstore.auth.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 顾客（平台级账号）的只读查询，给需要展示或按手机号筛选顾客的模块用（例如会员列表）。
 * 只返回脱敏手机号，完整手机号不出账号模块。
 */
public interface CustomerDirectory {

    /** 按手机号后四位最多匹配这么多顾客（全平台范围的后缀匹配）。 */
    int MAX_SUFFIX_MATCHES = 1000;

    /** 完整手机号对应的顾客 ID；没有时为空列表。 */
    List<Long> findIdsByPhone(String phone);

    /** 手机号后四位匹配的顾客 ID，最多 {@link #MAX_SUFFIX_MATCHES} 个。 */
    List<Long> findIdsByPhoneSuffix(String last4);

    /** 按 ID 批量取顾客概要；不存在的 ID 不出现在结果里。 */
    Map<Long, CustomerBrief> findBriefs(Collection<Long> customerIds);

    /**
     * @param id          顾客 ID
     * @param maskedPhone 脱敏手机号，例如 {@code 138****8000}
     * @param nickname    昵称，可为 null
     */
    record CustomerBrief(long id, String maskedPhone, String nickname) {
    }
}
