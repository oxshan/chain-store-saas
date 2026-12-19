package archfixture.order.mq;

import archfixture.order.mapper.GoodOrderMapper;

/** 合规：本模块 mq 层允许依赖本模块 Mapper。 */
public class GoodOrderConsumer {

    private final GoodOrderMapper mapper;

    public GoodOrderConsumer(GoodOrderMapper mapper) {
        this.mapper = mapper;
    }

    public Object onMessage(long id) {
        return mapper.selectById(id);
    }
}
