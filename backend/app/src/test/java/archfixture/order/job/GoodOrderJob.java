package archfixture.order.job;

import archfixture.order.mapper.GoodOrderMapper;

/** 合规：本模块 job 层允许依赖本模块 Mapper。 */
public class GoodOrderJob {

    private final GoodOrderMapper mapper;

    public GoodOrderJob(GoodOrderMapper mapper) {
        this.mapper = mapper;
    }

    public Object run(long id) {
        return mapper.selectById(id);
    }
}
