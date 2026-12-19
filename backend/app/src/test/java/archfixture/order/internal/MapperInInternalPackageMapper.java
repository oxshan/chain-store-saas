package archfixture.order.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;

/** 违规：Mapper 放在已被禁止的 internal 包里（验证历史豁免已彻底移除）。 */
public interface MapperInInternalPackageMapper extends BaseMapper<GoodOrderEntity> {
}
