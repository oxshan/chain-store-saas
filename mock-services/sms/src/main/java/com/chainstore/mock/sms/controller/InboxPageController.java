package com.chainstore.mock.sms.controller;

import com.chainstore.mock.sms.dto.SmsMessageRspDTO;
import com.chainstore.mock.sms.service.SmsMessageService;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/** 首页：最近 200 条短信（时间倒序），可按手机号筛选。开发和测试时在这里看验证码。 */
@RestController
public class InboxPageController {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SmsMessageService smsMessageService;

    public InboxPageController(SmsMessageService smsMessageService) {
        this.smsMessageService = smsMessageService;
    }

    @GetMapping(value = "/", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    public String inbox(@RequestParam(required = false) String phone) {
        String filter = phone == null ? "" : phone.trim();
        List<SmsMessageRspDTO> messages = smsMessageService.recent(filter, SmsMessageService.MAX_LIST_SIZE);
        StringBuilder rows = new StringBuilder();
        for (SmsMessageRspDTO m : messages) {
            rows.append("<tr><td class=\"phone\">").append(esc(m.getPhone()))
                    .append("</td><td>").append(esc(m.getContent()))
                    .append("</td><td class=\"tpl\">").append(esc(m.getTemplateCode()))
                    .append("</td><td class=\"time\">").append(m.getCreatedAt().format(TIME))
                    .append("</td></tr>\n");
        }
        if (messages.isEmpty()) {
            rows.append("<tr><td colspan=\"4\" class=\"empty\">")
                    .append(filter.isEmpty() ? "还没有收到短信" : "这个手机号还没有收到短信")
                    .append("</td></tr>\n");
        }
        return PAGE.replace("{{filter}}", esc(filter))
                .replace("{{count}}", Integer.toString(messages.size()))
                .replace("{{rows}}", rows.toString());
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
            <title>短信模拟服务</title>
            <style>
              body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Helvetica Neue", sans-serif; background: #f6f7f9; color: #1f2329; }
              header { background: #fff; border-bottom: 1px solid #e5e6eb; padding: 16px 24px; }
              h1 { margin: 0 0 4px; font-size: 18px; }
              header p { margin: 0; font-size: 13px; color: #86909c; }
              main { padding: 16px 24px; }
              form { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
              input[type=text] { height: 32px; padding: 0 10px; border: 1px solid #c9cdd4; border-radius: 4px; font-size: 14px; width: 200px; }
              button, a.btn { height: 32px; line-height: 32px; padding: 0 14px; border: 0; border-radius: 4px; background: #1664ff; color: #fff; font-size: 14px; cursor: pointer; text-decoration: none; }
              a.btn.plain { background: #fff; color: #1f2329; border: 1px solid #c9cdd4; line-height: 30px; }
              .hint { font-size: 13px; color: #86909c; margin-left: auto; }
              table { width: 100%; border-collapse: collapse; background: #fff; border: 1px solid #e5e6eb; }
              th, td { text-align: left; padding: 10px 12px; border-bottom: 1px solid #f2f3f5; font-size: 14px; vertical-align: top; }
              th { background: #f7f8fa; font-weight: 600; color: #4e5969; white-space: nowrap; }
              td.phone, td.time, td.tpl { white-space: nowrap; font-variant-numeric: tabular-nums; }
              td.tpl { color: #86909c; font-size: 12px; }
              td.empty { text-align: center; color: #86909c; padding: 40px 0; }
            </style>
            </head>
            <body>
            <header>
              <h1>短信模拟服务</h1>
              <p>这里显示模拟通道收到的短信（明文），仅用于开发和测试。真实短信不会发出。</p>
            </header>
            <main>
              <form method="get" action="/">
                <input type="text" name="phone" value="{{filter}}" placeholder="按手机号筛选" inputmode="numeric" autocomplete="off">
                <button type="submit">筛选</button>
                <a class="btn plain" href="/">全部</a>
                <span class="hint">最近 {{count}} 条（最多 200 条，时间倒序）· 每 5 秒自动刷新</span>
              </form>
              <table>
                <thead><tr><th>手机号</th><th>内容</th><th>模板码</th><th>时间</th></tr></thead>
                <tbody>
            {{rows}}    </tbody>
              </table>
            </main>
            <script>
              // 输入框有焦点时不刷新，避免打断输入
              setInterval(function () {
                if (document.activeElement && document.activeElement.name === 'phone') return;
                location.reload();
              }, 5000);
            </script>
            </body>
            </html>
            """;
}
