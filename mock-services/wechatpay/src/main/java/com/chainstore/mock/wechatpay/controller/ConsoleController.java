package com.chainstore.mock.wechatpay.controller;

import com.chainstore.mock.wechatpay.dto.NotificationRspDTO;
import com.chainstore.mock.wechatpay.dto.NotifyAttemptRspDTO;
import com.chainstore.mock.wechatpay.dto.PayOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.PayRefundRspDTO;
import com.chainstore.mock.wechatpay.dto.SubMerchantRspDTO;
import com.chainstore.mock.wechatpay.service.ApiException;
import com.chainstore.mock.wechatpay.service.NotificationService;
import com.chainstore.mock.wechatpay.service.PayService;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * 首页：订单、退款、回调记录（每次推送的请求、应答、是否成功）、子商户；可以重发回调、登记子商户。
 * 页面上的操作不需要签名：模拟服务只用于开发和测试环境，不要暴露到公网。
 */
@RestController
public class ConsoleController {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private final PayService service;
    private final NotificationService notifications;

    public ConsoleController(PayService service, NotificationService notifications) {
        this.service = service;
        this.notifications = notifications;
    }

    @GetMapping(value = "/", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    public String index(@RequestParam(required = false) String msg) {
        List<SubMerchantRspDTO> merchants = service.recentSubMerchants();
        Map<String, String> names = new HashMap<>();
        merchants.forEach(m -> names.put(m.getSubMchid(), m.getName()));
        List<PayOrderRspDTO> orders = service.recentOrders();
        List<PayRefundRspDTO> refunds = service.recentRefunds();
        List<NotificationRspDTO> notificationList = notifications.recent();

        StringBuilder orderRows = new StringBuilder();
        for (PayOrderRspDTO o : orders) {
            orderRows.append("<tr><td>").append(merchant(names, o.getSubMchid()))
                    .append("</td><td class=\"mono\">").append(esc(o.getOutTradeNo()))
                    .append("<div class=\"sub\">").append(esc(o.getDescription())).append("</div>")
                    .append("</td><td class=\"num\">¥").append(CashierController.yuan(o.getTotalAmount()));
            if (o.getRefundedAmount() > 0) {
                orderRows.append("<div class=\"sub\">已退 ¥").append(CashierController.yuan(o.getRefundedAmount())).append("</div>");
            }
            orderRows.append("</td><td>").append(badge(o.getTradeState())).append("<div class=\"sub\">").append(esc(o.getTradeType())).append("</div>")
                    .append("</td><td class=\"mono\">").append(esc(o.getTransactionId() == null ? "—" : o.getTransactionId()))
                    .append("</td><td class=\"time\">").append(time(o.getCreatedAt()))
                    .append("</td><td>");
            if ("NOTPAY".equals(o.getTradeState())) {
                orderRows.append("<a class=\"link\" target=\"_blank\" href=\"/cashier?prepay_id=").append(esc(o.getPrepayId())).append("\">打开收银台</a>");
            }
            orderRows.append("</td></tr>\n");
        }
        if (orders.isEmpty()) {
            orderRows.append(empty(7, "还没有订单"));
        }

        StringBuilder refundRows = new StringBuilder();
        for (PayRefundRspDTO r : refunds) {
            refundRows.append("<tr><td>").append(merchant(names, r.getSubMchid()))
                    .append("</td><td class=\"mono\">").append(esc(r.getOutRefundNo()))
                    .append("<div class=\"sub\">").append(esc(r.getReason() == null ? "" : r.getReason())).append("</div>")
                    .append("</td><td class=\"mono\">").append(esc(r.getOutTradeNo()))
                    .append("</td><td class=\"num\">¥").append(CashierController.yuan(r.getRefundAmount()))
                    .append("<div class=\"sub\">订单 ¥").append(CashierController.yuan(r.getTotalAmount())).append("</div>")
                    .append("</td><td>").append(badge(r.getStatus()))
                    .append("</td><td class=\"time\">").append(time(r.getCreatedAt()))
                    // 退款异常（ABNORMAL / CLOSED）这一期不模拟，先留出按钮位置
                    .append("</td><td><button class=\"small\" type=\"button\" disabled title=\"这一期不模拟退款异常\">模拟退款异常</button></td></tr>\n");
        }
        if (refunds.isEmpty()) {
            refundRows.append(empty(7, "还没有退款"));
        }

        StringBuilder notifyRows = new StringBuilder();
        for (NotificationRspDTO n : notificationList) {
            List<NotifyAttemptRspDTO> attempts = notifications.attempts(n.getId());
            notifyRows.append("<tr><td>").append(esc(n.getEventType())).append("<div class=\"sub\">").append(merchant(names, n.getSubMchid())).append("</div>")
                    .append("</td><td class=\"mono\">").append(esc(n.getBizNo()))
                    .append("</td><td>").append(badge(n.getStatus()));
            if ("PENDING".equals(n.getStatus()) && n.getNextAttemptAt() != null) {
                notifyRows.append("<div class=\"sub\">下次 ").append(time(n.getNextAttemptAt())).append("</div>");
            }
            notifyRows.append("</td><td class=\"num\">").append(attempts.size())
                    .append("</td><td class=\"time\">").append(time(n.getCreatedAt()))
                    .append("</td><td><details><summary>查看 ").append(attempts.size()).append(" 次推送</summary>")
                    .append("<div class=\"label\">通知报文（每次推送都一样）</div><pre>").append(esc(n.getBody())).append("</pre>")
                    .append("<div class=\"label\">resource 解密后的内容</div><pre>").append(esc(n.getPlainResource())).append("</pre>");
            for (int i = 0; i < attempts.size(); i++) {
                NotifyAttemptRspDTO a = attempts.get(i);
                notifyRows.append("<div class=\"label\">第 ").append(i + 1).append(" 次 · ").append(time(a.getCreatedAt()))
                        .append(a.isManual() ? " · 手动重发" : " · 自动").append(" · ").append(a.getDurationMs()).append(" ms · ")
                        .append(a.isSuccess() ? "<span class=\"ok\">成功</span>" : "<span class=\"bad\">失败</span>")
                        .append("</div><pre>").append(esc(a.getRequestHeaders())).append("\n→ ")
                        .append(a.getResponseStatus() != null ? "HTTP " + a.getResponseStatus() : esc(a.getError()))
                        .append(a.getResponseBody() == null || a.getResponseBody().isEmpty() ? "" : "\n" + esc(a.getResponseBody()))
                        .append("</pre>");
            }
            notifyRows.append("</details></td><td><form method=\"post\" action=\"/console/notifications/").append(esc(n.getNotifyId()))
                    .append("/resend\"><button class=\"small\" type=\"submit\">重发回调</button></form></td></tr>\n");
        }
        if (notificationList.isEmpty()) {
            notifyRows.append(empty(7, "还没有回调"));
        }

        StringBuilder merchantRows = new StringBuilder();
        for (SubMerchantRspDTO m : merchants) {
            merchantRows.append("<tr><td class=\"mono\">").append(esc(m.getSubMchid())).append("</td><td>").append(esc(m.getName()))
                    .append("</td><td class=\"time\">").append(time(m.getCreatedAt())).append("</td></tr>\n");
        }
        if (merchants.isEmpty()) {
            merchantRows.append(empty(3, "还没有子商户"));
        }

        return PAGE.replace("{{msg}}", msg == null || msg.isBlank() ? "" : "<div class=\"msg\">" + esc(msg) + "</div>")
                .replace("{{orderRows}}", orderRows).replace("{{refundRows}}", refundRows)
                .replace("{{notifyRows}}", notifyRows).replace("{{merchantRows}}", merchantRows);
    }

    @PostMapping("/console/notifications/{notifyId}/resend")
    public ResponseEntity<Void> resend(@PathVariable String notifyId) {
        Optional<Boolean> result = notifications.resend(notifyId);
        return redirect(result.map(ok -> ok ? "已重发，对方应答成功" : "已重发，对方应答失败（详见推送记录）").orElse("通知不存在"));
    }

    @PostMapping("/console/sub-merchants")
    public ResponseEntity<Void> createSubMerchant(@RequestParam(required = false) String name,
            @RequestParam(name = "sub_mchid", required = false) String subMchid) {
        try {
            SubMerchantRspDTO created = service.createSubMerchant(subMchid, name);
            return redirect("子商户号 " + created.getSubMchid() + " 已登记");
        } catch (ApiException e) {
            return redirect("登记失败：" + e.getMessage());
        }
    }

    private static ResponseEntity<Void> redirect(String msg) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER)
                .location(URI.create("/?msg=" + URLEncoder.encode(msg, StandardCharsets.UTF_8))).build();
    }

    private static String merchant(Map<String, String> names, String subMchid) {
        String name = names.get(subMchid);
        return (name == null ? "" : esc(name) + " ") + "<span class=\"sub mono\">" + esc(subMchid) + "</span>";
    }

    private static String badge(String status) {
        String kind = switch (status) {
            case "SUCCESS" -> "ok";
            case "NOTPAY", "PENDING", "PROCESSING" -> "wait";
            case "REFUND" -> "info";
            default -> "bad";
        };
        String text = switch (status) {
            case "NOTPAY" -> "未支付";
            case "SUCCESS" -> "成功";
            case "REFUND" -> "转入退款";
            case "CLOSED" -> "已关闭";
            case "PROCESSING" -> "处理中";
            case "PENDING" -> "待推送 / 重试中";
            case "FAILED" -> "重试用完";
            default -> status;
        };
        return "<span class=\"badge " + kind + "\">" + text + "</span> <span class=\"sub mono\">" + esc(status) + "</span>";
    }

    private static String empty(int columns, String text) {
        return "<tr><td colspan=\"" + columns + "\" class=\"empty\">" + text + "</td></tr>\n";
    }

    private static String time(LocalDateTime time) {
        return time == null ? "" : time.format(TIME);
    }

    private static String esc(String text) {
        return HtmlUtils.htmlEscape(text == null ? "" : text, "UTF-8");
    }

    private static final String PAGE = """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>微信支付模拟服务</title>
            <style>
              body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Helvetica Neue", sans-serif; background: #f6f7f9; color: #1f2329; }
              header { background: #fff; border-bottom: 1px solid #e5e6eb; padding: 16px 24px; }
              h1 { margin: 0 0 4px; font-size: 18px; }
              header p { margin: 0; font-size: 13px; color: #86909c; }
              main { padding: 8px 24px 32px; }
              h2 { font-size: 15px; margin: 24px 0 8px; }
              h2 small { font-weight: 400; color: #86909c; font-size: 12px; margin-left: 8px; }
              .msg { margin-top: 16px; padding: 10px 12px; background: #e8f3ff; border: 1px solid #bedaff; border-radius: 4px; font-size: 14px; }
              .scroll { overflow-x: auto; }
              table { width: 100%; border-collapse: collapse; background: #fff; border: 1px solid #e5e6eb; }
              th, td { text-align: left; padding: 9px 12px; border-bottom: 1px solid #f2f3f5; font-size: 13px; vertical-align: top; }
              th { background: #f7f8fa; font-weight: 600; color: #4e5969; white-space: nowrap; }
              td.num, th.num { text-align: right; white-space: nowrap; font-variant-numeric: tabular-nums; }
              td.time { white-space: nowrap; font-variant-numeric: tabular-nums; color: #4e5969; }
              td.empty { text-align: center; color: #86909c; padding: 28px 0; }
              .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
              .sub { color: #86909c; font-size: 12px; }
              .badge { display: inline-block; padding: 1px 8px; border-radius: 10px; font-size: 12px; white-space: nowrap; }
              .badge.ok { background: #e8ffea; color: #00801c; } .badge.wait { background: #fff7e8; color: #a35a00; }
              .badge.info { background: #e8f3ff; color: #0e52b8; } .badge.bad { background: #ffece8; color: #b71d1d; }
              .ok { color: #00801c; } .bad { color: #b71d1d; }
              button, input { font: inherit; }
              button { height: 32px; padding: 0 14px; border: 0; border-radius: 4px; background: #1664ff; color: #fff; font-size: 14px; cursor: pointer; }
              button.small { height: 26px; padding: 0 10px; font-size: 12px; white-space: nowrap; }
              button:disabled { background: #f2f3f5; color: #a9aeb8; cursor: not-allowed; }
              input[type=text] { height: 32px; padding: 0 10px; border: 1px solid #c9cdd4; border-radius: 4px; font-size: 14px; width: 200px; box-sizing: border-box; }
              form.inline { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; margin-bottom: 8px; }
              a.link { color: #1664ff; text-decoration: none; white-space: nowrap; }
              details summary { cursor: pointer; color: #1664ff; white-space: nowrap; }
              .label { margin-top: 10px; font-size: 12px; color: #4e5969; }
              pre { margin: 4px 0 0; padding: 8px 10px; background: #f7f8fa; border: 1px solid #e5e6eb; border-radius: 4px; font-size: 12px; white-space: pre-wrap; word-break: break-all; max-width: 640px; }
            </style>
            </head>
            <body>
            <header>
              <h1>微信支付模拟服务</h1>
              <p>仿微信支付 APIv3 服务商模式。这里的订单、退款、回调都是模拟的，仅用于开发和测试，不会真实扣款。最多显示最近 200 条，每 5 秒自动刷新。</p>
            </header>
            <main>
              {{msg}}
              <h2>订单</h2>
              <div class="scroll"><table>
                <thead><tr><th>商户</th><th>商户订单号</th><th class="num">金额</th><th>状态</th><th>微信支付订单号</th><th>下单时间</th><th>操作</th></tr></thead>
                <tbody>
            {{orderRows}}    </tbody>
              </table></div>

              <h2>退款</h2>
              <div class="scroll"><table>
                <thead><tr><th>商户</th><th>商户退款单号</th><th>商户订单号</th><th class="num">退款金额</th><th>状态</th><th>申请时间</th><th>操作</th></tr></thead>
                <tbody>
            {{refundRows}}    </tbody>
              </table></div>

              <h2>回调记录<small>对方应答 200 / 204 算成功；失败后按 15s / 15s / 30s / 3m / 10m … 自动重试</small></h2>
              <div class="scroll"><table>
                <thead><tr><th>通知类型</th><th>单号</th><th>状态</th><th class="num">推送次数</th><th>创建时间</th><th>请求与应答</th><th>操作</th></tr></thead>
                <tbody>
            {{notifyRows}}    </tbody>
              </table></div>

              <h2>子商户<small>下单用的 sub_mchid 必须先在这里登记（或调用 POST /mock/v1/sub-merchants）</small></h2>
              <form class="inline" method="post" action="/console/sub-merchants">
                <input type="text" name="name" placeholder="商户名" maxlength="64" autocomplete="off">
                <input type="text" name="sub_mchid" placeholder="子商户号（不填则自动生成）" maxlength="32" autocomplete="off" style="width: 240px">
                <button type="submit">登记子商户</button>
              </form>
              <div class="scroll"><table>
                <thead><tr><th>子商户号</th><th>商户名</th><th>登记时间</th></tr></thead>
                <tbody>
            {{merchantRows}}    </tbody>
              </table></div>
            </main>
            <script>
              // 正在输入或展开了推送详情时不刷新，避免打断操作
              setInterval(function () {
                var active = document.activeElement;
                if (active && active.tagName === 'INPUT') return;
                if (document.querySelector('details[open]')) return;
                if (location.search) { location.replace('/'); } else { location.reload(); }
              }, 5000);
            </script>
            </body>
            </html>
            """;
}
