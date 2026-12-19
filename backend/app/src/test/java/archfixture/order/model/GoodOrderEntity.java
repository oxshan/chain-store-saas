package archfixture.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;

/** 合规：本模块前缀的表，继承 MerchantEntity。 */
@TableName("ord_order")
public class GoodOrderEntity extends MerchantEntity {
}
