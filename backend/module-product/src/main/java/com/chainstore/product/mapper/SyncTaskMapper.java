package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.product.model.SyncTask;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 同步任务。SQL 在 {@code resources/mapper/product/SyncTaskMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface SyncTaskMapper extends BaseMapper<SyncTask> {

    /** 任务分页，最新的在前。 */
    IPage<SyncTask> selectTaskPage(IPage<SyncTask> page);

    /**
     * 原子地累加成功 / 失败数；全部组合都有结果时置为 SUCCESS / PARTIAL_FAILED / FAILED 并记完成时间，否则为 RUNNING。
     */
    int addResult(@Param("id") long id, @Param("success") int success, @Param("failed") int failed,
            @Param("now") LocalDateTime now);
}
