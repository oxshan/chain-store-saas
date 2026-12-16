package com.chainstore.auth.api;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 顾客（平台级账号）的只读查询。顾客账号的手机号只返回脱敏值。
 */
public interface CustomerApi {

    /** 完整手机号对应的顾客 ID；没有时为空列表。 */
    List<Long> findIdsByPhone(String phone);

    /** 按 ID 批量取顾客概要；不存在的 ID 不出现在结果里。 */
    Map<Long, CustomerBriefDTO> findBriefs(Collection<Long> customerIds);

    /**
     * 查询下单用的本人收货地址快照。地址随顾客跨商户共享，收货电话仅供履约使用。
     *
     * @param customerId 当前已认证顾客的 ID，必须由调用方从登录身份取得
     * @param addressId 顾客选中的地址 ID
     * @return 地址不存在、已删除、非本人所有、账号失效或区划无效时均为空
     */
    Optional<CustomerAddressSnapshotDTO> findAddressSnapshot(long customerId, long addressId);

    /**
     * 查询顾客的明文手机号，<b>仅限服务端履约/短信通知发送使用</b>。
     *
     * <p>严禁将返回值透出到任意接口响应体或写入明文日志；页面展示场景一律使用 {@link #findBriefs} 返回的脱敏手机号。
     *
     * @param customerId 顾客 ID
     * @return 顾客未删除且手机号非空时返回明文手机号，否则为空
     */
    Optional<String> findNotificationPhone(long customerId);
}
