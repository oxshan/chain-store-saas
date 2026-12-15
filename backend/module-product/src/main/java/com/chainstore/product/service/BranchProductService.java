package com.chainstore.product.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.product.dto.BranchLocationRspDTO;
import com.chainstore.product.dto.BranchProductFollowReqDTO;
import com.chainstore.product.dto.BranchProductListRspDTO;
import com.chainstore.product.dto.BranchProductPageReqDTO;
import com.chainstore.product.dto.BranchProductRspDTO;
import com.chainstore.product.dto.BranchProductUpdateReqDTO;
import java.util.List;

/** 门店商品（副本）：店长只能看、改本店的，且只能改同步策略开放的字段。 */
public interface BranchProductService {

    /** 当前员工能管理的分店。 */
    List<BranchLocationRspDTO> locations();

    PageResult<BranchProductListRspDTO> page(BranchProductPageReqDTO req);

    BranchProductRspDTO get(long id);

    BranchProductRspDTO update(long id, BranchProductUpdateReqDTO req);

    /** 恢复跟随总部：移出覆盖字段并立即与总部一致。 */
    BranchProductRspDTO followHq(long id, BranchProductFollowReqDTO req);
}
