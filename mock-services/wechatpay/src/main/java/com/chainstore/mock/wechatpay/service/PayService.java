package com.chainstore.mock.wechatpay.service;

import com.chainstore.mock.wechatpay.dto.CashierOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.PayOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.PayRefundRspDTO;
import com.chainstore.mock.wechatpay.dto.SubMerchantRspDTO;
import com.chainstore.mock.wechatpay.enums.PayResult;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * 业务规则：下单、查单、关单、收银台支付、退款。字段和错误码按微信支付 APIv3 服务商模式的官方文档。
 *
 * <p>与真实微信不同的地方（只为了本地能跑）：{@code notify_url} 允许 http 和内网地址。
 */
public interface PayService {

    String TRADE_TYPE_H5 = "MWEB";
    String TRADE_TYPE_JSAPI = "JSAPI";
    int MAX_LIST_SIZE = 200;

    /**
     * 分配子商户号。{@code requested} 为空时生成一个 10 位数字的；不为空时登记这个指定的值
     * （用来给已有的占位值补登记），已登记过则原样返回。
     */
    SubMerchantRspDTO createSubMerchant(String requested, String name);

    /** 分配子商户号并返回 API 应答报文。 */
    Map<String, Object> createSubMerchantView(JsonNode body);

    List<SubMerchantRspDTO> recentSubMerchants();

    /** H5 下单，返回含 {@code h5_url} 的应答报文。 */
    Map<String, Object> prepayH5(JsonNode body);

    /** JSAPI 下单，返回含 {@code prepay_id} 的应答报文。 */
    Map<String, Object> prepayJsapi(JsonNode body);

    /** 商户订单号查询订单，返回 API 应答报文。 */
    Map<String, Object> queryOrderView(String spMchid, String subMchid, String outTradeNo);

    /** 关闭订单。 */
    void close(String outTradeNo, JsonNode body);

    /** 收银台查询待支付订单信息。 */
    Optional<CashierOrderRspDTO> findCashierOrder(String prepayId);

    /** 收银台点「支付成功」：未支付 → 支付成功，并生成支付成功通知。重复点击只生效一次。 */
    PayResult pay(String prepayId);

    /** 申请退款：受理后是 PROCESSING，稍后由后台任务变成 SUCCESS 并通知。同一商户退款单号只退一笔。 */
    Map<String, Object> refund(String spMchid, JsonNode body);

    /** 查询单笔退款，返回 API 应答报文。 */
    Map<String, Object> queryRefundView(String spMchid, String subMchid, String outRefundNo);

    /** 后台任务：把到时间的"处理中"退款变成退款成功，并生成退款结果通知（申请时传了 notify_url 才有）。 */
    int settleRefunds();

    List<PayOrderRspDTO> recentOrders();

    List<PayRefundRspDTO> recentRefunds();
}
