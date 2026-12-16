package com.chainstore.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.order.bo.AfterSaleFilterBO;
import com.chainstore.order.bo.AfterSaleLineBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.model.AfterSale;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AfterSaleQueryMapper extends BaseMapper<AfterSale> {
    IPage<AfterSaleRowBO> pageMerchant(IPage<AfterSaleRowBO> page, @Param("query") AfterSaleFilterBO query);

    List<AfterSaleRowBO> listMall(@Param("query") AfterSaleFilterBO query, @Param("limit") int limit);

    AfterSaleRowBO detail(@Param("query") AfterSaleFilterBO query);

    List<AfterSaleLineBO> lines(@Param("ids") List<Long> ids);
}
