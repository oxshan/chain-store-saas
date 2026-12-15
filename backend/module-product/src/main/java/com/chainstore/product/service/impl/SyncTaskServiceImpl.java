package com.chainstore.product.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.convert.SyncConvert;
import com.chainstore.product.dto.SyncTaskDetailRspDTO;
import com.chainstore.product.dto.SyncTaskPageReqDTO;
import com.chainstore.product.dto.SyncTaskResultRspDTO;
import com.chainstore.product.dto.SyncTaskRspDTO;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.mapper.ProductRelationMapper;
import com.chainstore.product.mapper.SyncTaskMapper;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.ProductRelation;
import com.chainstore.product.model.SyncTask;
import com.chainstore.product.service.SyncTaskService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class SyncTaskServiceImpl implements SyncTaskService {

    private static final int TITLES_IN_LIST = 3;

    private final SyncTaskMapper tasks;
    private final ProductMapper products;
    private final ProductRelationMapper relations;
    private final BranchDirectory branches;

    public SyncTaskServiceImpl(SyncTaskMapper tasks, ProductMapper products, ProductRelationMapper relations,
            BranchDirectory branches) {
        this.tasks = tasks;
        this.products = products;
        this.relations = relations;
        this.branches = branches;
    }

    @Override
    public PageResult<SyncTaskRspDTO> page(SyncTaskPageReqDTO req) {
        IPage<SyncTask> page = tasks.selectTaskPage(Page.of(req.getPageNo(), req.getPageSize()));
        Set<Long> wanted = new LinkedHashSet<>();
        for (SyncTask task : page.getRecords()) {
            wanted.addAll(SyncConvert.idList(task.getHqProductIds()).stream().limit(TITLES_IN_LIST).toList());
        }
        Map<Long, String> titles = titles(wanted);
        return PageResult.of(page, task -> {
            SyncTaskRspDTO dto = new SyncTaskRspDTO();
            SyncConvert.fillTask(dto, task, SyncConvert.idList(task.getHqProductIds()).stream().limit(TITLES_IN_LIST)
                    .map(id -> titles.getOrDefault(id, "")).toList());
            return dto;
        });
    }

    @Override
    public SyncTaskDetailRspDTO get(long id) {
        SyncTask task = tasks.selectById(id);
        if (task == null) {
            throw new BizException(ProductErrorCode.SYNC_TASK_NOT_FOUND);
        }
        List<Long> hqIds = SyncConvert.idList(task.getHqProductIds());
        List<Long> locationIds = SyncConvert.idList(task.getLocationIds());
        Map<Long, String> titles = titles(new LinkedHashSet<>(hqIds));
        Map<Long, String> names = branches.names(locationIds);
        SyncTaskDetailRspDTO dto = new SyncTaskDetailRspDTO();
        SyncConvert.fillTask(dto, task, hqIds.stream().limit(TITLES_IN_LIST).map(i -> titles.getOrDefault(i, "")).toList());
        List<SyncTaskResultRspDTO> results = new ArrayList<>();
        if (!hqIds.isEmpty() && !locationIds.isEmpty()) {
            for (ProductRelation r : relations.selectByHqAndLocations(hqIds, locationIds)) {
                SyncTaskResultRspDTO row = new SyncTaskResultRspDTO();
                row.setHqProductId(r.getHqProductId());
                row.setProductTitle(titles.getOrDefault(r.getHqProductId(), ""));
                row.setLocationId(r.getLocationId());
                row.setLocationName(names.getOrDefault(r.getLocationId(), ""));
                row.setSyncStatus(r.getSyncStatus());
                row.setSyncedVersion(r.getSyncedVersion());
                row.setFailReason(r.getFailReason());
                row.setLastSyncedAt(r.getLastSyncedAt());
                results.add(row);
            }
        }
        dto.setResults(results);
        return dto;
    }

    private Map<Long, String> titles(Set<Long> ids) {
        Map<Long, String> result = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Product p : products.selectByIds(ids)) {
                result.put(p.getId(), p.getTitle());
            }
        }
        return result;
    }
}
