package archfixture.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;

/** 违规：Mapper 放在模块根包下，不在 mapper 包里。 */
public interface MapperOutsideMapperPackageMapper extends BaseMapper<GoodOrderEntity> {
}
