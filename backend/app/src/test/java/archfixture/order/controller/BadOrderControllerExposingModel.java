package archfixture.order.controller;

import archfixture.order.model.GoodOrderEntity;
import com.chainstore.common.web.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.RestController;

/** 违规：Controller 公共方法入参和泛型返回值暴露了 model 实体。 */
@RestController
public class BadOrderControllerExposingModel {

    public ApiResponse<GoodOrderEntity> detail(long id) {
        return ApiResponse.ok(new GoodOrderEntity());
    }

    public ApiResponse<Void> batch(List<GoodOrderEntity> items) {
        return ApiResponse.ok();
    }
}
