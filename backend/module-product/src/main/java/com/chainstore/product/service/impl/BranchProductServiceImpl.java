package com.chainstore.product.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.convert.CategoryConvert;
import com.chainstore.product.convert.ProductJsonConvert;
import com.chainstore.product.convert.SyncConvert;
import com.chainstore.product.dto.BranchLocationRspDTO;
import com.chainstore.product.dto.BranchProductFollowReqDTO;
import com.chainstore.product.dto.BranchProductListRspDTO;
import com.chainstore.product.dto.BranchProductPageReqDTO;
import com.chainstore.product.dto.BranchProductRspDTO;
import com.chainstore.product.dto.BranchProductSkuReqDTO;
import com.chainstore.product.dto.BranchProductUpdateReqDTO;
import com.chainstore.product.enums.BranchField;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.mapper.CategoryMapper;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.mapper.ProductRelationMapper;
import com.chainstore.product.mapper.SkuMapper;
import com.chainstore.product.model.Category;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.ProductRelation;
import com.chainstore.product.model.Sku;
import com.chainstore.product.service.BranchProductService;
import com.chainstore.product.service.ProductImageService;
import com.chainstore.product.service.ProductSyncService;
import com.chainstore.store.api.dto.BranchInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BranchProductServiceImpl implements BranchProductService {

    private final ProductMapper products;
    private final SkuMapper skus;
    private final ProductRelationMapper relations;
    private final CategoryMapper categories;
    private final BranchDirectory branches;
    private final SyncPolicyLookup policy;
    private final ProductSyncService sync;
    private final ProductImageService images;
    private final AuditLogger audit;

    public BranchProductServiceImpl(ProductMapper products, SkuMapper skus, ProductRelationMapper relations,
            CategoryMapper categories, BranchDirectory branches, SyncPolicyLookup policy, ProductSyncService sync,
            ProductImageService images, AuditLogger audit) {
        this.products = products;
        this.skus = skus;
        this.relations = relations;
        this.categories = categories;
        this.branches = branches;
        this.policy = policy;
        this.sync = sync;
        this.images = images;
        this.audit = audit;
    }

    @Override
    public List<BranchLocationRspDTO> locations() {
        List<BranchLocationRspDTO> result = new ArrayList<>();
        for (BranchInfo branch : branches.activeBranchList()) {
            try {
                branches.requireAccessible(branch.getBranchId());
                result.add(new BranchLocationRspDTO(branch.getBranchId(), branch.getName(), branch.getCode()));
            } catch (BizException e) {
                // 店长不能访问的门店不列出
            }
        }
        return result;
    }

    @Override
    public PageResult<BranchProductListRspDTO> page(BranchProductPageReqDTO req) {
        branches.requireAccessible(req.getLocationId());
        String keyword = req.getKeyword() == null || req.getKeyword().isBlank() ? null : req.getKeyword().trim();
        IPage<Product> page = products.selectBranchPage(Page.of(req.getPageNo(), req.getPageSize()), req.getLocationId(), keyword);
        List<Product> copies = page.getRecords();
        if (copies.isEmpty()) {
            return PageResult.of(page, p -> null);
        }
        List<Long> hqIds = copies.stream().map(Product::getSourceProductId).toList();
        Map<Long, Product> hqById = products.selectByIds(hqIds).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        List<Long> productIds = new ArrayList<>(copies.stream().map(Product::getId).toList());
        productIds.addAll(hqIds);
        Map<Long, List<Sku>> skusByProduct = skus.selectByProductIds(productIds).stream().collect(Collectors.groupingBy(Sku::getProductId));
        Map<Long, ProductRelation> relationByHq = relations.selectByHqAndLocations(hqIds, List.of(req.getLocationId())).stream()
                .collect(Collectors.toMap(ProductRelation::getHqProductId, Function.identity()));
        Map<Long, Category> categoryById = categoryMap();
        return PageResult.of(page, copy -> SyncConvert.toBranchListRsp(copy, skusByProduct.getOrDefault(copy.getId(), List.of()),
                hqById.get(copy.getSourceProductId()), skusByProduct.getOrDefault(copy.getSourceProductId(), List.of()),
                relationByHq.get(copy.getSourceProductId()), CategoryConvert.displayName(copy.getCategoryId(), categoryById),
                images::urlOf));
    }

    @Override
    public BranchProductRspDTO get(long id) {
        Product copy = requireCopy(id);
        return toRsp(copy);
    }

    private BranchProductRspDTO toRsp(Product copy) {
        Product hq = products.selectById(copy.getSourceProductId());
        ProductRelation relation = relations.selectByHqAndLocation(copy.getSourceProductId(), copy.getLocationId());
        if (hq == null || relation == null) {
            throw new BizException(ProductErrorCode.BRANCH_PRODUCT_NOT_FOUND);
        }
        return SyncConvert.toBranchRsp(copy, skus.selectByProductIds(List.of(copy.getId())), hq,
                skus.selectByProductIds(List.of(hq.getId())), relation,
                CategoryConvert.displayName(copy.getCategoryId(), categoryMap()), policy.editableFields(), images::urlOf);
    }

    @Override
    @Transactional
    public BranchProductRspDTO update(long id, BranchProductUpdateReqDTO req) {
        Product copy = requireCopy(id);
        ProductRelation relation = relations.selectByHqAndLocationForUpdate(copy.getSourceProductId(), copy.getLocationId());
        Product hq = products.selectById(copy.getSourceProductId());
        if (relation == null || hq == null) {
            throw new BizException(ProductErrorCode.BRANCH_PRODUCT_NOT_FOUND);
        }
        Set<String> editable = policy.editableFields();
        Set<String> overridden = BranchCopyWriter.overridden(relation);

        if (req.getTitle() != null) {
            require(editable, BranchField.TITLE);
            copy.setTitle(req.getTitle().trim());
            overridden.add(BranchField.TITLE.key());
        }
        if (req.getMainImageKey() != null) {
            require(editable, BranchField.MAIN_IMAGE);
            images.checkKeys(List.of(req.getMainImageKey()));
            copy.setMainImageKey(req.getMainImageKey());
            overridden.add(BranchField.MAIN_IMAGE.key());
        }
        if (req.getDetailHtml() != null) {
            require(editable, BranchField.DETAIL_HTML);
            copy.setDetailHtml(DetailHtmlSanitizer.clean(req.getDetailHtml()));
            overridden.add(BranchField.DETAIL_HTML.key());
        }
        if (req.getPresaleLeadMinutes() != null) {
            require(editable, BranchField.PRESALE);
            copy.setPresaleLeadMinutes(req.getPresaleLeadMinutes());
            overridden.add(BranchField.PRESALE.key());
        }
        if (req.getStatus() != null) {
            require(editable, BranchField.STATUS);
            if (req.getStatus() == ProductStatus.ON_SALE) {
                // 总部控制上架：总部下架时门店不能上架；上架即恢复跟随总部
                if (hq.getStatus() != ProductStatus.ON_SALE) {
                    throw new BizException(ProductErrorCode.HQ_PRODUCT_OFF_SHELF);
                }
                overridden.remove(BranchField.STATUS.key());
            } else {
                overridden.add(BranchField.STATUS.key());
            }
            copy.setStatus(req.getStatus());
        }
        List<Map<String, Object>> priceChanges = new ArrayList<>();
        if (req.getSkus() != null && !req.getSkus().isEmpty()) {
            require(editable, BranchField.PRICE);
            Map<Long, Sku> copyBySource = new HashMap<>();
            for (Sku sku : skus.selectByProductIds(List.of(copy.getId()))) {
                copyBySource.put(sku.getSourceSkuId(), sku);
            }
            for (BranchProductSkuReqDTO r : req.getSkus()) {
                Sku sku = copyBySource.get(r.getHqSkuId());
                if (sku == null) {
                    throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
                }
                if (!sku.getPrice().equals(r.getPrice())) {
                    Map<String, Object> change = new LinkedHashMap<>();
                    change.put("skuId", sku.getId());
                    change.put("specText", sku.getSpecText());
                    change.put("oldPrice", sku.getPrice());
                    change.put("newPrice", r.getPrice());
                    priceChanges.add(change);
                    sku.setPrice(r.getPrice());
                    skus.updateById(sku);
                }
                overridden.add(BranchField.skuPriceKey(r.getHqSkuId()));
            }
        }
        products.updateById(copy);
        relation.setOverriddenFields(ProductJsonConvert.toJson(new ArrayList<>(overridden)));
        relations.updateById(relation);
        if (!priceChanges.isEmpty()) {
            audit.record("BRANCH_PRODUCT_PRICE_CHANGE", "PRODUCT", copy.getId(),
                    Map.of("locationId", copy.getLocationId(), "title", copy.getTitle(), "changes", priceChanges));
        }
        return toRsp(copy);
    }

    @Override
    @Transactional
    public BranchProductRspDTO followHq(long id, BranchProductFollowReqDTO req) {
        Product copy = requireCopy(id);
        List<String> fields = req == null || req.getFields() == null || req.getFields().isEmpty() ? List.of("*") : req.getFields();
        Set<String> checked = new LinkedHashSet<>();
        for (String field : fields) {
            String key = field.trim();
            if (!"*".equals(key) && BranchField.of(key).isEmpty()) {
                throw new BizException(ProductErrorCode.SYNC_FIELD_INVALID, key);
            }
            checked.add(key);
        }
        sync.syncNow(copy.getSourceProductId(), copy.getLocationId(), checked);
        return toRsp(products.selectById(id));
    }

    /** 副本存在且当前员工能访问它所在的门店；别的门店、别的商户的按不存在处理。 */
    private Product requireCopy(long id) {
        Product copy = products.selectById(id);
        if (copy == null || copy.getOwnerType() != OwnerType.BRANCH) {
            throw new BizException(ProductErrorCode.BRANCH_PRODUCT_NOT_FOUND);
        }
        try {
            branches.requireAccessible(copy.getLocationId());
        } catch (BizException e) {
            if (e.errorCode() == ProductErrorCode.STORE_SERVICE_UNAVAILABLE) {
                throw e;
            }
            throw new BizException(ProductErrorCode.BRANCH_PRODUCT_NOT_FOUND);
        }
        return copy;
    }

    private static void require(Set<String> editable, BranchField field) {
        if (!editable.contains(field.key())) {
            throw new BizException(ProductErrorCode.BRANCH_FIELD_NOT_EDITABLE, field.label());
        }
    }

    private Map<Long, Category> categoryMap() {
        return categories.selectAll().stream().collect(Collectors.toMap(Category::getId, Function.identity()));
    }
}
