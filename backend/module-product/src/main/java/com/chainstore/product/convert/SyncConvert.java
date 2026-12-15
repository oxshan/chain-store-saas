package com.chainstore.product.convert;

import com.chainstore.product.dto.BranchProductListRspDTO;
import com.chainstore.product.dto.BranchProductRspDTO;
import com.chainstore.product.dto.BranchProductSkuRspDTO;
import com.chainstore.product.dto.SyncTaskRspDTO;
import com.chainstore.product.enums.BranchField;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.ProductRelation;
import com.chainstore.product.model.Sku;
import com.chainstore.product.model.SyncTask;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 同步任务、门店商品的转换。 */
public final class SyncConvert {

    private SyncConvert() {
    }

    public static void fillTask(SyncTaskRspDTO dto, SyncTask task, List<String> titles) {
        dto.setId(task.getId());
        dto.setTaskType(task.getTaskType());
        dto.setStatus(task.getStatus());
        dto.setTotal(task.getTotal());
        dto.setSuccess(task.getSuccess());
        dto.setFailed(task.getFailed());
        dto.setProductTitles(titles);
        dto.setProductCount(ProductJsonConvert.toStringList(task.getHqProductIds()).size());
        dto.setLocationCount(ProductJsonConvert.toStringList(task.getLocationIds()).size());
        dto.setOperatorId(task.getOperatorId());
        dto.setCreatedAt(task.getCreatedAt());
        dto.setFinishedAt(task.getFinishedAt());
    }

    public static List<Long> idList(String json) {
        return ProductJsonConvert.toStringList(json).stream().map(Long::valueOf).toList();
    }

    /** 覆盖记录 → 策略字段名（去重）。 */
    public static List<String> overriddenPolicyFields(Collection<String> overridden) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String key : overridden) {
            result.add(BranchField.policyKeyOf(key));
        }
        return new ArrayList<>(result);
    }

    private static long[] priceRange(List<Sku> skus) {
        List<Long> prices = skus.stream().filter(s -> s.getStatus() == SkuStatus.ACTIVE).map(Sku::getPrice).toList();
        return new long[] {prices.stream().min(Long::compare).orElse(0L), prices.stream().max(Long::compare).orElse(0L)};
    }

    public static BranchProductListRspDTO toBranchListRsp(Product copy, List<Sku> copySkus, Product hq, List<Sku> hqSkus,
            ProductRelation relation, String categoryName, Function<String, String> urlOf) {
        BranchProductListRspDTO dto = new BranchProductListRspDTO();
        dto.setId(copy.getId());
        dto.setHqProductId(copy.getSourceProductId());
        dto.setLocationId(copy.getLocationId());
        dto.setTitle(copy.getTitle());
        dto.setMainImageUrl(urlOf.apply(copy.getMainImageKey()));
        dto.setCategoryName(categoryName);
        long[] range = priceRange(copySkus);
        dto.setMinPrice(range[0]);
        dto.setMaxPrice(range[1]);
        long[] hqRange = priceRange(hqSkus);
        dto.setHqMinPrice(hqRange[0]);
        dto.setHqMaxPrice(hqRange[1]);
        dto.setStatus(copy.getStatus());
        dto.setHqStatus(hq == null ? ProductStatus.OFF_SHELF : hq.getStatus());
        dto.setOnSale(hq != null && hq.getStatus() == ProductStatus.ON_SALE && copy.getStatus() == ProductStatus.ON_SALE);
        if (relation != null) {
            dto.setOverriddenFields(overriddenPolicyFields(ProductJsonConvert.toStringList(relation.getOverriddenFields())));
            dto.setSyncStatus(relation.getSyncStatus());
        }
        dto.setUpdatedAt(copy.getUpdatedAt());
        return dto;
    }

    public static BranchProductRspDTO toBranchRsp(Product copy, List<Sku> copySkus, Product hq, List<Sku> hqSkus,
            ProductRelation relation, String categoryName, Collection<String> editable, Function<String, String> urlOf) {
        BranchProductRspDTO dto = new BranchProductRspDTO();
        dto.setId(copy.getId());
        dto.setHqProductId(copy.getSourceProductId());
        dto.setLocationId(copy.getLocationId());
        dto.setCategoryName(categoryName);
        dto.setFulfillmentType(copy.getFulfillmentType());
        dto.setTitle(copy.getTitle());
        dto.setHqTitle(hq.getTitle());
        dto.setMainImageKey(copy.getMainImageKey());
        dto.setMainImageUrl(urlOf.apply(copy.getMainImageKey()));
        dto.setHqMainImageUrl(urlOf.apply(hq.getMainImageKey()));
        dto.setDetailHtml(copy.getDetailHtml());
        dto.setHqDetailHtml(hq.getDetailHtml());
        dto.setPresaleLeadMinutes(copy.getPresaleLeadMinutes());
        dto.setHqPresaleLeadMinutes(hq.getPresaleLeadMinutes());
        dto.setStatus(copy.getStatus());
        dto.setHqStatus(hq.getStatus());
        List<String> overridden = ProductJsonConvert.toStringList(relation.getOverriddenFields());
        Map<Long, Sku> hqById = new HashMap<>();
        hqSkus.forEach(s -> hqById.put(s.getId(), s));
        dto.setSkus(copySkus.stream().map(s -> {
            BranchProductSkuRspDTO sku = new BranchProductSkuRspDTO();
            sku.setId(s.getId());
            sku.setHqSkuId(s.getSourceSkuId());
            sku.setSpecText(s.getSpecText());
            sku.setPrice(s.getPrice());
            Sku source = hqById.get(s.getSourceSkuId());
            sku.setHqPrice(source == null ? s.getPrice() : source.getPrice());
            sku.setOriginalPrice(s.getOriginalPrice());
            sku.setStatus(s.getStatus());
            sku.setPriceOverridden(overridden.contains(BranchField.skuPriceKey(s.getSourceSkuId())));
            return sku;
        }).toList());
        dto.setEditableFields(new ArrayList<>(editable));
        dto.setOverriddenFields(overriddenPolicyFields(overridden));
        dto.setSyncStatus(relation.getSyncStatus());
        dto.setSyncedVersion(relation.getSyncedVersion());
        dto.setHqVersion(hq.getContentVersion());
        return dto;
    }
}
