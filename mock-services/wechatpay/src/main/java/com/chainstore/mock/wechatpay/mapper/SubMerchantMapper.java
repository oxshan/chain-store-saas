package com.chainstore.mock.wechatpay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.wechatpay.model.SubMerchant;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface SubMerchantMapper extends BaseMapper<SubMerchant> {

    SubMerchant selectBySubMchid(@Param("subMchid") String subMchid);

    List<SubMerchant> selectRecent(@Param("limit") int limit);
}
