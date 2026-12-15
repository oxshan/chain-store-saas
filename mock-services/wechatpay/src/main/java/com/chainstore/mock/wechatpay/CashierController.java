package com.chainstore.mock.wechatpay;

import com.chainstore.mock.wechatpay.PayService.PayResult;
import com.chainstore.mock.wechatpay.PayStore.Order;
import com.chainstore.mock.wechatpay.PayStore.SubMerchant;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * 模拟收银台：H5 下单返回的 {@code h5_url} 打开的页面。显示商户名、金额、订单号，三个按钮：
 *
 * <ul>
 *   <li>支付成功：订单变成 SUCCESS，并推送支付成功通知；</li>
 *   <li>支付失败 / 取消支付：只提示，订单仍是 NOTPAY，不推送通知（微信支付没有失败通知），可以再次支付。</li>
 * </ul>
 *
 * 和真实的 h5_url 一样，可以在后面拼 {@code &redirect_url=…}（需 URL 编码）指定支付后返回的页面。
 */
@RestController
public class CashierController {

    private static final String HTML = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8";

    private final PayStore store;
    private final PayService service;
    private final ApiSupport api;

    public CashierController(PayStore store, PayService service, ApiSupport api) {
        this.store = store;
        this.service = service;
        this.api = api;
    }

    @GetMapping(value = "/cashier", produces = HTML)
    public ResponseEntity<String> cashier(@RequestParam(name = "prepay_id", required = false) String prepayId,
            @RequestParam(name = "redirect_url", required = false) String redirectUrl) {
        Optional<Order> found = prepayId == null ? Optional.empty() : store.findOrderByPrepayId(prepayId);
        if (found.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(result("订单不存在", "支付链接无效，请回到商户页面重新下单。", "fail", null));
        }
        Order order = found.get();
        String back = safeRedirect(redirectUrl);
        if (!"NOTPAY".equals(order.tradeState())) {
            boolean closed = "CLOSED".equals(order.tradeState());
            return ResponseEntity.ok(result(closed ? "订单已关闭" : "订单已支付",
                    closed ? "这笔订单已经关闭，不能再支付。" : "这笔订单已经支付过了。", closed ? "fail" : "ok", back));
        }
        LocalDateTime now = api.now();
        if (order.timeExpire() != null && now.isAfter(order.timeExpire())) {
            return ResponseEntity.ok(result("订单已超过支付时间", "请回到商户页面重新下单。", "fail", back));
        }
        String merchantName = store.findSubMerchant(order.subMchid()).map(SubMerchant::name).orElse(order.subMchid());
        return ResponseEntity.ok(PAGE.replace("{{merchant}}", esc(merchantName))
                .replace("{{yuan}}", yuan(order.total()))
                .replace("{{description}}", esc(order.description()))
                .replace("{{outTradeNo}}", esc(order.outTradeNo()))
                .replace("{{subMchid}}", esc(order.subMchid()))
                .replace("{{prepayId}}", esc(order.prepayId()))
                .replace("{{redirectUrl}}", esc(back == null ? "" : back)));
    }

    @PostMapping(value = "/cashier/pay", produces = HTML)
    public ResponseEntity<String> pay(@RequestParam(name = "prepay_id") String prepayId,
            @RequestParam(name = "redirect_url", required = false) String redirectUrl) {
        String back = safeRedirect(redirectUrl);
        PayResult result = service.pay(prepayId);
        return switch (result) {
            case PAID -> ResponseEntity.ok(result("支付成功", "已通知商户。可以在模拟服务首页查看回调记录。", "ok", back));
            case ALREADY_PAID -> ResponseEntity.ok(result("订单已支付", "这笔订单已经支付过了，没有重复扣款。", "ok", back));
            case CLOSED -> ResponseEntity.ok(result("订单已关闭", "这笔订单已经关闭，不能再支付。", "fail", back));
            case EXPIRED -> ResponseEntity.ok(result("订单已超过支付时间", "请回到商户页面重新下单。", "fail", back));
            case NOT_FOUND -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(result("订单不存在", "支付链接无效，请回到商户页面重新下单。", "fail", null));
        };
    }

    @PostMapping(value = "/cashier/fail", produces = HTML)
    public String fail(@RequestParam(name = "prepay_id") String prepayId,
            @RequestParam(name = "redirect_url", required = false) String redirectUrl) {
        return result("支付失败", "模拟支付失败：订单仍是未支付，商户不会收到通知。可以返回重新支付。", "fail", safeRedirect(redirectUrl),
                "/cashier?prepay_id=" + enc(prepayId) + redirectParam(redirectUrl));
    }

    @PostMapping(value = "/cashier/cancel", produces = HTML)
    public String cancel(@RequestParam(name = "prepay_id") String prepayId,
            @RequestParam(name = "redirect_url", required = false) String redirectUrl) {
        return result("已取消支付", "订单仍是未支付，商户不会收到通知。可以返回重新支付。", "fail", safeRedirect(redirectUrl),
                "/cashier?prepay_id=" + enc(prepayId) + redirectParam(redirectUrl));
    }

