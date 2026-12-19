package com.chainstore.fulfillment.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.PickupRecordQueryDTO;
import com.chainstore.fulfillment.convert.PickupCodeConvert;
import com.chainstore.fulfillment.mapper.PickupCodeMapper;
import com.chainstore.fulfillment.model.PickupCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 自提核销码核心 API 实现。 */
@Service
public class PickupCodeApiImpl implements PickupCodeApi {

    private static final int CODE_LENGTH = 12;
    private static final int MAX_GENERATE_ATTEMPTS = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PickupCodeMapper pickupCodeMapper;
    private final Clock clock;
    private final Supplier<String> codeGenerator;

    @Autowired
    public PickupCodeApiImpl(PickupCodeMapper pickupCodeMapper, Clock clock) {
        this(pickupCodeMapper, clock, PickupCodeApiImpl::generateRandomCode);
    }

    PickupCodeApiImpl(PickupCodeMapper pickupCodeMapper, Clock clock, Supplier<String> codeGenerator) {
        this.pickupCodeMapper = pickupCodeMapper;
        this.clock = clock;
        this.codeGenerator = codeGenerator;
    }

    @Override
    public PickupCodeDTO createForOrder(long shopOrderId, long locationId) {
        if (shopOrderId <= 0) {
            throw new IllegalArgumentException("shopOrderId 必须大于 0");
        }
        if (locationId <= 0) {
            throw new IllegalArgumentException("locationId 必须大于 0");
        }
        PickupCode existing = pickupCodeMapper.selectByShopOrderId(shopOrderId);
        if (existing != null) {
            return PickupCodeConvert.toDto(existing);
        }

        DuplicateKeyException lastCollision = null;
        for (int attempt = 0; attempt < MAX_GENERATE_ATTEMPTS; attempt++) {
            PickupCode entity = new PickupCode();
            entity.setShopOrderId(shopOrderId);
            entity.setLocationId(locationId);
            entity.setCode(codeGenerator.get());
            entity.setStatus(PickupCodeStatus.UNUSED.name());
            entity.setVersion(0);
            try {
                pickupCodeMapper.insert(entity);
                return PickupCodeConvert.toDto(entity);
            } catch (DuplicateKeyException ex) {
                lastCollision = ex;
                // 绕过 MySQL REPEATABLE READ 事务快照与 MyBatis 一级缓存，当前读确认是否为同订单并发创建
                PickupCode concurrent = pickupCodeMapper.selectByShopOrderIdForUpdate(shopOrderId);
                if (concurrent != null) {
                    return PickupCodeConvert.toDto(concurrent);
                }
            }
        }
        throw new IllegalStateException("生成 12 位核销码连续冲突超过最大重试次数", lastCollision);
    }

    @Override
    public Optional<PickupCodeDTO> findByShopOrderId(long shopOrderId) {
        return Optional.ofNullable(pickupCodeMapper.selectByShopOrderId(shopOrderId))
                .map(PickupCodeConvert::toDto);
    }

    @Override
    public Optional<PickupCodeDTO> findByCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(pickupCodeMapper.selectByCode(code.trim()))
                .map(PickupCodeConvert::toDto);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PickupCodeDTO verify(String code, long expectedLocationId, long verifiedBy) {
        if (code == null || code.isBlank()) {
            throw new BizException(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND);
        }
        PickupCode existing = pickupCodeMapper.selectByCode(code.trim());
        if (existing == null) {
            throw new BizException(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND);
        }
        if (!Objects.equals(existing.getLocationId(), expectedLocationId)) {
            throw new BizException(FulfillmentErrorCode.PICKUP_LOCATION_MISMATCH);
        }
        ensureUnusedOrThrow(existing);

        LocalDateTime now = LocalDateTime.now(clock);
        int updated = pickupCodeMapper.casVerify(existing.getId(), verifiedBy, now, now, verifiedBy);
        if (updated == 0) {
            PickupCode latest = pickupCodeMapper.selectByIdForUpdate(existing.getId());
            if (latest == null) {
                throw new BizException(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND);
            }
            ensureUnusedOrThrow(latest);
            throw new BizException(FulfillmentErrorCode.PICKUP_CODE_ALREADY_USED);
        }

        existing.setStatus(PickupCodeStatus.USED.name());
        existing.setVerifiedBy(verifiedBy);
        existing.setVerifiedAt(now);
        return PickupCodeConvert.toDto(existing);
    }

    @Override
    public void voidByShopOrderId(long shopOrderId) {
        LocalDateTime now = LocalDateTime.now(clock);
        pickupCodeMapper.voidByShopOrderId(shopOrderId, now, null);
    }

    @Override
    public PageResult<PickupCodeDTO> listVerifiedRecords(PickupRecordQueryDTO query) {
        PickupRecordQueryDTO effective = query == null ? new PickupRecordQueryDTO() : query;
        int pageNo = Math.max(effective.getPageNo(), 1);
        int pageSize = effective.getPageSize() < 1
                ? PageQuery.DEFAULT_PAGE_SIZE
                : Math.min(effective.getPageSize(), PageQuery.MAX_PAGE_SIZE);

        List<Long> locationIds = effective.getLocationIds();
        if (locationIds != null && locationIds.isEmpty()) {
            return new PageResult<>(List.of(), pageNo, pageSize, 0L);
        }

        Page<PickupCode> page = Page.of(pageNo, pageSize);
        IPage<PickupCode> result = pickupCodeMapper.selectVerifiedPage(
                page, locationIds, effective.getVerifiedFrom(), effective.getVerifiedTo());
        return PageResult.of(result, PickupCodeConvert::toDto);
    }

    private static void ensureUnusedOrThrow(PickupCode record) {
        if (PickupCodeStatus.USED.name().equals(record.getStatus())) {
            throw new BizException(FulfillmentErrorCode.PICKUP_CODE_ALREADY_USED);
        }
        if (PickupCodeStatus.VOID.name().equals(record.getStatus())) {
            throw new BizException(FulfillmentErrorCode.PICKUP_CODE_VOID);
        }
    }

    private static String generateRandomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        return sb.toString();
    }
}
