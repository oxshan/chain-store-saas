package com.chainstore.mock.wechatpay;

import com.chainstore.mock.wechatpay.ApiSupport.ApiException;
import com.chainstore.mock.wechatpay.PayStore.Order;
import com.chainstore.mock.wechatpay.PayStore.SubMerchant;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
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

    private final ApiSupport api;
    private final PayService service;
    private final WechatPayProperties properties;
    private final JsonMapper json;

    public PayApiController(ApiSupport api, PayService service, WechatPayProperties properties, JsonMapper json) {
        this.api = api;
        this.service = service;
        this.properties = properties;
        this.json = json;
    }

    @PostMapping("/v3/pay/partner/transactions/h5")
    public ResponseEntity<byte[]> h5(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> {
            Order order = service.prepay(PayService.TRADE_TYPE_H5, parse(body));
            return api.respond(HttpStatus.OK, Map.of("h5_url", service.cashierUrl(order)));
        });
    }

    @PostMapping("/v3/pay/partner/transactions/jsapi")
    public ResponseEntity<byte[]> jsapi(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> {
            Order order = service.prepay(PayService.TRADE_TYPE_JSAPI, parse(body));
            return api.respond(HttpStatus.OK, Map.of("prepay_id", order.prepayId()));
        });
    }

    @GetMapping("/v3/pay/partner/transactions/out-trade-no/{outTradeNo}")
    public ResponseEntity<byte[]> query(HttpServletRequest request, @PathVariable String outTradeNo,
            @RequestParam(name = "sp_mchid", required = false) String spMchid,
            @RequestParam(name = "sub_mchid", required = false) String subMchid) {
        return handle(request, null, () -> {
            requireMerchants(spMchid, subMchid);
            return api.respond(HttpStatus.OK, service.orderView(service.requireOrder(spMchid, subMchid, outTradeNo)));
        });
    }

    @PostMapping("/v3/pay/partner/transactions/out-trade-no/{outTradeNo}/close")
    public ResponseEntity<byte[]> close(HttpServletRequest request, @PathVariable String outTradeNo,
            @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> {
            JsonNode root = parse(body);
            String spMchid = ApiSupport.requiredText(root, "sp_mchid", 32);
            String subMchid = ApiSupport.requiredText(root, "sub_mchid", 32);
            requireMerchants(spMchid, subMchid);
            service.close(spMchid, subMchid, outTradeNo);
            return api.respond(HttpStatus.NO_CONTENT, null);
        });
    }

    @PostMapping("/v3/refund/domestic/refunds")
    public ResponseEntity<byte[]> refund(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> api.respond(HttpStatus.OK,
                service.refundView(service.refund(properties.spMchid(), parse(body)))));
    }

    @GetMapping("/v3/refund/domestic/refunds/{outRefundNo}")
    public ResponseEntity<byte[]> queryRefund(HttpServletRequest request, @PathVariable String outRefundNo,
            @RequestParam(name = "sub_mchid", required = false) String subMchid) {
        return handle(request, null, () -> {
            if (subMchid == null || subMchid.isBlank()) {
                throw ApiSupport.paramError("缺少参数 sub_mchid");
            }
            return api.respond(HttpStatus.OK, service.refundView(service.requireRefund(properties.spMchid(), subMchid, outRefundNo)));
        });
    }

    /** 模拟专用：分配子商户号。请求体 {@code {"name":"商户名","sub_mchid":"可选，指定要登记的子商户号"}}。 */
    @PostMapping("/mock/v1/sub-merchants")
    public ResponseEntity<byte[]> createSubMerchant(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return handle(request, body, () -> {
            JsonNode root = parse(body);
            SubMerchant created = service.createSubMerchant(ApiSupport.optionalText(root, "sub_mchid", 32),
                    ApiSupport.optionalText(root, "name", 64));
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("sub_mchid", created.subMchid());
            view.put("name", created.name());
            view.put("create_time", ApiSupport.rfc3339(created.createdAt()));
            return api.respond(HttpStatus.OK, view);
        });
    }

    /** 先验签再处理；任何 {@link ApiException} 都转成微信支付风格的错误应答。 */
    private ResponseEntity<byte[]> handle(HttpServletRequest request, byte[] body, Supplier<ResponseEntity<byte[]>> action) {
        try {
            api.authenticate(request, body == null ? new byte[0] : body);
            return action.get();
        } catch (ApiException e) {
            return api.error(e);
        }
    }

    private void requireMerchants(String spMchid, String subMchid) {
        if (spMchid == null || spMchid.isBlank()) {
            throw ApiSupport.paramError("缺少参数 sp_mchid");
        }
        if (subMchid == null || subMchid.isBlank()) {
            throw ApiSupport.paramError("缺少参数 sub_mchid");
        }
        if (!properties.spMchid().equals(spMchid)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MCH_NOT_EXISTS", "商户号 " + spMchid + " 不存在");
        }
    }

    private JsonNode parse(byte[] body) {
        if (body == null || body.length == 0) {
            throw ApiSupport.paramError("请求体不能为空");
        }
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException e) {
            throw ApiSupport.paramError("请求体不是合法的 JSON");
        }
        if (root == null || !root.isObject()) {
            throw ApiSupport.paramError("请求体必须是 JSON 对象");
        }
        return root;
    }
}
