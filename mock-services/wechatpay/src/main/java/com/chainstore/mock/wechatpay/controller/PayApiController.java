package com.chainstore.mock.wechatpay.controller;

import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import com.chainstore.mock.wechatpay.service.ApiException;
import com.chainstore.mock.wechatpay.service.PayService;
import com.chainstore.mock.wechatpay.service.WechatPayAuthService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 仿微信支付 APIv3 服务商模式的接口。路径、字段与官方一致，换成真实微信只需要改 base URL、商户号和证书。
 *
 * <ul>
 *   <li>{@code POST /v3/pay/partner/transactions/h5}：H5 下单，返回 {@code h5_url}（模拟收银台地址）；</li>
 *   <li>{@code POST /v3/pay/partner/transactions/jsapi}：JSAPI 下单，返回 {@code prepay_id}；</li>
 *   <li>{@code GET /v3/pay/partner/transactions/out-trade-no/{out_trade_no}}：商户订单号查询订单；</li>
 *   <li>{@code POST /v3/pay/partner/transactions/out-trade-no/{out_trade_no}/close}：关闭订单；</li>
 *   <li>{@code POST /v3/refund/domestic/refunds}：申请退款；</li>
 *   <li>{@code GET /v3/refund/domestic/refunds/{out_refund_no}}：查询单笔退款；</li>
 *   <li>{@code POST /mock/v1/sub-merchants}：分配子商户号（模拟专用，微信没有这个接口）。</li>
 * </ul>
 *
 * 所有请求都要带 {@code Authorization: WECHATPAY2-SHA256-RSA2048 …}，所有应答都带平台签名。
 */
@RestController
public class PayApiController {

    private final WechatPayAuthService auth;
    private final PayService service;
    private final WechatPayProperties properties;
    private final JsonMapper json;

    public PayApiController(WechatPayAuthService auth, PayService service, WechatPayProperties properties, JsonMapper json) {
        this.auth = auth;
        this.service = service;
        this.properties = properties;
        this.json = json;
    }

    @PostMapping("/v3/pay/partner/transactions/h5")
    public ResponseEntity<byte[]> h5(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> auth.respond(HttpStatus.OK, service.prepayH5(parse(body))));
    }

    @PostMapping("/v3/pay/partner/transactions/jsapi")
    public ResponseEntity<byte[]> jsapi(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> auth.respond(HttpStatus.OK, service.prepayJsapi(parse(body))));
    }

    @GetMapping("/v3/pay/partner/transactions/out-trade-no/{outTradeNo}")
    public ResponseEntity<byte[]> query(HttpServletRequest request, @PathVariable String outTradeNo,
            @RequestParam(name = "sp_mchid", required = false) String spMchid,
            @RequestParam(name = "sub_mchid", required = false) String subMchid) {
        return handle(request, null, () -> auth.respond(HttpStatus.OK, service.queryOrderView(spMchid, subMchid, outTradeNo)));
    }

    @PostMapping("/v3/pay/partner/transactions/out-trade-no/{outTradeNo}/close")
    public ResponseEntity<byte[]> close(HttpServletRequest request, @PathVariable String outTradeNo,
            @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> {
            service.close(outTradeNo, parse(body));
            return auth.respond(HttpStatus.NO_CONTENT, null);
        });
    }

    @PostMapping("/v3/refund/domestic/refunds")
    public ResponseEntity<byte[]> refund(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> auth.respond(HttpStatus.OK, service.refund(properties.spMchid(), parse(body))));
    }

    @GetMapping("/v3/refund/domestic/refunds/{outRefundNo}")
    public ResponseEntity<byte[]> queryRefund(HttpServletRequest request, @PathVariable String outRefundNo,
            @RequestParam(name = "sub_mchid", required = false) String subMchid) {
        return handle(request, null, () -> auth.respond(HttpStatus.OK,
                service.queryRefundView(properties.spMchid(), subMchid, outRefundNo)));
    }

    /** 模拟专用：分配子商户号。请求体 {@code {"name":"商户名","sub_mchid":"可选，指定要登记的子商户号"}}。 */
    @PostMapping("/mock/v1/sub-merchants")
    public ResponseEntity<byte[]> createSubMerchant(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> auth.respond(HttpStatus.OK, service.createSubMerchantView(parse(body))));
    }

    /** 先验签再处理；任何 {@link ApiException} 都转成微信支付风格的错误应答。 */
    private ResponseEntity<byte[]> handle(HttpServletRequest request, byte[] body, Supplier<ResponseEntity<byte[]>> action) {
        try {
            auth.authenticate(request, body == null ? new byte[0] : body);
            return action.get();
        } catch (ApiException e) {
            return auth.error(e);
        }
    }

    private JsonNode parse(byte[] body) {
        if (body == null || body.length == 0) {
            throw ApiException.paramError("请求体不能为空");
        }
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException e) {
            throw ApiException.paramError("请求体不是合法的 JSON");
        }
        if (root == null || !root.isObject()) {
            throw ApiException.paramError("请求体必须是 JSON 对象");
        }
        return root;
    }
}
