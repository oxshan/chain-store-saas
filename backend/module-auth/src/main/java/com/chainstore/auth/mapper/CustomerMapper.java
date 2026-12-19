package com.chainstore.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.auth.model.Customer;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CustomerMapper extends BaseMapper<Customer> {

    /**
     * 锁住顾客这一行（事务内）。同一顾客的地址写操作靠它串行化，保证"默认地址唯一"和地址数量上限在并发下也成立。
     *
     * @return 顾客 ID；不存在或已停用为 null
     */
    Long lockById(@Param("id") long id);

    Customer selectByPhone(@Param("phone") String phone);

    int updateProfile(@Param("id") long id,
            @Param("nickname") String nickname,
            @Param("avatarKey") String avatarKey,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    // 以下给 CustomerApi（F8 会员列表）用，SQL 在 resources/mapper/auth/CustomerMapper.xml

    /** 完整手机号对应的顾客 ID。 */
    List<Long> selectIdsByPhone(@Param("phone") String phone);

    /** 按 ID 批量查（只取 id、phone、nickname）。 */
    List<Customer> selectBriefsByIds(@Param("ids") Collection<Long> ids);
}
