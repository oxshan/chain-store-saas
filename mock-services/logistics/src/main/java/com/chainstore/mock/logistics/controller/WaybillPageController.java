package com.chainstore.mock.logistics.controller;

import com.chainstore.mock.logistics.bo.AdvanceResultBO;
import com.chainstore.mock.logistics.bo.PushLogDetailBO;
import com.chainstore.mock.logistics.bo.WaybillPageBO;
import com.chainstore.mock.logistics.bo.WaybillPageDetailBO;
import com.chainstore.mock.logistics.bo.WaybillTracePageBO;
import com.chainstore.mock.logistics.config.LogisticsProperties;
import com.chainstore.mock.logistics.enums.TrackState;
import com.chainstore.mock.logistics.service.PushService;
import com.chainstore.mock.logistics.service.WaybillService;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 网页：左边是运单列表（公司、单号、当前状态、订阅回调地址），右边是选中运单的轨迹明细、手动推进、
 * 自动推进开关、重发推送和推送记录。操作用表单 POST，完成后跳回首页。
 */
@RestController
public class WaybillPageController {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter SHORT_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    /** 常见快递公司的名称，只用于页面展示；其他编码原样显示。 */
    private static final Map<String, String> COMPANY_NAMES = Map.ofEntries(
            Map.entry("shunfeng", "顺丰速运"), Map.entry("jd", "京东物流"), Map.entry("zhongtong", "中通快递"),
            Map.entry("yuantong", "圆通速递"), Map.entry("yunda", "韵达快递"), Map.entry("shentong", "申通快递"),
            Map.entry("ems", "EMS"), Map.entry("youzhengguonei", "邮政快递包裹"), Map.entry("jtexpress", "极兔速递"),
            Map.entry("debangkuaidi", "德邦快递"));

    private static final Map<String, String> TRIGGER_NAMES = Map.of(
            PushService.TRIGGER_SUBSCRIBE, "订阅后首次", PushService.TRIGGER_AUTO, "自动推进",
            PushService.TRIGGER_MANUAL, "手动推进", PushService.TRIGGER_RESEND, "手动重发");

    private final WaybillService waybills;
    private final PushService pushes;
    private final LogisticsProperties properties;

    public WaybillPageController(WaybillService waybills, PushService pushes, LogisticsProperties properties) {
        this.waybills = waybills;
        this.pushes = pushes;
        this.properties = properties;
    }

