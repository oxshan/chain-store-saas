package com.chainstore.mock.logistics.controller;

import com.chainstore.mock.logistics.service.Kuaidi100Service;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 仿快递 100 的两个接口（路径、表单字段、签名、返回结构、错误码与官方文档一致）：
 *
 * <ul>
 *   <li>{@code POST /poll/query.do} 实时查询；</li>
 *   <li>{@code POST /poll} 订阅。</li>
 * </ul>
 * 和快递 100 一样，出错时也是 HTTP 200，靠响应体里的 {@code returnCode} 区分。
 */
@RestController
public class Kuaidi100ApiController {

    private final Kuaidi100Service kuaidi100Service;

    public Kuaidi100ApiController(Kuaidi100Service kuaidi100Service) {
        this.kuaidi100Service = kuaidi100Service;
    }

    /** 实时查询。{@code sign} = MD5(param + key + customer) 转大写。运单不存在时自动创建，带一条「已揽收」轨迹。 */
    @PostMapping(value = "/poll/query.do", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> query(@RequestParam(required = false) String customer,
            @RequestParam(required = false) String sign,
            @RequestParam(required = false) String signType,
            @RequestParam(required = false) String param) {
        return kuaidi100Service.query(customer, sign, signType, param);
    }

    /** 订阅。授权 key 放在 param 里；成功后马上向 callbackurl 推送一次当前的全量轨迹，之后每次状态推进都推送。 */
    @PostMapping(value = "/poll", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> subscribe(@RequestParam(required = false) String schema,
            @RequestParam(required = false) String param) {
        return kuaidi100Service.subscribe(schema, param);
    }
}
