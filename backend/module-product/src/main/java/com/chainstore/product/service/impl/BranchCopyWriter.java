package com.chainstore.product.service.impl;

import com.chainstore.product.api.event.LocationSku;
import com.chainstore.product.api.event.SellableSkusAdded;
import com.chainstore.product.convert.ProductJsonConvert;
import com.chainstore.product.enums.BranchField;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SyncStatus;
import com.chainstore.product.mapper.OptionMapper;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.mapper.ProductRelationMapper;
import com.chainstore.product.mapper.SkuMapper;
import com.chainstore.product.model.Option;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.ProductRelation;
import com.chainstore.product.model.Sku;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 把总部商品的当前内容合并到某个分店的副本（复制或更新），在调用方事务里执行，可重复执行（结果相同）。
 *
 * <ul>
 *   <li>不在 {@code overridden_fields} 的字段用总部值覆盖；</li>
 *   <li>总部新增的 SKU 副本补建，并通知库存模块初始化 0 库存；总部停用的 SKU 副本同步停用；</li>
 *   <li>上下架：门店没改过时跟随总部（副本为上架，能否购买由总部状态决定）；改过时保留门店的选择；</li>
 *   <li>加购项按总部镜像（门店不能改加购项）。</li>
 * </ul>
 */
@Component
class BranchCopyWriter {

    private final ProductMapper products;
    private final SkuMapper skus;
    private final OptionMapper options;
    private final ProductRelationMapper relations;
    private final SellableSkuNotifier notifier;
    private final Clock clock;

    BranchCopyWriter(ProductMapper products, SkuMapper skus, OptionMapper options, ProductRelationMapper relations,
            SellableSkuNotifier notifier, Clock clock) {
        this.products = products;
        this.skus = skus;
        this.options = options;
        this.relations = relations;
        this.notifier = notifier;
        this.clock = clock;
    }

    /** 门店改过的字段。 */
    static Set<String> overridden(ProductRelation relation) {
        return new LinkedHashSet<>(ProductJsonConvert.toStringList(relation.getOverriddenFields()));
    }

    /** 移除强制覆盖的字段：{@code *} = 全部；{@code price} 移除所有 SKU 的售价覆盖。 */
    static Set<String> withoutForced(Set<String> overridden, Collection<String> forceFields) {
        if (forceFields == null) {
            return overridden;
        }
        if (forceFields.contains("*")) {
            return new LinkedHashSet<>();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String key : overridden) {
            if (!forceFields.contains(BranchField.policyKeyOf(key))) {
                result.add(key);
            }
        }
        return result;
    }

    /**
     * 合并并更新关系为已同步。
     *
     * @param forceFields 本次清除覆盖的字段；null = 普通同步
     */
    void apply(ProductRelation relation, Product hq, Collection<String> forceFields) {
        Set<String> overridden = withoutForced(overridden(relation), forceFields);
        Product copy = relation.getBranchProductId() == 0L ? null : products.selectById(relation.getBranchProductId());
        boolean created = copy == null;
        if (created) {
            copy = new Product();
            copy.setOwnerType(OwnerType.BRANCH);
            copy.setLocationId(relation.getLocationId());
            copy.setSourceProductId(hq.getId());
        }
        copy.setCategoryId(hq.getCategoryId());
        if (created || !overridden.contains(BranchField.TITLE.key())) {
            copy.setTitle(hq.getTitle());
        }
        copy.setSubtitle(hq.getSubtitle());
        if (created || !overridden.contains(BranchField.MAIN_IMAGE.key())) {
            copy.setMainImageKey(hq.getMainImageKey());
        }
        copy.setImageKeys(hq.getImageKeys());
        if (created || !overridden.contains(BranchField.DETAIL_HTML.key())) {
            copy.setDetailHtml(hq.getDetailHtml());
        }
        copy.setFulfillmentType(hq.getFulfillmentType());
        if (created || !overridden.contains(BranchField.PRESALE.key())) {
            copy.setPresaleLeadMinutes(hq.getPresaleLeadMinutes());
        }
        copy.setSevenDayReturn(hq.getSevenDayReturn());
        copy.setFreightTemplateId(hq.getFreightTemplateId());
        if (created || !overridden.contains(BranchField.STATUS.key())) {
            copy.setStatus(ProductStatus.ON_SALE);
        }
        copy.setSort(hq.getSort());
        copy.setContentVersion(hq.getContentVersion());
        if (created) {
            products.insert(copy);
        } else {
            products.updateById(copy);
        }

        List<Sku> added = mergeSkus(hq, copy, overridden);
        mergeOptions(hq, copy);

        relation.setBranchProductId(copy.getId());
        relation.setSyncedVersion(hq.getContentVersion());
        relation.setSyncStatus(SyncStatus.SYNCED);
        relation.setOverriddenFields(ProductJsonConvert.toJson(new ArrayList<>(overridden)));
        relation.setLastSyncedAt(LocalDateTime.now(clock));
        relation.setFailReason(null);
        relations.updateById(relation);

        if (!added.isEmpty()) {
            List<LocationSku> rows = added.stream()
                    .map(s -> LocationSku.builder().locationId(relation.getLocationId()).hqSkuId(s.getSourceSkuId()).skuId(s.getId()).build())
                    .toList();
            notifier.publish(SellableSkusAdded.builder().hqProductId(hq.getId()).skus(rows).build());
        }
    }

    private List<Sku> mergeSkus(Product hq, Product copy, Set<String> overridden) {
        Map<Long, Sku> copyBySource = new HashMap<>();
        for (Sku sku : skus.selectByProductIds(List.of(copy.getId()))) {
            copyBySource.put(sku.getSourceSkuId(), sku);
        }
        List<Sku> added = new ArrayList<>();
        for (Sku source : skus.selectByProductIds(List.of(hq.getId()))) {
            Sku target = copyBySource.get(source.getId());
            boolean isNew = target == null;
            if (isNew) {
                target = new Sku();
                target.setProductId(copy.getId());
                target.setOwnerType(OwnerType.BRANCH);
                target.setLocationId(copy.getLocationId());
                target.setSourceSkuId(source.getId());
            }
            target.setSpecJson(source.getSpecJson());
            target.setSpecText(source.getSpecText());
            target.setSkuCode(source.getSkuCode());
            target.setOriginalPrice(source.getOriginalPrice());
            if (isNew || !overridden.contains(BranchField.skuPriceKey(source.getId()))) {
                target.setPrice(source.getPrice());
            }
            target.setWeightGrams(source.getWeightGrams());
            target.setStatus(source.getStatus());
            if (isNew) {
                skus.insert(target);
                added.add(target);
            } else {
                skus.updateById(target);
            }
        }
        return added;
    }

    private void mergeOptions(Product hq, Product copy) {
        Map<Long, Option> copyBySource = new HashMap<>();
        for (Option option : options.selectByProductIds(List.of(copy.getId()))) {
            copyBySource.put(option.getSourceOptionId(), option);
        }
        for (Option source : options.selectByProductIds(List.of(hq.getId()))) {
            Option target = copyBySource.remove(source.getId());
            boolean isNew = target == null;
            if (isNew) {
                target = new Option();
                target.setProductId(copy.getId());
                target.setSourceOptionId(source.getId());
            }
            target.setName(source.getName());
            target.setType(source.getType());
            target.setRequired(source.getRequired());
            target.setChoices(source.getChoices());
            if (isNew) {
                options.insert(target);
            } else {
                options.updateById(target);
            }
        }
        // 总部已删除的加购项
        for (Option stale : copyBySource.values()) {
            options.deleteById(stale.getId());
        }
    }
}
