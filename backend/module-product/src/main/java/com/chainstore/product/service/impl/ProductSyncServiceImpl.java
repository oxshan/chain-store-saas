package com.chainstore.product.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.bo.ProductSyncMessageBO;
import com.chainstore.product.bo.RelationCountBO;
import com.chainstore.product.convert.ProductJsonConvert;
import com.chainstore.product.dto.DistributeTargetRspDTO;
import com.chainstore.product.dto.HqProductDistributeReqDTO;
import com.chainstore.product.dto.SyncTaskIdRspDTO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.SyncStatus;
import com.chainstore.product.enums.SyncTaskStatus;
import com.chainstore.product.enums.SyncTaskType;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.mapper.ProductRelationMapper;
import com.chainstore.product.mapper.SyncTaskMapper;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.ProductRelation;
import com.chainstore.product.model.SyncTask;
import com.chainstore.product.service.ProductSyncService;
import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.ProductSyncMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductSyncServiceImpl implements ProductSyncService {

    /** 任务计数去重：同一条消息（重复投递）只计一次 */
    private static final String COUNTED_KEY = "prd:sync:counted:";
    private static final Duration COUNTED_TTL = Duration.ofDays(7);

    private final ProductMapper products;
    private final ProductRelationMapper relations;
    private final SyncTaskMapper tasks;
    private final BranchCopyWriter writer;
    private final BranchDirectory branches;
    private final InventoryModeResolver modes;
    private final SyncPolicyLookup policy;
    private final MqOutbox outbox;
    private final SnowflakeIdGenerator ids;
    private final StringRedisTemplate redis;
    private final Clock clock;

    public ProductSyncServiceImpl(ProductMapper products, ProductRelationMapper relations, SyncTaskMapper tasks,
            BranchCopyWriter writer, BranchDirectory branches, InventoryModeResolver modes, SyncPolicyLookup policy,
            MqOutbox outbox, SnowflakeIdGenerator ids, StringRedisTemplate redis, Clock clock) {
        this.products = products;
        this.relations = relations;
        this.tasks = tasks;
        this.writer = writer;
        this.branches = branches;
        this.modes = modes;
        this.policy = policy;
        this.outbox = outbox;
        this.ids = ids;
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public List<DistributeTargetRspDTO> targets() {
        requireChainCopyMode();
        Map<Long, Integer> counts = new HashMap<>();
        for (RelationCountBO row : relations.countByLocation()) {
            counts.put(row.getGroupId(), row.getTotal());
        }
        List<DistributeTargetRspDTO> result = new ArrayList<>();
        for (BranchInfo branch : branches.activeBranchList()) {
            DistributeTargetRspDTO dto = new DistributeTargetRspDTO();
            dto.setLocationId(branch.getBranchId());
            dto.setName(branch.getName());
            dto.setCode(branch.getCode());
            dto.setProductSyncMode(branch.getProductSyncMode());
            dto.setDistributedCount(counts.getOrDefault(branch.getBranchId(), 0));
            result.add(dto);
        }
        return result;
    }

    @Override
    @Transactional
    public SyncTaskIdRspDTO distribute(HqProductDistributeReqDTO req) {
        requireChainCopyMode();
        List<Long> hqIds = List.copyOf(new LinkedHashSet<>(req.getHqProductIds()));
        List<Long> locationIds = List.copyOf(new LinkedHashSet<>(req.getLocationIds()));
        List<Product> hqProducts = requireHqProducts(hqIds);
        Map<Long, BranchInfo> active = branches.activeBranches();
        for (Long locationId : locationIds) {
            if (!active.containsKey(locationId)) {
                throw new BizException(ProductErrorCode.BRANCH_NOT_FOUND);
            }
        }
        return new SyncTaskIdRspDTO(distribute(hqProducts, locationIds, operatorId()));
    }

    /** 下发：已同步到当前版本的组合直接计为成功，其余写 outbox。 */
    private long distribute(List<Product> hqProducts, List<Long> locationIds, Long operatorId) {
        SyncTask task = newTask(SyncTaskType.DISTRIBUTE, hqProducts.stream().map(Product::getId).toList(), locationIds,
                hqProducts.size() * locationIds.size(), operatorId);
        Map<String, ProductRelation> existing = new HashMap<>();
        for (ProductRelation r : relations.selectByHqAndLocations(idsOf(hqProducts), locationIds)) {
            existing.put(r.getHqProductId() + ":" + r.getLocationId(), r);
        }
        int done = 0;
        for (Product hq : hqProducts) {
            for (Long locationId : locationIds) {
                ProductRelation r = existing.get(hq.getId() + ":" + locationId);
                if (r != null && r.getSyncStatus() == SyncStatus.SYNCED && r.getSyncedVersion() >= hq.getContentVersion()) {
                    done++;
                } else {
                    enqueue(task.getId(), hq, locationId, r, null);
                }
            }
        }
        if (done > 0) {
            tasks.addResult(task.getId(), done, 0, LocalDateTime.now(clock));
        }
        return task.getId();
    }

    @Override
    public Long onHqCreated(long hqProductId) {
        if (!modes.copyMode() || !(modes.singleStore() || policy.autoDistributeNew())) {
            return null;
        }
        List<Long> locationIds = List.copyOf(branches.activeBranches().keySet());
        if (locationIds.isEmpty()) {
            return null;
        }
        return distribute(requireHqProducts(List.of(hqProductId)), locationIds, operatorId());
    }

    @Override
    public Long onHqSaved(long hqProductId, boolean force) {
        if (!modes.copyMode()) {
            return null;
        }
        List<ProductRelation> rels = relations.selectByHqProductIds(List.of(hqProductId));
        if (rels.isEmpty()) {
            return null;
        }
        Product hq = requireHqProducts(List.of(hqProductId)).get(0);
        Map<Long, BranchInfo> active = branches.activeBranches();
        List<ProductRelation> auto = new ArrayList<>();
        List<Long> manual = new ArrayList<>();
        for (ProductRelation r : rels) {
            BranchInfo branch = active.get(r.getLocationId());
            if (branch == null) {
                continue;
            }
            if (force || branch.getProductSyncMode() != ProductSyncMode.MANUAL) {
                auto.add(r);
            } else {
                manual.add(r.getId());
            }
        }
        if (!manual.isEmpty()) {
            relations.markPending(manual);
        }
        if (auto.isEmpty()) {
            return null;
        }
        SyncTask task = newTask(force ? SyncTaskType.FORCE_OVERWRITE : SyncTaskType.UPDATE, List.of(hqProductId),
                auto.stream().map(ProductRelation::getLocationId).toList(), auto.size(), operatorId());
        for (ProductRelation r : auto) {
            enqueue(task.getId(), hq, r.getLocationId(), r, force ? List.of("*") : null);
        }
        return task.getId();
    }

    @Override
    public Long restoreFields(Collection<String> fields) {
        if (fields.isEmpty() || !modes.copyMode()) {
            return null;
        }
        Set<String> forced = new LinkedHashSet<>(fields);
        List<ProductRelation> affected = new ArrayList<>();
        for (ProductRelation r : relations.selectOverridden()) {
            if (BranchCopyWriter.withoutForced(BranchCopyWriter.overridden(r), forced).size()
                    != BranchCopyWriter.overridden(r).size()) {
                affected.add(r);
            }
        }
        if (affected.isEmpty()) {
            return null;
        }
        Map<Long, Product> hqById = new HashMap<>();
        for (Product p : products.selectByIds(affected.stream().map(ProductRelation::getHqProductId).distinct().toList())) {
            hqById.put(p.getId(), p);
        }
        affected.removeIf(r -> !hqById.containsKey(r.getHqProductId()));
        if (affected.isEmpty()) {
            return null;
        }
        SyncTask task = newTask(SyncTaskType.FORCE_OVERWRITE,
                affected.stream().map(ProductRelation::getHqProductId).distinct().toList(),
                affected.stream().map(ProductRelation::getLocationId).distinct().toList(), affected.size(), operatorId());
        for (ProductRelation r : affected) {
            enqueue(task.getId(), hqById.get(r.getHqProductId()), r.getLocationId(), r, List.copyOf(forced));
        }
        return task.getId();
    }

    @Override
    @Transactional
    public void process(ProductSyncMessageBO message) {
        ProductRelation relation = relations.selectByHqAndLocationForUpdate(message.getHqProductId(), message.getLocationId());
        if (relation == null) {
            count(message, true);
            return;
        }
        if (isDuplicate(relation, message)) {
            count(message, true);
            return;
        }
        Product hq = products.selectById(message.getHqProductId());
        if (hq == null || hq.getOwnerType() != OwnerType.HQ) {
            throw new BizException(ProductErrorCode.PRODUCT_NOT_FOUND);
        }
        writer.apply(relation, hq, message.getForceFields());
        count(message, true);
    }

    /**
     * 按 (hq_product_id, location_id, content_version) 去重：副本已同步到不低于消息里的版本，且没有需要强制清除的覆盖字段。
     */
    private static boolean isDuplicate(ProductRelation relation, ProductSyncMessageBO message) {
        if (relation.getSyncStatus() != SyncStatus.SYNCED || relation.getSyncedVersion() < message.getVersion()) {
            return false;
        }
        Set<String> overridden = BranchCopyWriter.overridden(relation);
        return BranchCopyWriter.withoutForced(overridden, message.getForceFields()).size() == overridden.size();
    }

    @Override
    @Transactional
    public void markFailed(ProductSyncMessageBO message, String reason) {
        ProductRelation relation = relations.selectByHqAndLocationForUpdate(message.getHqProductId(), message.getLocationId());
        if (relation != null && !isDuplicate(relation, message)) {
            relation.setSyncStatus(SyncStatus.FAILED);
            relation.setFailReason(truncate(reason));
            relations.updateById(relation);
        }
        count(message, false);
    }

    @Override
    @Transactional
    public void syncNow(long hqProductId, long locationId, Collection<String> forceFields) {
        ProductRelation relation = relations.selectByHqAndLocationForUpdate(hqProductId, locationId);
        Product hq = products.selectById(hqProductId);
        if (relation == null || hq == null) {
            throw new BizException(ProductErrorCode.BRANCH_PRODUCT_NOT_FOUND);
        }
        writer.apply(relation, hq, forceFields);
    }

    @Override
    @Transactional
    public SyncTaskIdRspDTO retry(long taskId) {
        SyncTask task = tasks.selectById(taskId);
        if (task == null) {
            throw new BizException(ProductErrorCode.SYNC_TASK_NOT_FOUND);
        }
        List<Long> hqIds = ProductJsonConvert.toStringList(task.getHqProductIds()).stream().map(Long::valueOf).toList();
        List<Long> locationIds = ProductJsonConvert.toStringList(task.getLocationIds()).stream().map(Long::valueOf).toList();
        List<ProductRelation> failed = hqIds.isEmpty() || locationIds.isEmpty() ? List.of()
                : relations.selectByHqAndLocations(hqIds, locationIds).stream()
                        .filter(r -> r.getSyncStatus() == SyncStatus.FAILED).toList();
        if (failed.isEmpty()) {
            return new SyncTaskIdRspDTO(taskId);
        }
        Map<Long, Product> hqById = new HashMap<>();
        for (Product p : products.selectByIds(failed.stream().map(ProductRelation::getHqProductId).distinct().toList())) {
            hqById.put(p.getId(), p);
        }
        // 失败数退回去，重新投递后由消费者重新计数
        tasks.addResult(taskId, 0, -Math.min(failed.size(), task.getFailed()), LocalDateTime.now(clock));
        List<String> force = task.getTaskType() == SyncTaskType.FORCE_OVERWRITE ? List.of("*") : null;
        for (ProductRelation r : failed) {
            Product hq = hqById.get(r.getHqProductId());
            if (hq != null) {
                enqueue(taskId, hq, r.getLocationId(), r, force);
            }
        }
        return new SyncTaskIdRspDTO(taskId);
    }

    private void count(ProductSyncMessageBO message, boolean success) {
        if (message.getTaskId() == null) {
            return;
        }
        Boolean first = redis.opsForValue().setIfAbsent(COUNTED_KEY + message.getMsgKey(), "1", COUNTED_TTL);
        if (Boolean.TRUE.equals(first)) {
            tasks.addResult(message.getTaskId(), success ? 1 : 0, success ? 0 : 1, LocalDateTime.now(clock));
        }
    }

    /** 关系标为待同步（没有时新建）并写 outbox。 */
    private void enqueue(Long taskId, Product hq, long locationId, ProductRelation relation, List<String> forceFields) {
        if (relation == null) {
            relation = new ProductRelation();
            relation.setHqProductId(hq.getId());
            relation.setLocationId(locationId);
            relation.setBranchProductId(0L);
            relation.setSyncedVersion(0);
            relation.setSyncStatus(SyncStatus.PENDING);
            relation.setOverriddenFields("[]");
            try {
                relations.insert(relation);
            } catch (DuplicateKeyException e) {
                // 并发下发同一组合：另一边已经建好关系，照常投递，消费者幂等
            }
        } else if (relation.getSyncStatus() != SyncStatus.PENDING) {
            relations.markPending(List.of(relation.getId()));
        }
        String msgKey = "ps:" + ids.nextId() + ":" + hq.getId() + ":" + locationId;
        outbox.publish(ProductSyncMessageBO.TOPIC, null, msgKey, ProductSyncMessageBO.builder()
                .msgKey(msgKey)
                .merchantId(MerchantContext.require())
                .taskId(taskId)
                .hqProductId(hq.getId())
                .locationId(locationId)
                .version(hq.getContentVersion())
                .forceFields(forceFields)
                .build());
    }

    private SyncTask newTask(SyncTaskType type, List<Long> hqIds, List<Long> locationIds, int total, Long operatorId) {
        SyncTask task = new SyncTask();
        task.setTaskType(type);
        task.setHqProductIds(ProductJsonConvert.toJson(hqIds.stream().map(String::valueOf).toList()));
        task.setLocationIds(ProductJsonConvert.toJson(locationIds.stream().map(String::valueOf).toList()));
        task.setStatus(total == 0 ? SyncTaskStatus.SUCCESS : SyncTaskStatus.RUNNING);
        task.setTotal(total);
        task.setSuccess(0);
        task.setFailed(0);
        task.setOperatorId(operatorId);
        task.setFinishedAt(total == 0 ? LocalDateTime.now(clock) : null);
        tasks.insert(task);
        return task;
    }

    private List<Product> requireHqProducts(List<Long> hqIds) {
        Map<Long, Product> byId = new HashMap<>();
        for (Product p : products.selectByIds(hqIds)) {
            if (p.getOwnerType() == OwnerType.HQ) {
                byId.put(p.getId(), p);
            }
        }
        List<Product> result = new ArrayList<>();
        for (Long id : hqIds) {
            Product p = byId.get(id);
            if (p == null) {
                throw new BizException(ProductErrorCode.PRODUCT_NOT_FOUND);
            }
            result.add(p);
        }
        return result;
    }

    private static List<Long> idsOf(List<Product> list) {
        return list.stream().map(Product::getId).toList();
    }

    private void requireChainCopyMode() {
        if (!modes.chainCopyMode()) {
            throw new BizException(ProductErrorCode.SYNC_NOT_SUPPORTED);
        }
    }

    private static Long operatorId() {
        return LoginUser.current().map(LoginUser::userId).orElse(null);
    }

    private static String truncate(String reason) {
        String text = reason == null || reason.isBlank() ? "同步失败" : reason;
        return text.length() > 255 ? text.substring(0, 255) : text;
    }
}
