package archfixture.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;
import org.apache.ibatis.annotations.Mapper;

/** 合规：Mapper 在本模块的 mapper 包里且以 Mapper 结尾，不使用 SQL 注解。 */
@Mapper
public interface GoodOrderMapper extends BaseMapper<GoodOrderEntity> {
}
