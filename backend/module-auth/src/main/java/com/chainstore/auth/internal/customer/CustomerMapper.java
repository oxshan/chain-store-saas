package com.chainstore.auth.internal.customer;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CustomerMapper extends BaseMapper<Customer> {

    /**
     * 锁住顾客这一行（事务内）。同一顾客的地址写操作靠它串行化，保证"默认地址唯一"和地址数量上限在并发下也成立。
     *
     * @return 顾客 ID；不存在或已停用为 null
     */
    @Select("SELECT id FROM auth_customer WHERE id = #{id} AND status = 'ACTIVE' FOR UPDATE")
    Long lockById(@Param("id") long id);

    // 以下给 CustomerApi（F8 会员列表）用，SQL 在 resources/mapper/auth/CustomerMapper.xml

    /** 完整手机号对应的顾客 ID。 */
    List<Long> selectIdsByPhone(@Param("phone") String phone);

    /** 手机号后四位匹配的顾客 ID，按 ID 升序，最多 limit 个。 */
    List<Long> selectIdsByPhoneSuffix(@Param("last4") String last4, @Param("limit") int limit);

    /** 按 ID 批量查（只取 id、phone、nickname）。 */
    List<Customer> selectBriefsByIds(@Param("ids") Collection<Long> ids);
}
