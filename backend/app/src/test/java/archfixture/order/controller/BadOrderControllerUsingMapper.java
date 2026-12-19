package archfixture.order.controller;

import archfixture.order.mapper.GoodOrderMapper;
import org.springframework.web.bind.annotation.RestController;

/** 违规：Controller 直接依赖 Mapper。 */
@RestController
public class BadOrderControllerUsingMapper {

    private final GoodOrderMapper mapper;

    public BadOrderControllerUsingMapper(GoodOrderMapper mapper) {
        this.mapper = mapper;
    }

    public long count() {
        return mapper.selectCount(null);
    }
}