    @GetMapping(value = "/", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    public String page(@RequestParam(required = false) Long id, @RequestParam(required = false) String q,
            @RequestParam(required = false) String notice) {
        String keyword = q == null ? "" : q.trim();
        List<WaybillPageBO> list = waybills.recentForPage(keyword, WaybillService.MAX_LIST_SIZE);
        Optional<WaybillPageDetailBO> selected = id == null ? Optional.empty() : waybills.findPageDetail(id);

        StringBuilder rows = new StringBuilder();
        for (WaybillPageBO w : list) {
            boolean active = selected.isPresent() && selected.get().getWaybill().getId().equals(w.getId());
            rows.append("<tr class=\"").append(active ? "active" : "").append("\"><td>").append(esc(companyName(w.getCom())))
                    .append("</td><td class=\"mono\"><a href=\"").append(esc(link(w.getId(), keyword, null))).append("\">")
                    .append(esc(w.getNum())).append("</a></td><td>").append(badge(w.getState()))
                    .append("</td><td class=\"url\">").append(w.isSubscribed() ? esc(w.getCallbackUrl()) : "<span class=\"muted\">未订阅</span>")
                    .append("</td><td class=\"nowrap\">").append(autoText(w))
                    .append("</td></tr>\n");
        }
        if (list.isEmpty()) {
            rows.append("<tr><td colspan=\"5\" class=\"empty\">")
                    .append(keyword.isEmpty() ? "还没有运单。后端订阅或实时查询某个运单后，它会出现在这里" : "没有匹配的运单")
                    .append("</td></tr>\n");
        }

        String detail = selected.map(d -> detail(d, keyword))
                .orElse("<div class=\"panel placeholder\">在左边选一个运单，查看轨迹并手动推进</div>");
        return PAGE.replace("{{keyword}}", esc(keyword))
                .replace("{{count}}", Integer.toString(list.size()))
                .replace("{{interval}}", esc(humanize(properties.advanceInterval())))
                .replace("{{notice}}", notice == null || notice.isBlank() ? "" : "<div class=\"notice\">" + esc(notice) + "</div>")
                .replace("{{rows}}", rows.toString())
                .replace("{{detail}}", detail);
    }

    @PostMapping("/waybills/{id}/advance")
    public ResponseEntity<Void> advance(@PathVariable long id, @RequestParam String state,
            @RequestParam(required = false) String context, @RequestParam(required = false) String q) {
        Optional<TrackState> target = TrackState.parse(state);
        if (target.isEmpty()) {
            return redirect(id, q, "状态不正确");
        }
        Optional<AdvanceResultBO> advanced = waybills.advance(id, target.get(), context);
        if (advanced.isEmpty()) {
            return redirect(id, q, "运单不存在或已结束，不能再推进");
        }
        Long taskId = advanced.get().getPushTaskId();
        if (taskId == null) {
            return redirect(id, q, "已推进到「" + target.get().displayName() + "」。运单未订阅，没有推送");
        }
        pushes.dispatch(taskId);
        return redirect(id, q, "已推进到「" + target.get().displayName() + "」并推送，结果见推送记录");
    }

    @PostMapping("/waybills/{id}/resend")
    public ResponseEntity<Void> resend(@PathVariable long id, @RequestParam(required = false) String q) {
        Optional<Long> taskId = waybills.resend(id);
        if (taskId.isEmpty()) {
            return redirect(id, q, "运单不存在或未订阅，无法推送");
        }
        pushes.dispatch(taskId.get());
        return redirect(id, q, "已重发推送，结果见推送记录");
    }

    @PostMapping("/waybills/{id}/auto")
    public ResponseEntity<Void> auto(@PathVariable long id, @RequestParam boolean enabled,
            @RequestParam(required = false) String q) {
        boolean changed = waybills.setAutoAdvance(id, enabled);
        if (!changed) {
            return redirect(id, q, "当前状态不能开启自动推进（疑难、退回、转投需要先手动推进；已结束的运单不再推进）");
        }
        return redirect(id, q, enabled ? "已开启自动推进" : "已关闭自动推进");
    }

    private String detail(WaybillPageDetailBO detail, String keyword) {
        WaybillPageBO w = detail.getWaybill();
        StringBuilder html = new StringBuilder();
        html.append("<div class=\"panel\"><div class=\"title\">").append(esc(companyName(w.getCom()))).append(" <span class=\"mono\">")
                .append(esc(w.getNum())).append("</span> ").append(badge(w.getState())).append("</div>");
        html.append("<dl>");
        html.append("<dt>公司编码</dt><dd class=\"mono\">").append(esc(w.getCom())).append("</dd>");
        html.append("<dt>监控状态</dt><dd>").append(w.isFinished() ? "shutdown（已结束）" : "polling（监控中）").append("</dd>");
        html.append("<dt>订阅</dt><dd>");
        if (w.isSubscribed()) {
            html.append("<span class=\"url\">").append(esc(w.getCallbackUrl())).append("</span><br><span class=\"muted\">")
                    .append(w.getSubscribedAt() == null ? "" : w.getSubscribedAt().format(TIME) + " 订阅 · ")
                    .append(w.getSalt() == null || w.getSalt().isEmpty() ? "未提供 salt，推送不带 sign" : "推送带 sign")
                    .append(" · resultv2=").append(esc(w.getResultv2() == null ? "空" : w.getResultv2())).append("</span>");
        } else {
            html.append("<span class=\"muted\">未订阅（由实时查询创建），推进时不推送</span>");
        }
        html.append("</dd><dt>自动推进</dt><dd>").append(autoText(w)).append("</dd></dl>");

        // 操作
        String hidden = "<input type=\"hidden\" name=\"q\" value=\"" + esc(keyword) + "\">";
        html.append("<div class=\"actions\">");
        if (!w.isFinished()) {
            html.append("<form method=\"post\" action=\"/waybills/").append(w.getId()).append("/advance\" class=\"advance\">").append(hidden)
                    .append("<select name=\"state\" aria-label=\"推进到的状态\">");
            TrackState suggested = w.getState().nextAuto().orElse(TrackState.DELIVERING);
            for (TrackState state : TrackState.values()) {
                html.append("<option value=\"").append(state.code()).append("\"").append(state == suggested ? " selected" : "")
                        .append(">").append(esc(optionLabel(state))).append("</option>");
            }
            html.append("</select><input type=\"text\" name=\"context\" maxlength=\"500\" placeholder=\"轨迹内容（留空用默认文案）\" autocomplete=\"off\">")
                    .append("<button type=\"submit\">手动推进</button></form>");
            html.append("<form method=\"post\" action=\"/waybills/").append(w.getId()).append("/auto\">").append(hidden)
                    .append("<input type=\"hidden\" name=\"enabled\" value=\"").append(!w.isAutoAdvance()).append("\">")
                    .append("<button type=\"submit\" class=\"plain\">").append(w.isAutoAdvance() ? "关闭自动推进" : "开启自动推进")
                    .append("</button></form>");
        }
        if (w.isSubscribed()) {
            html.append("<form method=\"post\" action=\"/waybills/").append(w.getId()).append("/resend\">").append(hidden)
                    .append("<button type=\"submit\" class=\"plain\">重发推送</button></form>");
        }
        html.append("</div></div>");

        // 轨迹
        List<WaybillTracePageBO> traces = detail.getTraces();
        html.append("<div class=\"panel\"><div class=\"subtitle\">轨迹明细（").append(traces.size()).append(" 条，最新在前）</div><ol class=\"timeline\">");
        for (WaybillTracePageBO t : traces) {
            html.append("<li><div class=\"when\">").append(t.getTraceTime().format(TIME)).append(" ").append(badge(t.getState()))
                    .append("</div><div>").append(esc(t.getContext())).append("</div><div class=\"muted\">")
                    .append(esc(t.getState().area().areaName())).append("</div></li>");
        }
        html.append("</ol></div>");

        // 推送记录
        List<PushLogDetailBO> logs = detail.getPushLogs();
        html.append("<div class=\"panel\"><div class=\"subtitle\">推送记录（").append(logs.size()).append(" 次请求，最新在前）</div>");
        html.append("<table class=\"logs\"><thead><tr><th>时间</th><th>触发</th><th>次数</th><th>结果</th><th>回调响应</th></tr></thead><tbody>");
        for (PushLogDetailBO l : logs) {
            boolean ok = Boolean.TRUE.equals(l.getSuccess());
            html.append("<tr><td class=\"nowrap\">").append(l.getCreatedAt().format(SHORT_TIME)).append("</td><td class=\"nowrap\">")
                    .append(esc(TRIGGER_NAMES.getOrDefault(l.getTriggerType(), l.getTriggerType()))).append("</td><td>第 ")
                    .append(l.getAttempt()).append(" 次</td><td class=\"nowrap\">")
                    .append(ok ? "<span class=\"ok\">成功</span>" : "<span class=\"fail\">失败</span>")
                    .append(ok ? "" : "<br><span class=\"muted\">" + esc(taskStatusText(l.getTaskStatus())) + "</span>")
                    .append("</td><td class=\"resp\">").append(l.getHttpStatus() == null ? "" : "HTTP " + l.getHttpStatus() + " ")
                    .append(esc(ok ? abbreviate(l.getResponseBody()) : l.getError()))
                    .append(ok || l.getResponseBody() == null || l.getResponseBody().isBlank() ? ""
                            : "<br><span class=\"muted\">" + esc(abbreviate(l.getResponseBody())) + "</span>")
                    .append("</td></tr>");
        }
        if (logs.isEmpty()) {
            html.append("<tr><td colspan=\"5\" class=\"empty\">").append(w.isSubscribed() ? "还没有推送" : "运单未订阅，不会推送").append("</td></tr>");
        }
        html.append("</tbody></table></div>");
        return html.toString();
    }

    private ResponseEntity<Void> redirect(long id, String keyword, String notice) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(link(id, keyword, notice))).build();
    }

    private static String link(long id, String keyword, String notice) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath("/").queryParam("id", id);
        if (keyword != null && !keyword.isBlank()) {
            builder.queryParam("q", keyword.trim());
        }
        if (notice != null) {
            builder.queryParam("notice", notice);
        }
        return builder.encode().build().toUriString();
    }

    private String autoText(WaybillPageBO w) {
        if (w.isFinished()) {
            return "<span class=\"muted\">已结束</span>";
        }
        if (!w.isAutoAdvance()) {
            return "<span class=\"muted\">关</span>";
        }
        LocalDateTime next = w.getNextAdvanceAt();
        return "开" + (next == null ? "" : "<span class=\"muted\"> · 下一步 " + next.format(SHORT_TIME) + "</span>");
    }

    private static String optionLabel(TrackState state) {
        String suffix = switch (state) {
            case DIFFICULT, RETURNING, TRANSFERRED -> "（异常，停止自动推进）";
            case SIGNED, RETURN_SIGNED, REJECTED -> "（结束）";
            default -> "";
        };
        return state.displayName() + " · " + state.code() + suffix;
    }

    private static String badge(TrackState state) {
        String tone = switch (state.basicCode()) {
            case "3" -> "green";
            case "2", "4", "6" -> "red";
            case "7" -> "orange";
            default -> "blue";
        };
        return "<span class=\"badge " + tone + "\">" + esc(state.displayName()) + "</span>";
    }

    private static String taskStatusText(String status) {
        return switch (status) {
            case PushService.TASK_PENDING -> "等待重试";
            case PushService.TASK_ABANDONED -> "已放弃";
            case PushService.TASK_SUPERSEDED -> "已被新推送取代";
            case PushService.TASK_SUCCESS -> "之后重试成功";
            default -> "";
        };
    }

    private static String companyName(String com) {
        return COMPANY_NAMES.getOrDefault(com, com);
    }

    private static String humanize(Duration duration) {
        long seconds = duration.toSeconds();
        if (seconds >= 60 && seconds % 60 == 0) {
            return seconds / 60 + " 分钟";
        }
        return seconds > 0 ? seconds + " 秒" : duration.toMillis() + " 毫秒";
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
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
            <title>物流模拟服务</title>
            <style>
              * { box-sizing: border-box; }
              body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Helvetica Neue", sans-serif; background: #f6f7f9; color: #1f2329; font-size: 14px; }
              header { background: #fff; border-bottom: 1px solid #e5e6eb; padding: 16px 24px; }
              h1 { margin: 0 0 4px; font-size: 18px; }
              header p { margin: 0; font-size: 13px; color: #86909c; }
              main { padding: 16px 24px; display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 16px; align-items: start; }
              @media (max-width: 1000px) { main { grid-template-columns: minmax(0, 1fr); } }
              form.filter { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
              input[type=text] { height: 32px; padding: 0 10px; border: 1px solid #c9cdd4; border-radius: 4px; font-size: 14px; min-width: 0; }
              select { height: 32px; padding: 0 6px; border: 1px solid #c9cdd4; border-radius: 4px; font-size: 14px; background: #fff; }
              button, a.btn { height: 32px; line-height: 32px; padding: 0 14px; border: 0; border-radius: 4px; background: #1664ff; color: #fff; font-size: 14px; cursor: pointer; text-decoration: none; white-space: nowrap; }
              button.plain, a.btn.plain { background: #fff; color: #1f2329; border: 1px solid #c9cdd4; line-height: 30px; }
              .hint { font-size: 13px; color: #86909c; margin-left: auto; }
              table { width: 100%; border-collapse: collapse; background: #fff; border: 1px solid #e5e6eb; }
              th, td { text-align: left; padding: 10px 12px; border-bottom: 1px solid #f2f3f5; vertical-align: top; }
              th { background: #f7f8fa; font-weight: 600; color: #4e5969; white-space: nowrap; }
              tr.active td { background: #f0f5ff; }
              td.empty { text-align: center; color: #86909c; padding: 40px 12px; }
              a { color: #1664ff; text-decoration: none; }
              .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-variant-numeric: tabular-nums; }
              .nowrap { white-space: nowrap; }
              .url, .resp { word-break: break-all; font-size: 13px; }
              .muted { color: #86909c; font-size: 13px; }
              .badge { display: inline-block; padding: 0 8px; border-radius: 10px; font-size: 12px; line-height: 20px; white-space: nowrap; }
              .badge.blue { background: #e8f3ff; color: #1664ff; }
              .badge.green { background: #e8ffea; color: #00a02c; }
              .badge.red { background: #ffece8; color: #d92d20; }
              .badge.orange { background: #fff3e8; color: #d25f00; }
              .panel { background: #fff; border: 1px solid #e5e6eb; padding: 16px; margin-bottom: 12px; }
              .panel.placeholder { color: #86909c; text-align: center; padding: 60px 16px; }
              .title { font-size: 16px; font-weight: 600; margin-bottom: 12px; }
              .subtitle { font-weight: 600; margin-bottom: 12px; }
              dl { display: grid; grid-template-columns: 80px minmax(0, 1fr); gap: 8px 12px; margin: 0 0 16px; }
              dt { color: #86909c; }
              dd { margin: 0; }
              .actions { display: flex; gap: 8px; flex-wrap: wrap; border-top: 1px solid #f2f3f5; padding-top: 16px; }
              .actions form { display: flex; gap: 8px; }
              .actions form.advance { flex: 1 1 100%; }
              .actions form.advance input[type=text] { flex: 1; }
              ol.timeline { list-style: none; margin: 0; padding: 0 0 0 16px; border-left: 2px solid #e5e6eb; }
              ol.timeline li { position: relative; padding: 0 0 16px 12px; }
              ol.timeline li:last-child { padding-bottom: 0; }
              ol.timeline li::before { content: ""; position: absolute; left: -23px; top: 5px; width: 8px; height: 8px; border-radius: 50%; background: #c9cdd4; border: 2px solid #fff; }
              ol.timeline li:first-child::before { background: #1664ff; }
              .when { font-variant-numeric: tabular-nums; margin-bottom: 4px; }
              table.logs { border: 0; }
              table.logs th, table.logs td { padding: 8px; font-size: 13px; }
              .ok { color: #00a02c; }
              .fail { color: #d92d20; }
              .notice { grid-column: 1 / -1; background: #e8f3ff; border: 1px solid #bedaff; color: #1f2329; padding: 10px 12px; border-radius: 4px; }
            </style>
            </head>
            <body>
            <header>
              <h1>物流模拟服务</h1>
              <p>仿快递 100 的实时查询与订阅推送，仅用于开发和测试。运单从「揽收」开始，自动推进每 {{interval}} 走一步：揽收 → 在途 → 到达派件城市 → 派件 → 签收；也可以手动推进到任意状态。</p>
            </header>
            <main>
            {{notice}}
            <section>
              <form class="filter" method="get" action="/">
                <input type="text" name="q" value="{{keyword}}" placeholder="按运单号筛选" autocomplete="off">
                <button type="submit">筛选</button>
                <a class="btn plain" href="/">全部</a>
                <span class="hint">{{count}} 个运单（最多 200 个，最近更新在前）· 每 5 秒自动刷新</span>
              </form>
              <table>
                <thead><tr><th>公司</th><th>运单号</th><th>当前状态</th><th>订阅回调地址</th><th>自动推进</th></tr></thead>
                <tbody>
            {{rows}}    </tbody>
              </table>
            </section>
            <section>
            {{detail}}
            </section>
            </main>
            <script>
              // 去掉地址栏里的操作提示，刷新时不再重复显示
              if (location.search.indexOf('notice=') >= 0) {
                var params = new URLSearchParams(location.search);
                params.delete('notice');
                history.replaceState(null, '', location.pathname + (params.toString() ? '?' + params.toString() : ''));
              }
              // 正在输入或选择时不刷新，避免打断操作
              setInterval(function () {
                var el = document.activeElement;
                if (el && (el.tagName === 'INPUT' || el.tagName === 'SELECT')) return;
                var context = document.querySelector('input[name=context]');
                if (context && context.value) return;
                location.reload();
              }, 5000);
            </script>
            </body>
            </html>
            """;
}
