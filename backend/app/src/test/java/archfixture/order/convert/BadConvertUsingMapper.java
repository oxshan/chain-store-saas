package archfixture.order.convert;

import archfixture.order.mapper.GoodOrderMapper;

/** 违规：convert 层禁止依赖 Mapper。 */
public class BadConvertUsingMapper {

    public Object load(GoodOrderMapper mapper, long id) {
        return mapper.selectById(id);
    }
}
