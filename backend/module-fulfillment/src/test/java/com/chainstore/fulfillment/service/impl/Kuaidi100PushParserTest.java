package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.fulfillment.api.TrackMonitorStatus;
import com.chainstore.fulfillment.api.TrackNode;
import com.chainstore.fulfillment.api.TrackPush;
import com.chainstore.fulfillment.config.Kuaidi100Properties;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 推送回调的验签与解析。样例取自快递 100 订阅推送文档的推送示例（节选两条轨迹）。 */
class Kuaidi100PushParserTest {

    private static final String SALT = "callback-salt-0123456789";

    /** 官方文档 3.4 的推送示例（resultv2=4），保留原文的空白和转义。 */
    private static final String SAMPLE = """
            {
              "status": "polling",
              "billstatus": "got",
              "message": "寄件",
              "lastResult": {
                "message": "ok",
                "nu": "735587678765",
                "ischeck": "0",
                "com": "zhongtong",
                "status": "200",
                "data": [
                  {
                    "time": "2025-06-16 07:34:28",
                    "context": "【东莞市】 快件已发往 长沙转运中心（物流问题无需找商家或平台，请联系专属电话95311为您解决）",
                    "ftime": "2025-06-16 07:34:28",
                    "areaCode": "CN441900121000",
                    "areaName": "广东,东莞市,虎门镇",
                    "status": "在途",
                    "location": "广东省 东莞市 虎门转运中心",
                    "areaCenter": "113.672552,22.814835",
                    "areaPinYin": "hu men zhen",
                    "statusCode": "0"
                  },
                  {
                    "time": "2025-06-15 20:37:18",
                    "context": "【东莞市】 快件已由 东莞长安揽收",
                    "ftime": "2025-06-15 20:37:18",
                    "areaCode": "CN441900119000",
                    "areaName": "广东,东莞市,长安镇",
                    "status": "揽收",
                    "location": "广东省 东莞市 东莞长安",
                    "areaCenter": "113.802491,22.815256",
                    "areaPinYin": "chang an zhen",
                    "statusCode": "1"
                  }
                ],
                "state": "0",
                "condition": "00",
                "routeInfo": {
                  "from": { "number": "CN441900119000", "name": "广东,东莞市,长安镇" },
                  "cur": { "number": "CN441900121000", "name": "广东,东莞市,虎门镇" },
                  "to": { "number": "CN430102016000", "name": "湖南,长沙市,芙蓉区,马坡岭" }
                },
                "isLoop": false
              }
            }
            """;

    private final Kuaidi100PushParser parser = new Kuaidi100PushParser(
            new Kuaidi100Properties("http://localhost:8093", "customer", "key",
                    "http://localhost:8080/api/callback/v1/logistics/kuaidi100", SALT, null),
            JsonMapper.builder().build());

    @Test
    void parsesAValidPush() {
        TrackPush push = parser.parse(SAMPLE, Kuaidi100Signer.pushSign(SAMPLE, SALT));

        assertThat(push.signatureValid()).isTrue();
        assertThat(push.usable()).isTrue();
        assertThat(push.monitorStatus()).isEqualTo(TrackMonitorStatus.POLLING);
        assertThat(push.message()).isEqualTo("寄件");
        assertThat(push.result().providerCompanyCode()).isEqualTo("zhongtong");
        assertThat(push.result().waybillNo()).isEqualTo("735587678765");
        assertThat(push.result().state()).isEqualTo("0");
        assertThat(push.result().signed()).isFalse();
        assertThat(push.result().nodes()).containsExactly(
                new TrackNode(LocalDateTime.of(2025, 6, 16, 7, 34, 28),
                        "【东莞市】 快件已发往 长沙转运中心（物流问题无需找商家或平台，请联系专属电话95311为您解决）", "0", "在途", "广东,东莞市,虎门镇"),
                new TrackNode(LocalDateTime.of(2025, 6, 15, 20, 37, 18), "【东莞市】 快件已由 东莞长安揽收", "1", "揽收", "广东,东莞市,长安镇"));
    }

    @Test
    void acceptsLowerCaseSignature() {
        assertThat(parser.parse(SAMPLE, Kuaidi100Signer.pushSign(SAMPLE, SALT).toLowerCase()).signatureValid()).isTrue();
    }

