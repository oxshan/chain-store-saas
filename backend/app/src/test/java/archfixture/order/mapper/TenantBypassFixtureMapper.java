package archfixture.order.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;
import java.util.List;

/** 多租户插件绕过检查的测试样例：白名单是 {@code allowedCrossMerchantRead}。 */
public interface TenantBypassFixtureMapper extends BaseMapper<GoodOrderEntity> {

    /** 合规：在（测试用的）白名单里 */
    @InterceptorIgnore(tenantLine = "true")
    List<GoodOrderEntity> allowedCrossMerchantRead();

    /** 违规：跳过多租户插件但不在白名单里 */
    @InterceptorIgnore(tenantLine = "true")
    List<GoodOrderEntity> notWhitelisted();

    /** 违规：换成 "on" 同样会被 MyBatis-Plus 当作开启 */
    @InterceptorIgnore(tenantLine = "on")
    List<GoodOrderEntity> sneakyOn();

    /** 合规：显式关闭，不跳过 */
    @InterceptorIgnore(tenantLine = "false")
    List<GoodOrderEntity> tenantLineExplicitlyOff();

    /** 合规：只忽略别的插件，多租户照常生效 */
    @InterceptorIgnore(blockAttack = "true")
    List<GoodOrderEntity> otherInterceptorOnly();
}
