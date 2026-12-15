package com.chainstore.auth.internal.staff;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.internal.MerchantStaff;
import com.chainstore.auth.internal.MerchantStaffMapper;
import com.chainstore.auth.internal.StaffAccount;
import com.chainstore.auth.internal.StaffAccountMapper;
import com.chainstore.auth.internal.StaffAccountService;
import com.chainstore.auth.internal.StaffFilter;
import com.chainstore.auth.internal.StaffLocationRelation;
import com.chainstore.auth.internal.StaffLocationRelationMapper;
import com.chainstore.auth.internal.StaffRow;
import com.chainstore.auth.internal.staff.StaffDtos.CreateStaffRequest;
import com.chainstore.auth.internal.staff.StaffDtos.StaffItem;
import com.chainstore.auth.internal.staff.StaffDtos.StaffQuery;
import com.chainstore.auth.internal.staff.StaffDtos.StoreView;
import com.chainstore.auth.internal.staff.StaffDtos.UpdateStaffRequest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.store.api.LocationQueryApi;
import com.chainstore.store.api.LocationSummary;
import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 员工管理。老板、管理员管理全部员工（老板账号本身除外）；店长只能管理本店的店员，且只能分配店员角色、本店门店。
 * 越权（店长操作他店员工或非店员）返回 403；别的商户的员工按不存在处理（多租户插件查不到）。
 */
@Service
class StaffService {

    private static final Map<String, String> SORT_COLUMNS = Map.of("createdAt", "s.created_at", "id", "s.id");

    private final MerchantStaffMapper staff;
    private final StaffAccountMapper accounts;
    private final StaffLocationRelationMapper relations;
    private final StaffAccountService accountService;
    private final StaffAccessLoader accessLoader;
    private final TokenRevocation revocation;
    private final LocationQueryApi locations;
    private final TransactionTemplate tx;

    StaffService(MerchantStaffMapper staff, StaffAccountMapper accounts, StaffLocationRelationMapper relations,
            StaffAccountService accountService, StaffAccessLoader accessLoader, TokenRevocation revocation,
            LocationQueryApi locations, TransactionTemplate tx) {
        this.staff = staff;
        this.accounts = accounts;
        this.relations = relations;
        this.accountService = accountService;
        this.accessLoader = accessLoader;
        this.revocation = revocation;
        this.locations = locations;
        this.tx = tx;
    }

    PageResult<StaffItem> list(StaffQuery query) {
        StaffAccess me = StaffContext.require();
        List<String> roles = null;
        List<Long> scope = null;
        if (isManager(me)) {
            roles = List.of(StaffRole.CLERK.name());
            scope = List.copyOf(me.locationIds());
        }
        if (query.getStoreId() != null) {
            // 店长的 storeId 已由拦截器校验在本店范围内
            scope = List.of(query.getStoreId());
        }
        if (scope != null && scope.isEmpty()) {
            return PageResult.empty(query);
        }
        StaffFilter filter = new StaffFilter(likeKeyword(query.getKeyword()),
                query.getRole() == null ? null : query.getRole().name(),
                blankToNull(query.getStatus()), roles, scope);
        IPage<StaffRow> page = staff.selectStaffPage(
                query.toPage(SORT_COLUMNS, SortOrder.desc("createdAt"), SortOrder.desc("id")), filter);
        Map<Long, List<Long>> storesByStaff = locationIdsOf(page.getRecords().stream().map(StaffRow::getId).toList());
        Map<Long, StoreView> storeViews = storeViews(storesByStaff.values().stream().flatMap(List::stream).toList());
        return PageResult.of(page, row -> toItem(row, storesByStaff.getOrDefault(row.getId(), List.of()), storeViews));
    }

