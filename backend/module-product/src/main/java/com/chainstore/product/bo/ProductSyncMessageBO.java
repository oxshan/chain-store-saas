package com.chainstore.product.bo;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 商品同步消息（outbox → RocketMQ 主题 {@code product-sync}）：把某个总部商品同步到某个分店的副本。
 * 消费者读取总部商品的<b>当前</b>内容合并到副本，按 (hqProductId, locationId, version) 幂等。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSyncMessageBO {

    public static final String TOPIC = "product-sync";

    /** 本条消息的唯一键（同 sys_mq_outbox.msg_key），任务计数按它去重 */
    private String msgKey;
    private Long merchantId;
    /** 所属同步任务；可为 null（例如门店确认同步） */
    private Long taskId;
    private Long hqProductId;
    private Long locationId;
    /** 发出时总部商品的 content_version；副本已同步到不低于它的版本时视为重复 */
    private Integer version;
    /** 强制覆盖的字段（策略字段名，{@code *} = 全部）；null 表示普通同步，跳过门店改过的字段 */
    private List<String> forceFields;
}
