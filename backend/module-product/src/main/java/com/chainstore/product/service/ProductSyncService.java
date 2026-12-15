package com.chainstore.product.service;

import com.chainstore.product.bo.ProductSyncMessageBO;
import com.chainstore.product.dto.DistributeTargetRspDTO;
import com.chainstore.product.dto.HqProductDistributeReqDTO;
import com.chainstore.product.dto.SyncTaskIdRspDTO;
import java.util.Collection;
import java.util.List;

/**
 * 复制模式的下发与同步（data-model M3「同步规则」）：总部改动 → 写 outbox → RocketMQ → 消费者逐个副本合并。
 * 共享库存模式不生成副本，这里的入口都直接返回。
 */
public interface ProductSyncService {

    /** 可以接收下发的分店（带已下发商品数）。 */
    List<DistributeTargetRspDTO> targets();

    /** 下发总部商品到分店，返回同步任务。仅连锁 + 独立库存。 */
    SyncTaskIdRspDTO distribute(HqProductDistributeReqDTO req);

    /** 新建总部商品后：单店商户或开启了自动下发时下发到全部分店。在保存商品的事务里调用。返回任务 ID，没有时为 null。 */
    Long onHqCreated(long hqProductId);

    /**
     * 总部商品内容保存后：AUTO 同步的分店生成更新任务；MANUAL 的只标为待同步（门店确认后同步）。
     * {@code force} 时清空门店改过的字段，所有分店都同步。在保存商品的事务里调用。返回任务 ID，没有时为 null。
     */
    Long onHqSaved(long hqProductId, boolean force);

    /** 收紧策略后把门店改过的这些字段恢复为总部值，返回强制覆盖任务 ID；没有需要恢复的为 null。 */
    Long restoreFields(Collection<String> fields);

    /** 消费一条同步消息：幂等地把总部商品的当前内容合并到副本。失败抛异常（事务回滚，消息重投）。 */
    void process(ProductSyncMessageBO message);

    /** 重试次数用完：把这个副本记为同步失败并计入任务。 */
    void markFailed(ProductSyncMessageBO message, String reason);

    /** 立即同步一个副本（门店「恢复跟随总部」用），{@code forceFields} 为要清除覆盖的字段（null = 不清除）。 */
    void syncNow(long hqProductId, long locationId, Collection<String> forceFields);

    /** 重试任务里失败的副本。 */
    SyncTaskIdRspDTO retry(long taskId);
}