    StaffItem create(CreateStaffRequest request) {
        StaffAccess me = StaffContext.require();
        requireAssignable(me, request.role());
        Set<Long> storeIds = validStores(me, request.role(), request.storeIds());

        StaffAccount existing = accountService.findAccount(request.phone());
        String name = request.name() == null ? null : request.name().trim();
        if (existing == null && (name == null || name.isEmpty())) {
            throw new BizException(AuthErrorCode.STAFF_NAME_REQUIRED);
        }
        // 账号是平台级的，在事务外按手机号找到或新建（并发时靠唯一索引兜底）
        long accountId = existing != null ? existing.getId() : accountService.findOrCreateAccount(request.phone(), name);
        if (staff.exists(Wrappers.<MerchantStaff>lambdaQuery().eq(MerchantStaff::getAccountId, accountId))) {
            throw new BizException(AuthErrorCode.STAFF_ALREADY_EXISTS);
        }
        MerchantStaff member = new MerchantStaff();
        member.setAccountId(accountId);
        member.setRole(request.role().name());
        member.setAllLocations(request.role().allLocations());
        member.setStatus(StaffAccessLoader.ACTIVE);
        try {
            tx.executeWithoutResult(status -> {
                staff.insert(member);
                replaceLocations(member.getId(), storeIds);
            });
        } catch (DuplicateKeyException e) {
            // 唯一索引 (merchant_id, account_id) 兜底并发重复添加
            throw new BizException(AuthErrorCode.STAFF_ALREADY_EXISTS);
        }
        return item(member.getId());
    }

    StaffItem update(long id, UpdateStaffRequest request) {
        StaffAccess me = StaffContext.require();
        MerchantStaff target = requireManageable(me, id);
        requireAssignable(me, request.role());
        Set<Long> storeIds = validStores(me, request.role(), request.storeIds());
        boolean roleChanged = !request.role().name().equals(target.getRole());

        MerchantStaff update = new MerchantStaff();
        update.setId(target.getId());
        update.setRole(request.role().name());
        update.setAllLocations(request.role().allLocations());
        tx.executeWithoutResult(status -> {
            staff.updateById(update);
            replaceLocations(target.getId(), storeIds);
        });
        if (roleChanged) {
            // token 里带着角色：改了角色就让旧 token 失效，重新登录后拿到新角色
            revocation.revokeStaff(target.getId());
        }
        return item(target.getId());
    }

    StaffItem updateStatus(long id, String status) {
        StaffAccess me = StaffContext.require();
        MerchantStaff target = requireManageable(me, id);
        if (!status.equals(target.getStatus())) {
            MerchantStaff update = new MerchantStaff();
            update.setId(target.getId());
            update.setStatus(status);
            staff.updateById(update);
        }
        if (!StaffAccessLoader.ACTIVE.equals(status)) {
            // 停用：旧 token 立即失效（之后即使恢复，也要重新登录）
            revocation.revokeStaff(target.getId());
        }
        return item(target.getId());
    }

    // ---------- 规则 ----------

    private static boolean isManager(StaffAccess me) {
        return StaffRole.STORE_MANAGER.name().equals(me.role());
    }

    /** 老板角色不能分配（每个商户一个，入驻时创建）；店长只能分配店员。 */
    private static void requireAssignable(StaffAccess me, StaffRole role) {
        if (role == StaffRole.OWNER || (isManager(me) && role != StaffRole.CLERK)) {
            throw new BizException(AuthErrorCode.ROLE_NOT_ASSIGNABLE);
        }
    }

    /**
     * 能否管理这个员工：老板账号不能改；不能改自己；店长只能管理门店全部在本店范围内的店员（否则 403）。
     */
    private MerchantStaff requireManageable(StaffAccess me, long id) {
        MerchantStaff target = staff.selectById(id);
        if (target == null) {
            throw new BizException(AuthErrorCode.STAFF_NOT_FOUND);
        }
        if (isManager(me) && !managerCanManage(me, target, accessLoader.locationIdsOf(target.getId()))) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (StaffRole.OWNER.name().equals(target.getRole())) {
            throw new BizException(AuthErrorCode.STAFF_OWNER_IMMUTABLE);
        }
        if (target.getId() == me.staffId()) {
            throw new BizException(AuthErrorCode.STAFF_SELF_OPERATION);
        }
        return target;
    }

