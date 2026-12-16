package com.chainstore.platform.mapper;

import com.chainstore.platform.internal.Merchant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 子商户号只读查询 Mapper（{@code plat_merchant} 为平台级表）。 */
@Mapper
public interface SubMerchantMapper {

    Merchant selectActiveById(@Param("id") long id);
}
