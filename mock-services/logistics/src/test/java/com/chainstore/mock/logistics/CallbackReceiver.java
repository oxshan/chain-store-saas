package com.chainstore.mock.logistics;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** 测试里扮演订阅方的回调地址：记下收到的推送，并按设定的方式应答。 */
final class CallbackReceiver implements AutoCloseable {

    static final String OK_BODY = "{\"result\":true,\"returnCode\":\"200\",\"message\":\"成功\"}";

    record Push(String param, String sign) {
    }

    private final HttpServer server;
    private final List<Push> received = new CopyOnWriteArrayList<>();
    private volatile int responseStatus = 200;
    private volatile String responseBody = OK_BODY;

    CallbackReceiver() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/callback", exchange -> {
            String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> fields = new HashMap<>();
            for (String pair : form.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    fields.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                }
            }
            received.add(new Push(fields.get("param"), fields.get("sign")));
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
            exchange.sendResponseHeaders(responseStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/callback";
    }

    List<Push> received() {
        return received;
    }

    Push last() {
        return received.getLast();
    }

    void respond(int status, String body) {
        this.responseStatus = status;
        this.responseBody = body;
    }

    void reset() {
        received.clear();
        respond(200, OK_BODY);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
