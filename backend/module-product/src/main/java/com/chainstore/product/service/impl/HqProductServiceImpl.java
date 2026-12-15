package com.chainstore.product.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.dto.OptionType;
import com.chainstore.product.bo.RelationCountBO;
import com.chainstore.product.convert.HqProductConvert;
import com.chainstore.product.convert.SpecConvert;
import com.chainstore.product.dto.HqProductListRspDTO;
import com.chainstore.product.dto.HqProductOptionReqDTO;
import com.chainstore.product.dto.HqProductPageReqDTO;
import com.chainstore.product.dto.HqProductRspDTO;
import com.chainstore.product.dto.HqProductSaveReqDTO;
import com.chainstore.product.dto.HqProductSkuReqDTO;
import com.chainstore.product.dto.HqProductStatusReqDTO;
import com.chainstore.product.dto.HqProductStatusRspDTO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.mapper.CategoryMapper;
import com.chainstore.product.mapper.OptionMapper;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.mapper.ProductRelationMapper;
import com.chainstore.product.mapper.SkuMapper;
import com.chainstore.product.model.Category;
import com.chainstore.product.model.Option;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.Sku;
import com.chainstore.product.service.CategoryService;
import com.chainstore.product.service.HqProductService;
import com.chainstore.product.service.ProductSyncService;
import com.chainstore.product.service.ProductImageService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HqProductServiceImpl implements HqProductService {

    /** 列表排序白名单：接口字段 → 列名 */
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "sort", "sort", "updatedAt", "updated_at", "createdAt", "created_at", "id", "id");
    /** 用于校验运费模板存在的任意一个省（北京） */
    private static final String PROBE_PROVINCE = "110000";

    private final ProductMapper products;
    private final SkuMapper skus;
    private final OptionMapper options;
    private final CategoryMapper categories;
    private final CategoryService categoryService;
    private final ProductImageService images;
    private final MerchantApi merchants;
    private final FreightApi freight;
    private final AuditLogger audit;
    private final SellableSkuNotifier notifier;
    private final ProductRelationMapper relations;
    private final ProductSyncService sync;

    public HqProductServiceImpl(ProductMapper products, SkuMapper skus, OptionMapper options, CategoryMapper categories,
            CategoryService categoryService, ProductImageService images, MerchantApi merchants, FreightApi freight,
            AuditLogger audit, SellableSkuNotifier notifier, ProductRelationMapper relations, ProductSyncService sync) {
        this.relations = relations;
        this.sync = sync;
        this.products = products;
        this.skus = skus;
        this.options = options;
        this.categories = categories;
        this.categoryService = categoryService;
        this.images = images;
        this.merchants = merchants;
        this.freight = freight;
        this.audit = audit;
        this.notifier = notifier;
    }

    @Override
    public PageResult<HqProductListRspDTO> page(HqProductPageReqDTO req) {
        Page<Product> page = req.toPage(SORT_COLUMNS, new SortOrder("sort", true), new SortOrder("id", false));
        Set<Long> categoryIds = req.getCategoryId() == null ? null : categoryService.selfAndChildren(req.getCategoryId());
        String keyword = req.getKeyword() == null || req.getKeyword().isBlank() ? null : req.getKeyword().trim();
        IPage<Product> result = products.selectHqPage(page, keyword, categoryIds, req.getStatus());
        List<Long> ids = result.getRecords().stream().map(Product::getId).toList();
        Map<Long, List<Sku>> skusByProduct = ids.isEmpty() ? Map.of()
                : skus.selectByProductIds(ids).stream().collect(Collectors.groupingBy(Sku::getProductId));
        Map<Long, Category> categoryById = categories.selectAll().stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));
        Map<Long, RelationCountBO> distribution = ids.isEmpty() ? Map.of()
                : relations.countByHqProduct(ids).stream().collect(Collectors.toMap(RelationCountBO::getGroupId, Function.identity()));
        return PageResult.of(result, p -> {
            HqProductListRspDTO dto = HqProductConvert.toListRsp(p, skusByProduct.getOrDefault(p.getId(), List.of()),
                    categoryById, images::urlOf);
            RelationCountBO counts = distribution.get(p.getId());
            if (counts != null) {
                dto.setDistributedCount(counts.getTotal());
                dto.setSyncPendingCount(counts.getPending());
                dto.setSyncFailedCount(counts.getFailed());
            }
            return dto;
        });
    }

    @Override
    public HqProductRspDTO get(long id) {
        Product product = requireHq(id);
        return HqProductConvert.toRsp(product, skus.selectByProductIds(List.of(id)), options.selectByProductIds(List.of(id)),
                images::urlOf);
    }

    @Override
    @Transactional
    public HqProductRspDTO create(HqProductSaveReqDTO req) {
        Content content = validate(req);
        PlanLimits limits = merchants.planLimits(MerchantContext.require());
        if (products.countHq() >= limits.maxProducts()) {
            throw new BizException(ProductErrorCode.PRODUCT_LIMIT_EXCEEDED, limits.maxProducts());
        }
        Product product = new Product();
        product.setOwnerType(OwnerType.HQ);
        product.setLocationId(0L);
        product.setSourceProductId(0L);
        HqProductConvert.applyContent(product, req, content.mainImageKey(), content.detailHtml());
        product.setStatus(req.getStatus() == null ? ProductStatus.ON_SALE : req.getStatus());
        product.setContentVersion(1);
        products.insert(product);

        List<Sku> added = new ArrayList<>();
        for (int i = 0; i < req.getSkus().size(); i++) {
            Sku sku = newHqSku(product.getId());
            HqProductConvert.applySku(sku, req.getSkus().get(i), content.specs().get(i));
            skus.insert(sku);
            added.add(sku);
        }
        for (HqProductOptionReqDTO o : options(req)) {
            Option option = new Option();
            option.setProductId(product.getId());
            option.setSourceOptionId(0L);
            HqProductConvert.applyOption(option, o);
            options.insert(option);
        }
        notifier.hqSkusAdded(product.getId(), added);
        Long taskId = sync.onHqCreated(product.getId());
        HqProductRspDTO rsp = get(product.getId());
        rsp.setSyncTaskId(taskId);
        return rsp;
    }

    @Override
    @Transactional
    public HqProductRspDTO update(long id, HqProductSaveReqDTO req) {
        Product product = requireHq(id);
        Content content = validate(req);

        Map<Long, Sku> existing = new LinkedHashMap<>();
        for (Sku sku : skus.selectByProductIds(List.of(id))) {
            existing.put(sku.getId(), sku);
        }
        List<Map<String, Object>> priceChanges = new ArrayList<>();
        List<Sku> added = new ArrayList<>();
        Set<Long> kept = new HashSet<>();
        for (int i = 0; i < req.getSkus().size(); i++) {
            HqProductSkuReqDTO r = req.getSkus().get(i);
            if (r.getId() == null) {
                Sku sku = newHqSku(id);
                HqProductConvert.applySku(sku, r, content.specs().get(i));
                skus.insert(sku);
                added.add(sku);
                continue;
            }
            Sku sku = existing.get(r.getId());
            if (sku == null || !kept.add(r.getId())) {
                throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
            }
            long oldPrice = sku.getPrice();
            long oldOriginal = sku.getOriginalPrice();
            HqProductConvert.applySku(sku, r, content.specs().get(i));
            skus.updateById(sku);
            if (oldPrice != sku.getPrice() || oldOriginal != sku.getOriginalPrice()) {
                Map<String, Object> change = new LinkedHashMap<>();
                change.put("skuId", sku.getId());
                change.put("specText", sku.getSpecText());
                change.put("oldPrice", oldPrice);
                change.put("newPrice", sku.getPrice());
                change.put("oldOriginalPrice", oldOriginal);
                change.put("newOriginalPrice", sku.getOriginalPrice());
                priceChanges.add(change);
            }
        }
        // 不在列表里的 SKU 停用：订单、购物车还在引用，不删除
        for (Sku sku : existing.values()) {
            if (!kept.contains(sku.getId()) && sku.getStatus() != SkuStatus.DISABLED) {
                sku.setStatus(SkuStatus.DISABLED);
                skus.updateById(sku);
            }
        }

        Map<Long, Option> existingOptions = new LinkedHashMap<>();
        for (Option option : options.selectByProductIds(List.of(id))) {
            existingOptions.put(option.getId(), option);
        }
        Set<Long> keptOptions = new HashSet<>();
        for (HqProductOptionReqDTO o : options(req)) {
            Option option = o.getId() == null ? null : existingOptions.get(o.getId());
            if (o.getId() != null && (option == null || !keptOptions.add(o.getId()))) {
                throw new BizException(ProductErrorCode.OPTION_NOT_FOUND);
            }
            if (option == null) {
                option = new Option();
                option.setProductId(id);
                option.setSourceOptionId(0L);
                HqProductConvert.applyOption(option, o);
                options.insert(option);
            } else {
                HqProductConvert.applyOption(option, o);
                options.updateById(option);
            }
        }
        for (Long optionId : existingOptions.keySet()) {
            if (!keptOptions.contains(optionId)) {
                options.deleteById(optionId);
            }
        }

        HqProductConvert.applyContent(product, req, content.mainImageKey(), content.detailHtml());
        product.setContentVersion(product.getContentVersion() + 1);
        products.updateById(product);

        if (!priceChanges.isEmpty()) {
            audit.record("PRODUCT_PRICE_CHANGE", "PRODUCT", id, Map.of("title", product.getTitle(), "changes", priceChanges));
        }
        notifier.hqSkusAdded(id, added);
        // 内容版本已 +1：按同步策略把变更同步到各门店副本（强制覆盖时清空门店改过的字段）
        Long taskId = sync.onHqSaved(id, Boolean.TRUE.equals(req.getForceOverwrite()));
        HqProductRspDTO rsp = get(id);
        rsp.setSyncTaskId(taskId);
        return rsp;
    }

    @Override
    @Transactional
    public HqProductStatusRspDTO updateStatus(HqProductStatusReqDTO req) {
        Set<Long> ids = new LinkedHashSet<>(req.getIds());
        int updated = products.updateHqStatus(ids, req.getStatus());
        return new HqProductStatusRspDTO(updated);
    }

    private Product requireHq(long id) {
        Product product = products.selectById(id);
        if (product == null || product.getOwnerType() != OwnerType.HQ) {
            throw new BizException(ProductErrorCode.PRODUCT_NOT_FOUND);
        }
        return product;
    }

    private static Sku newHqSku(long productId) {
        Sku sku = new Sku();
        sku.setProductId(productId);
        sku.setOwnerType(OwnerType.HQ);
        sku.setLocationId(0L);
        sku.setSourceSkuId(0L);
        return sku;
    }

    private static List<HqProductOptionReqDTO> options(HqProductSaveReqDTO req) {
        return req.getOptions() == null ? List.of() : req.getOptions();
    }

    /** 校验后的内容：主图、清洗后的详情、与 SKU 列表一一对应的规范化规格。 */
    private record Content(String mainImageKey, String detailHtml, List<LinkedHashMap<String, String>> specs) {
    }

    private Content validate(HqProductSaveReqDTO req) {
        categoryService.requireExists(req.getCategoryId());

        List<String> imageKeys = req.getImageKeys() == null ? List.of() : req.getImageKeys();
        String mainImageKey = req.getMainImageKey() == null ? "" : req.getMainImageKey().trim();
        if (mainImageKey.isEmpty() && !imageKeys.isEmpty()) {
            mainImageKey = imageKeys.get(0);
        }
        List<String> allKeys = new ArrayList<>(imageKeys);
        allKeys.add(mainImageKey);
        images.checkKeys(allKeys);

        if (req.getFulfillmentType().supportsExpress()) {
            if (req.getFreightTemplateId() == null) {
                throw new BizException(ProductErrorCode.FREIGHT_TEMPLATE_REQUIRED);
            }
            // FreightApi 没有单独的「模板是否存在」查询：试算一次，模板不存在（或属于别的商户）时抛 173001
            freight.calculate(new FreightApi.FreightRequest(PROBE_PROVINCE,
                    List.of(new FreightApi.FreightLine(req.getFreightTemplateId(), 1, 0, 0))));
        }

        for (HqProductOptionReqDTO o : options(req)) {
            if (o.getType() == OptionType.SELECT && (o.getChoices() == null || o.getChoices().isEmpty())) {
                throw new BizException(ProductErrorCode.OPTION_CHOICES_REQUIRED, o.getName());
            }
        }

        List<LinkedHashMap<String, String>> specs = new ArrayList<>();
        List<String> keys = null;
        Set<String> seen = new HashSet<>();
        boolean anyActive = false;
        for (HqProductSkuReqDTO sku : req.getSkus()) {
            LinkedHashMap<String, String> spec = new LinkedHashMap<>();
            if (sku.getSpec() != null) {
                sku.getSpec().forEach((k, v) -> spec.put(k.trim(), v.trim()));
            }
            List<String> skuKeys = List.copyOf(spec.keySet());
            if (keys == null) {
                keys = skuKeys;
            } else if (!keys.equals(skuKeys)) {
                throw new BizException(ProductErrorCode.SKU_SPEC_INCONSISTENT);
            }
            String text = SpecConvert.text(spec);
            if (!seen.add(text)) {
                throw new BizException(ProductErrorCode.SKU_SPEC_DUPLICATE, text.isEmpty() ? "默认规格" : text);
            }
            anyActive |= sku.getStatus() == null || sku.getStatus() == SkuStatus.ACTIVE;
            specs.add(spec);
        }
        if (!anyActive) {
            throw new BizException(ProductErrorCode.SKU_ACTIVE_REQUIRED);
        }
        Objects.requireNonNull(keys);
        return new Content(mainImageKey, DetailHtmlSanitizer.clean(req.getDetailHtml()), specs);
    }
}
