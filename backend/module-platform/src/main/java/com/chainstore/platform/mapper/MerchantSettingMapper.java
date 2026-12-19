package com.chainstore.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.platform.model.MerchantSetting;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 商户配置。自定义 SQL 在 {@code resources/mapper/platform/MerchantSettingMapper.xml}。 */
@Mapper
public interface MerchantSettingMapper extends BaseMapper<MerchantSetting> {

    /**
     * 缺失时补建默认配置（{@code INSERT ... ON DUPLICATE KEY UPDATE merchant_id = merchant_id}）：
     * 并发补建时走 X 锁串行化，不覆盖已有配置，也避免普通 INSERT 撞主键留 S 锁后与后续当前读死锁。
     */
    int insertDefaultIfAbsent(MerchantSetting setting);

    /** 当前读（FOR SHARE）：并发补建后读胜出方已提交的行，不受调用方事务读快照影响。 */
    MerchantSetting selectByIdForShare(@Param("merchantId") long merchantId);
}