    /** 只接受 http / https 的绝对地址，避免 javascript: 之类的地址被渲染成链接。 */
    static String safeRedirect(String redirectUrl) {
        if (redirectUrl == null || redirectUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(redirectUrl.trim());
            boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return http && uri.getHost() != null ? uri.toString() : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static String yuan(long fen) {
        return String.format("%d.%02d", fen / 100, fen % 100);
    }

    private static String redirectParam(String redirectUrl) {
        String safe = safeRedirect(redirectUrl);
        return safe == null ? "" : "&redirect_url=" + enc(safe);
    }

    private static String enc(String text) {
        return java.net.URLEncoder.encode(text, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String esc(String text) {
        return HtmlUtils.htmlEscape(text == null ? "" : text, "UTF-8");
    }

    private static String result(String title, String message, String kind, String back) {
        return result(title, message, kind, back, null);
    }

    private static String result(String title, String message, String kind, String back, String retryUrl) {
        StringBuilder actions = new StringBuilder();
        if (retryUrl != null) {
            actions.append("<a class=\"btn primary\" href=\"").append(esc(retryUrl)).append("\">重新支付</a>");
        }
        if (back != null) {
            actions.append("<a class=\"btn").append(retryUrl == null ? " primary" : "").append("\" href=\"").append(esc(back))
                    .append("\">返回商户</a>");
        }
        return RESULT.replace("{{title}}", esc(title)).replace("{{message}}", esc(message)).replace("{{kind}}", kind)
                .replace("{{mark}}", "ok".equals(kind) ? "✓" : "!").replace("{{actions}}", actions.toString());
    }

    private static final String STYLE = """
            <style>
              body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Helvetica Neue", sans-serif; background: #f6f7f9; color: #1f2329; }
              .bar { background: #fff3cd; color: #7a5b00; font-size: 12px; text-align: center; padding: 6px 12px; }
              .card { box-sizing: border-box; width: calc(100% - 32px); max-width: 420px; margin: 24px auto; background: #fff; border: 1px solid #e5e6eb; border-radius: 8px; padding: 28px 24px; text-align: center; }
              .merchant { font-size: 15px; color: #4e5969; }
              .amount { font-size: 40px; font-weight: 600; margin: 12px 0 4px; font-variant-numeric: tabular-nums; }
              .amount small { font-size: 22px; margin-right: 2px; }
              .desc { font-size: 14px; color: #4e5969; margin-bottom: 20px; }
              dl { text-align: left; margin: 0 0 24px; border-top: 1px solid #f2f3f5; }
              dl div { display: flex; justify-content: space-between; gap: 16px; padding: 10px 0; border-bottom: 1px solid #f2f3f5; font-size: 13px; }
              dt { color: #86909c; white-space: nowrap; } dd { margin: 0; word-break: break-all; text-align: right; }
              .btn { display: block; width: 100%; box-sizing: border-box; height: 44px; line-height: 44px; margin-top: 10px; border: 1px solid #c9cdd4; border-radius: 6px; background: #fff; color: #1f2329; font-size: 16px; cursor: pointer; text-decoration: none; padding: 0; }
              .btn.primary { background: #07c160; border-color: #07c160; color: #fff; }
              .btn.danger { color: #d03050; }
              .mark { width: 56px; height: 56px; line-height: 56px; border-radius: 50%; margin: 0 auto 14px; font-size: 30px; color: #fff; }
              .mark.ok { background: #07c160; } .mark.fail { background: #f5a623; }
              h1 { font-size: 20px; margin: 0 0 8px; } p { font-size: 14px; color: #4e5969; margin: 0 0 14px; }
            </style>
            """;

    private static final String PAGE = """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>模拟收银台</title>
            """ + STYLE + """
            </head>
            <body>
            <div class="bar">微信支付模拟收银台 · 仅用于开发和测试，不会真实扣款</div>
            <div class="card">
              <div class="merchant">{{merchant}}</div>
              <div class="amount"><small>¥</small>{{yuan}}</div>
              <div class="desc">{{description}}</div>
              <dl>
                <div><dt>商户订单号</dt><dd>{{outTradeNo}}</dd></div>
                <div><dt>子商户号</dt><dd>{{subMchid}}</dd></div>
              </dl>
              <form method="post">
                <input type="hidden" name="prepay_id" value="{{prepayId}}">
                <input type="hidden" name="redirect_url" value="{{redirectUrl}}">
                <button class="btn primary" type="submit" formaction="/cashier/pay">支付成功</button>
                <button class="btn danger" type="submit" formaction="/cashier/fail">支付失败</button>
                <button class="btn" type="submit" formaction="/cashier/cancel">取消支付</button>
              </form>
            </div>
            </body>
            </html>
            """;

    private static final String RESULT = """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>{{title}} · 模拟收银台</title>
            """ + STYLE + """
            </head>
            <body>
            <div class="bar">微信支付模拟收银台 · 仅用于开发和测试，不会真实扣款</div>
            <div class="card">
              <div class="mark {{kind}}">{{mark}}</div>
              <h1>{{title}}</h1>
              <p>{{message}}</p>
              {{actions}}
            </div>
            </body>
            </html>
            """;
}
