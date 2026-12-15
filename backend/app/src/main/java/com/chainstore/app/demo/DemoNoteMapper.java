package com.chainstore.app.demo;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface DemoNoteMapper extends BaseMapper<DemoNote> {

    /** 手写 SQL 同样会被多租户插件加上 merchant_id 条件，不需要也不应该自己写。 */
    @Select("SELECT COUNT(*) FROM sys_demo_note WHERE deleted = 0")
    long countAll();

    @Select("SELECT id FROM sys_demo_note WHERE deleted = 0 AND (title = #{title} OR 1 = 1) ORDER BY id")
    List<Long> idsWithAlwaysTrueOr(@Param("title") String title);

    /** 反例，仅供隔离测试使用：自己写 merchant_id 会被多租户插件拒绝。 */
    @Update("UPDATE sys_demo_note SET merchant_id = #{merchantId} WHERE id = #{id}")
    int moveToMerchant(@Param("id") long id, @Param("merchantId") long merchantId);

    @Update("UPDATE sys_demo_note SET title = #{title} WHERE id = #{id}")
    int renameById(@Param("id") long id, @Param("title") String title);
}
