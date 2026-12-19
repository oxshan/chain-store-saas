package archfixture.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;
import org.apache.ibatis.annotations.Mapper;

/** 违规：在 mapper 包但类名不以 Mapper 结尾。 */
@Mapper
public interface BadNamedDao extends BaseMapper<GoodOrderEntity> {
}