    private static boolean managerCanManage(StaffAccess me, MerchantStaff target, Collection<Long> targetStores) {
        return StaffRole.CLERK.name().equals(target.getRole()) && !targetStores.isEmpty()
                && me.locationIds().containsAll(targetStores);
    }

    /** 老板、管理员可访问全部门店，不记门店；店长、店员至少一个门店，且门店必须属于本商户（店长只能分配本店）。 */
    private Set<Long> validStores(StaffAccess me, StaffRole role, List<Long> requested) {
        if (role.allLocations()) {
            return Set.of();
        }
        Set<Long> ids = requested == null ? Set.of() : new LinkedHashSet<>(requested);
        if (ids.isEmpty()) {
            throw new BizException(AuthErrorCode.STORES_REQUIRED);
        }
        if (locations.findByIds(ids).size() != ids.size()) {
            throw new BizException(AuthErrorCode.STORE_INVALID);
        }
        if (!me.allLocations() && !me.locationIds().containsAll(ids)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        return ids;
    }

    private void replaceLocations(long staffId, Set<Long> storeIds) {
        relations.delete(Wrappers.<StaffLocationRelation>lambdaQuery().eq(StaffLocationRelation::getStaffId, staffId));
        for (Long storeId : storeIds) {
            StaffLocationRelation relation = new StaffLocationRelation();
            relation.setStaffId(staffId);
            relation.setLocationId(storeId);
            relations.insert(relation);
        }
    }

    // ---------- 查询与转换 ----------

    private StaffItem item(long id) {
        MerchantStaff member = staff.selectById(id);
        StaffAccount account = accounts.selectById(member.getAccountId());
        List<Long> storeIds = List.copyOf(accessLoader.locationIdsOf(id));
        StaffRow row = new StaffRow();
        row.setId(member.getId());
        row.setAccountId(member.getAccountId());
        row.setRole(member.getRole());
        row.setAllLocations(member.getAllLocations());
        row.setStatus(member.getStatus());
        row.setCreatedAt(member.getCreatedAt());
        row.setPhone(account.getPhone());
        row.setName(account.getName());
        row.setPasswordSet(account.getPasswordHash() != null);
        return toItem(row, storeIds, storeViews(storeIds));
    }

    private Map<Long, List<Long>> locationIdsOf(List<Long> staffIds) {
        if (staffIds.isEmpty()) {
            return Map.of();
        }
        return relations.selectList(Wrappers.<StaffLocationRelation>lambdaQuery().in(StaffLocationRelation::getStaffId, staffIds))
                .stream().collect(Collectors.groupingBy(StaffLocationRelation::getStaffId,
                        Collectors.mapping(StaffLocationRelation::getLocationId, Collectors.toList())));
    }

    private Map<Long, StoreView> storeViews(Collection<Long> ids) {
        return locations.findByIds(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(LocationSummary::id, StaffAuthService::toStoreView, (a, b) -> a));
    }

    private StaffItem toItem(StaffRow row, List<Long> storeIds, Map<Long, StoreView> storeViews) {
        List<StoreView> stores = storeIds.stream().map(storeViews::get).filter(Objects::nonNull)
                .sorted(Comparator.comparing(StoreView::code)).toList();
        StaffAccess me = StaffContext.require();
        StaffRole role = StaffRole.valueOf(row.getRole());
        boolean editable = role != StaffRole.OWNER && row.getId() != me.staffId()
                && (!isManager(me) || (role == StaffRole.CLERK && !storeIds.isEmpty() && me.locationIds().containsAll(storeIds)));
        return new StaffItem(row.getId(), row.getName(), row.getPhone(), role, Boolean.TRUE.equals(row.getAllLocations()),
                stores, row.getStatus(), Boolean.TRUE.equals(row.getPasswordSet()), editable, row.getCreatedAt());
    }

    private static String likeKeyword(String keyword) {
        String value = blankToNull(keyword);
        return value == null ? null : value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
