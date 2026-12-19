package archfixture.order.mapperlike;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;

/** 违规：包名只是以 mapper 开头（mapperlike），不是 mapper 包。 */
public interface MapperInLookalikePackageMapper extends BaseMapper<GoodOrderEntity> {
}
