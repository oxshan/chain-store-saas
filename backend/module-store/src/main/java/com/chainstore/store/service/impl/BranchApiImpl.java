package com.chainstore.store.service.impl;

import com.chainstore.store.api.BranchApi;
import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.BranchNode;
import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.convert.LocationConvert;
import com.chainstore.store.mapper.BranchRelationMapper;
import com.chainstore.store.mapper.LocationMapper;
import com.chainstore.store.model.BranchRelation;
import com.chainstore.store.model.Location;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** {@link BranchApi} 的实现：总分关系树与可下发分店查询。 */
@Service
public class BranchApiImpl implements BranchApi {

    private static final Comparator<BranchInfo> BY_CODE_AND_ID = Comparator
            .comparing(BranchInfo::getCode, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(BranchInfo::getBranchId);

    private final BranchRelationMapper relations;
    private final LocationMapper locations;

    public BranchApiImpl(BranchRelationMapper relations, LocationMapper locations) {
        this.relations = relations;
        this.locations = locations;
    }

    @Override
    public List<BranchNode> tree() {
        List<BranchRelation> allRelations = relations.selectAllActiveAndDetached();
        if (allRelations.isEmpty()) {
            return List.of();
        }
        Map<Long, Location> locationById = locations.selectAllOrderByCode().stream()
                .collect(Collectors.toMap(Location::getId, Function.identity(), (a, b) -> a));

        Map<Long, List<BranchInfo>> childrenByParent = new HashMap<>();
        for (BranchRelation rel : allRelations) {
            Location loc = locationById.get(rel.getBranchId());
            if (loc == null) {
                continue;
            }
            long parentId = rel.getParentId() == null ? 0L : rel.getParentId();
            childrenByParent.computeIfAbsent(parentId, k -> new ArrayList<>())
                    .add(LocationConvert.toBranchInfo(rel, loc));
        }
        return buildNodes(0L, childrenByParent);
    }

    @Override
    public List<BranchInfo> listActiveBranches() {
        List<BranchRelation> allRelations = relations.selectAllActiveAndDetached();
        if (allRelations.isEmpty()) {
            return List.of();
        }
        Map<Long, Location> locationById = locations.selectAllOrderByCode().stream()
                .collect(Collectors.toMap(Location::getId, Function.identity(), (a, b) -> a));

        return allRelations.stream()
                .filter(rel -> BranchStatus.ACTIVE.name().equals(rel.getStatus()))
                .map(rel -> {
                    Location loc = locationById.get(rel.getBranchId());
                    if (loc == null) {
                        return null;
                    }
                    if (!LocationType.STORE.name().equals(loc.getType())
                            || !LocationStatus.ACTIVE.name().equals(loc.getStatus())) {
                        return null;
                    }
                    return LocationConvert.toBranchInfo(rel, loc);
                })
                .filter(info -> info != null)
                .sorted(BY_CODE_AND_ID)
                .toList();
    }

    private static List<BranchNode> buildNodes(long parentId, Map<Long, List<BranchInfo>> childrenByParent) {
        List<BranchInfo> list = childrenByParent.get(parentId);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        return list.stream()
                .sorted(BY_CODE_AND_ID)
                .map(info -> BranchNode.builder()
                        .branch(info)
                        .children(buildNodes(info.getBranchId(), childrenByParent))
                        .build())
                .toList();
    }
}