    @Test
    void wrongSignatureMakesThePushInvalid() {
        String sign = Kuaidi100Signer.pushSign(SAMPLE, SALT);

        // 用别的 salt 算的签名
        TrackPush wrongSalt = parser.parse(SAMPLE, Kuaidi100Signer.pushSign(SAMPLE, "another-salt-0123456789"));
        assertThat(wrongSalt.signatureValid()).isFalse();
        assertThat(wrongSalt.usable()).isFalse();
        // 内容仍然解析出来，给推送日志用
        assertThat(wrongSalt.result().waybillNo()).isEqualTo("735587678765");

        // 签名后内容被改（哪怕只改一个字符、只多一个空格）
        assertThat(parser.parse(SAMPLE.replace("\"ischeck\": \"0\"", "\"ischeck\": \"1\""), sign).signatureValid()).isFalse();
        assertThat(parser.parse(SAMPLE + " ", sign).signatureValid()).isFalse();
        // 没带签名、空签名、乱写的签名
        assertThat(parser.parse(SAMPLE, null).signatureValid()).isFalse();
        assertThat(parser.parse(SAMPLE, "").signatureValid()).isFalse();
        assertThat(parser.parse(SAMPLE, "0".repeat(32)).signatureValid()).isFalse();
        // 把 salt 拼在前面算出来的签名
        assertThat(parser.parse(SAMPLE, Kuaidi100Signer.md5Upper(SALT + SAMPLE)).signatureValid()).isFalse();
    }

    @Test
    void signedAndShutdownPushes() {
        String param = "{\"status\":\"shutdown\",\"message\":\"签收\",\"lastResult\":{\"nu\":\"SF1\",\"com\":\"shunfeng\",\"ischeck\":\"1\","
                + "\"state\":\"301\",\"data\":[{\"ftime\":\"2026-12-15 10:00:00\",\"context\":\"已签收\",\"status\":\"本人签收\",\"statusCode\":\"301\"}]}}";
        TrackPush push = parser.parse(param, Kuaidi100Signer.pushSign(param, SALT));

        assertThat(push.usable()).isTrue();
        assertThat(push.monitorStatus()).isEqualTo(TrackMonitorStatus.SHUTDOWN);
        assertThat(push.result().signed()).isTrue();
        assertThat(push.result().state()).isEqualTo("301");
        assertThat(push.result().basicState()).isEqualTo("3");
        assertThat(push.result().nodes()).hasSize(1);
        assertThat(push.result().nodes().getFirst().areaName()).isNull();
    }

    @Test
    void toleratesMissingFieldsUnparsableTracesAndBasicResult() {
        // 没开 resultv2 的推送：轨迹只有 time / ftime / context；一条时间不合法的轨迹被跳过
        String param = "{\"status\":\"abort\",\"message\":\"3天查询无记录\",\"lastResult\":{\"nu\":\"YT1\",\"com\":\"yuantong\",\"ischeck\":\"0\","
                + "\"state\":\"0\",\"data\":[{\"time\":\"2026-12-15 10:00:00\",\"context\":\"运输中\"},"
                + "{\"ftime\":\"昨天\",\"time\":\"也不对\",\"context\":\"坏数据\"},{\"ftime\":\"2026-12-15 09:00:00\"},\"oops\"]}}";
        TrackPush push = parser.parse(param, Kuaidi100Signer.pushSign(param, SALT));

        assertThat(push.monitorStatus()).isEqualTo(TrackMonitorStatus.ABORT);
        assertThat(push.message()).isEqualTo("3天查询无记录");
        assertThat(push.result().nodes()).containsExactly(
                new TrackNode(LocalDateTime.of(2026, 12, 15, 10, 0, 0), "运输中", null, null, null));
    }

    @Test
    void malformedContentHasNoResultEvenWithAValidSignature() {
        for (String param : new String[] {"not json", "[]", "{}", "{\"status\":\"polling\"}", "{\"status\":\"polling\",\"lastResult\":{\"com\":\"ems\"}}"}) {
            TrackPush push = parser.parse(param, Kuaidi100Signer.pushSign(param, SALT));
            assertThat(push.signatureValid()).as(param).isTrue();
            assertThat(push.result()).as(param).isNull();
            assertThat(push.usable()).as(param).isFalse();
        }
        assertThat(parser.parse(null, "x").signatureValid()).isFalse();
        assertThat(parser.parse("", Kuaidi100Signer.pushSign("", SALT)).signatureValid()).isFalse();
    }

    @Test
    void callbackResponsesFollowTheProtocol() {
        JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readTree(Kuaidi100PushParser.SUCCESS_RESPONSE).get("result").booleanValue()).isTrue();
        assertThat(json.readTree(Kuaidi100PushParser.SUCCESS_RESPONSE).get("returnCode").asString()).isEqualTo("200");
        assertThat(json.readTree(Kuaidi100PushParser.FAILURE_RESPONSE).get("result").booleanValue()).isFalse();
    }
}
