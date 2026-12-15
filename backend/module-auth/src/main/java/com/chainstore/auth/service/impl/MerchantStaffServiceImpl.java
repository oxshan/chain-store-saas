package com.chainstore.auth.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.convert.StaffConvert;
import com.chainstore.auth.dto.StaffCreateReqDTO;
import com.chainstore.auth.dto.StaffPageReqDTO;
import com.chainstore.auth.dto.StaffRspDTO;
import com.chainstore.auth.dto.StaffUpdateReqDTO;
import com.chainstore.auth.dto.StoreRspDTO;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.auth.mapper.MerchantStaffMapper;
import com.chainstore.auth.mapper.StaffAccountMapper;
import com.chainstore.auth.mapper.StaffLocationRelationMapper;
import com.chainstore.auth.model.MerchantStaff;
import com.chainstore.auth.model.StaffAccount;
import com.chainstore.auth.model.StaffLocationRelation;
import com.chainstore.auth.service.MerchantStaffService;
import com.chainstore.auth.service.StaffAccountService;
import com.chainstore.auth.service.TokenRevocationService;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MerchantStaffServiceImpl implements MerchantStaffService {

    private static final Map<String, String> SORT_COLUMNS = Map.of("createdAt", "s.created_at", "id", "s.id");

    private final MerchantStaffMapper staff;
    private final StaffAccountMapper accounts;
    private final StaffLocationRelationMapper relations;
    private final StaffAccountService accountService;
    private final TokenRevocationService revocation;
    private final StoreLocationApi locations;
    private final TransactionTemplate tx;

    public MerchantStaffServiceImpl(MerchantStaffMapper staff, StaffAccountMapper accounts, StaffLocationRelationMapper relations,
            StaffAccountService accountService, TokenRevocationService revocation, StoreLocationApi locations,
            TransactionTemplate tx) {
        this.staff = staff;
        this.accounts = accounts;
        this.relations = relations;
        this.accountService = accountService;
        this.revocation = revocation;
        this.locations = locations;
        this.tx = tx;
    }

    @Override
    public PageResult<StaffRspDTO> list(StaffPageReqDTO query) {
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
        IPage<MerchantStaff> page = staff.selectStaffPage(
                query.toPage(SORT_COLUMNS, SortOrder.desc("createdAt"), SortOrder.desc("id")),
                likeKeyword(query.getKeyword()),
                query.getRole() == null ? null : query.getRole().name(),
                query.getStatus() == null ? null : query.getStatus().name(),
                roles, scope);
        List<MerchantStaff> members = page.getRecords();
        Map<Long, StaffAccount> accountById = members.isEmpty() ? Map.of()
                : accounts.selectByIds(members.stream().map(MerchantStaff::getAccountId).toList()).stream()
                        .collect(Collectors.toMap(StaffAccount::getId, Function.identity()));
        Map<Long, List<Long>> storesByStaff = locationIdsOf(members.stream().map(MerchantStaff::getId).toList());
        Map<Long, StoreRspDTO> storeViews = storeViews(storesByStaff.values().stream().flatMap(List::stream).toList());
        return PageResult.of(page, member -> toRsp(me, member, accountById.get(member.getAccountId()),
                storesByStaff.getOrDefault(member.getId(), List.of()), storeViews));
    }

    @Override
    public StaffRspDTO create(StaffCreateReqDTO request) {
        StaffAccess me = StaffContext.require();
        requireAssignable(me, request.getRole());
        Set<Long> storeIds = validStores(me, request.getRole(), request.getStoreIds());

        StaffAccount existing = accountService.findByPhone(request.getPhone());
        String name = request.getName() == null ? null : request.getName().trim();
        if (existing == null && (name == null || name.isEmpty())) {
            throw new BizException(AuthErrorCode.STAFF_NAME_REQUIRED);
        }
        // 账号是平台级的，在事务外按手机号找到或新建（并发时靠唯一索引兜底）
        long accountId = existing != null ? existing.getId() : accountService.findOrCreate(request.getPhone(), name);
        if (staff.selectByAccountId(accountId) != null) {
            throw new BizException(AuthErrorCode.STAFF_ALREADY_EXISTS);
        }
        MerchantStaff member = new MerchantStaff();
        member.setAccountId(accountId);
        member.setRole(request.getRole());
        member.setAllLocations(request.getRole().allLocations());
        member.setStatus(StaffStatus.ACTIVE);
        try {
            tx.executeWithoutResult(status -> {
                staff.insert(member);
                replaceLocations(member.getId(), storeIds);
            });
        } catch (DuplicateKeyException e) {
            // 唯一索引 (merchant_id, account_id) 兜底并发重复添加
            throw new BizException(AuthErrorCode.STAFF_ALREADY_EXISTS);
        }
        return detail(me, member.getId());
    }

    @Override
    public StaffRspDTO update(long id, StaffUpdateReqDTO request) {
        StaffAccess me = StaffContext.require();
        MerchantStaff target = requireManageable(me, id);
        requireAssignable(me, request.getRole());
        Set<Long> storeIds = validStores(me, request.getRole(), request.getStoreIds());
        boolean roleChanged = request.getRole() != target.getRole();

        MerchantStaff update = new MerchantStaff();
        update.setId(target.getId());
        update.setRole(request.getRole());
        update.setAllLocations(request.getRole().allLocations());
        tx.executeWithoutResult(status -> {
            staff.updateById(update);
            replaceLocations(target.getId(), storeIds);
        });
        if (roleChanged) {
            // token 里带着角色：改了角色就让旧 token 失效，重新登录后拿到新角色
            revocation.revokeStaff(target.getId());
        }
        return detail(me, target.getId());
    }

    @Override
    public StaffRspDTO updateStatus(long id, StaffStatus status) {
        StaffAccess me = StaffContext.require();
        MerchantStaff target = requireManageable(me, id);
        if (status != target.getStatus()) {
            MerchantStaff update = new MerchantStaff();
            update.setId(target.getId());
            update.setStatus(status);
            staff.updateById(update);
        }
        if (status != StaffStatus.ACTIVE) {
            revocation.revokeStaff(target.getId());
        }
        return detail(me, target.getId());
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

    /** 能否管理这个员工：老板账号不能改；不能改自己；店长只能管理门店全部在本店范围内的店员（否则 403）。 */
    private MerchantStaff requireManageable(StaffAccess me, long id) {
        MerchantStaff target = staff.selectById(id);
        if (target == null) {
            throw new BizException(AuthErrorCode.STAFF_NOT_FOUND);
        }
        if (isManager(me) && !managerCanManage(me, target.getRole(), relations.selectLocationIdsByStaffId(target.getId()))) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (target.getRole() == StaffRole.OWNER) {
            throw new BizException(AuthErrorCode.STAFF_OWNER_IMMUTABLE);
        }
        if (target.getId() == me.staffId()) {
            throw new BizException(AuthErrorCode.STAFF_SELF_OPERATION);
        }
        return target;
    }

    private static boolean managerCanManage(StaffAccess me, StaffRole targetRole, Collection<Long> targetStores) {
        return targetRole == StaffRole.CLERK && !targetStores.isEmpty() && me.locationIds().containsAll(targetStores);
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
        relations.deleteByStaffId(staffId);
        for (Long storeId : storeIds) {
            StaffLocationRelation relation = new StaffLocationRelation();
            relation.setStaffId(staffId);
            relation.setLocationId(storeId);
            relations.insert(relation);
        }
    }

    // ---------- 查询与转换 ----------

    private StaffRspDTO detail(StaffAccess me, long id) {
        MerchantStaff member = staff.selectById(id);
        StaffAccount account = accounts.selectById(member.getAccountId());
        List<Long> storeIds = relations.selectLocationIdsByStaffId(id);
        return toRsp(me, member, account, storeIds, storeViews(storeIds));
    }

    private Map<Long, List<Long>> locationIdsOf(List<Long> staffIds) {
        if (staffIds.isEmpty()) {
            return Map.of();
        }
        return relations.selectByStaffIds(staffIds).stream().collect(Collectors.groupingBy(StaffLocationRelation::getStaffId,
                Collectors.mapping(StaffLocationRelation::getLocationId, Collectors.toList())));
    }

    private Map<Long, StoreRspDTO> storeViews(Collection<Long> ids) {
        return locations.findByIds(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(LocationInfo::getId, StaffConvert::toStore, (a, b) -> a));
    }

    private static StaffRspDTO toRsp(StaffAccess me, MerchantStaff member, StaffAccount account, List<Long> storeIds,
            Map<Long, StoreRspDTO> storeViews) {
        List<StoreRspDTO> stores = storeIds.stream().map(storeViews::get).filter(Objects::nonNull)
                .sorted(Comparator.comparing(StoreRspDTO::getCode)).toList();
        boolean editable = member.getRole() != StaffRole.OWNER && member.getId() != me.staffId()
                && (!isManager(me) || managerCanManage(me, member.getRole(), storeIds));
        return StaffConvert.toStaff(member, account, stores, editable);
    }

    private static String likeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
