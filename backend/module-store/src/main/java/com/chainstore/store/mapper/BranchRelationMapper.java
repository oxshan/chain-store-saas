package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.model.BranchRelation;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BranchRelationMapper extends BaseMapper<BranchRelation> {

    List<BranchRelation> selectAllActiveAndDetached();

    BranchRelation selectByBranchId(@Param("branchId") long branchId);
}
