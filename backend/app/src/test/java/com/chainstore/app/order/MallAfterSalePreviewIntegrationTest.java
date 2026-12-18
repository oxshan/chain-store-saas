package com.chainstore.app.order;

import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.payment.api.PaymentChannel;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(60)
class MallAfterSalePreviewIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;

    @Autowired OrderAfterSaleService afterSales;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired PickupCodeApi codes;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    @LocalServerPort int port;
    @Autowired JsonMapper json;
    @MockitoBean PaymentChannel channel;

    private final HttpClient http = HttpClient.newHttpClient();
    private String code;
    private String buyer;
    private long merchant;
    private long shop;
    private long pay;
    private long item;
    private long free;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        code = shopCode(merchant);
        buyer = "Bearer " + tokens.issue(LoginUser.customer(CUSTOMER));
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        free = ids.nextId();
        order(pay, "PAY", null, null, 4, 109, 12, 9);
        order(shop, "SHOP", pay, pay, 4, 109, 12, 9);
        order(item, "ITEM", shop, pay, 3, 100, 8, 0);
        order(free, "ITEM", shop, pay, 1, 0, 4, 0);
    }

    @AfterEach
    void noPaymentCalls() {
        verifyNoInteractions(channel);
        http.close();
    }

    @Test
    void repeatedQuotesAndZeroCashLeaveNoReservationsOrRefunds() throws Exception {
        var first = preview("REFUND_ONLY", item, 1, 0);
        assertThat(first).isEqualTo(json.readTree("""
                {"items":[{"itemOrderId":"%d","availableQuantity":3,"quantity":1,"refundAmount":33,"refundPoints":2}],
                 "freightAmount":0,"refundAmount":33,"refundPoints":2}
                """.formatted(item)));
        assertThat(preview("REFUND_ONLY", item, 1, 0)).isEqualTo(first);
        var zero = preview("REFUND_ONLY", free, 1, 0);
        assertThat(zero.at("/refundAmount").asLong()).isZero();
        assertThat(zero.at("/refundPoints").asInt()).isEqualTo(4);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale_item WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT version FROM ord_order WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).list()).containsOnly(0).hasSize(4);
    }

    @Test
    void returnsRoundingRemainderAndFreightOnlyForFinalSelection() throws Exception {
        MerchantContext.runAs(merchant, () -> {
            sale(item, REFUNDED, 33, 2);
            sale(item, REFUNDED, 33, 3);
        });
        var one = preview("REFUND_ONLY", item, 1, 0);
        assertThat(one.at("/refundAmount").asInt()).isEqualTo(34);
        assertThat(one.at("/freightAmount").asInt()).isZero();
        String body = request("REFUND_ONLY", line(item, 1) + "," + line(free, 1));
        assertThat(post(code, buyer, body, 0)).isEqualTo(json.readTree("""
                {"items":[
                    {"itemOrderId":"%d","availableQuantity":1,"quantity":1,"refundAmount":34,"refundPoints":3},
                    {"itemOrderId":"%d","availableQuantity":1,"quantity":1,"refundAmount":0,"refundPoints":4}],
                 "freightAmount":9,"refundAmount":43,"refundPoints":7}
                """.formatted(item, free)));
    }

    @Test
    void blocksPendingLineAndKeepsOtherLineAvailable() throws Exception {
        MerchantContext.runAs(merchant, () -> {
            sale(item, REFUNDED, 32, 1);
            sale(item, REFUNDING, 34, 4);
        });
        preview("REFUND_ONLY", item, 1, 163003);
        var other = preview("REFUND_ONLY", free, 1, 0);
        assertThat(other.at("/items/0/availableQuantity").asInt()).isOne();
        assertThat(other.at("/freightAmount").asInt()).isZero();
    }

    @Test
    void splitsDeliveredAndUnshippedQuantitiesAcrossPackages() throws Exception {
        shipment(1);
        shipment(2);
        var refund = preview("REFUND_ONLY", item, 1, 0);
        assertThat(refund.at("/items/0/availableQuantity").asInt()).isOne();
        preview("REFUND_ONLY", item, 2, 163003);
        var returned = preview("RETURN_REFUND", item, 2, 0);
        assertThat(returned.at("/items/0/availableQuantity").asInt()).isEqualTo(2);
        assertThat(returned.at("/refundAmount").asInt()).isEqualTo(66);
        assertThat(returned.at("/refundPoints").asInt()).isEqualTo(5);
        preview("RETURN_REFUND", item, 3, 163003);
        preview("RETURN_REFUND", free, 1, 163003);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REFUND_ONLY", "RETURN_REFUND"})
    void refusesVerifiedPickupForBothTypes(String type) throws Exception {
        MerchantContext.runAs(merchant, () -> {
            jdbc.sql("UPDATE ord_order SET fulfillment_type = 'PICKUP' WHERE id IN (?, ?, ?, ?)")
                    .params(pay, shop, item, free).update();
            var code = codes.createForOrder(shop, LOCATION);
            var used = transactions.execute(status -> codes.verify(code.getCode(), LOCATION, 93));
            jdbc.sql("""
                    UPDATE ord_order SET status = 'RECEIVED', receive_type = 'PICKUP_VERIFY',
                        receive_time = ?, expired_at = ? WHERE id IN (?, ?, ?, ?)
                    """).params(used.getVerifiedAt(), LocalDateTime.now(clock).plusDays(1), pay, shop, item, free)
                    .update();
        });
        preview(type, item, 1, 163003);
    }

    @Test
    void requiresCustomerAndHidesForeignOrdersAndItems() throws Exception {
        String body = request("REFUND_ONLY", line(item, 1));
        assertThat(send(code, null, body).statusCode()).isEqualTo(401);
        assertThat(send(code, platformToken(), body).statusCode()).isEqualTo(401);
        post(shopCode(ids.nextId()), buyer, body, 163001);
        post(code, "Bearer " + tokens.issue(LoginUser.customer(CUSTOMER + 1)), body, 163001);
        long foreign = ids.nextId();
        order(foreign, "ITEM", ids.nextId(), ids.nextId(), 1, 0, 4, 0);
        jdbc.sql("UPDATE ord_order SET location_id = ? WHERE id = ?").params(LOCATION + 1, foreign).update();
        preview("REFUND_ONLY", foreign, 1, 163001);
        jdbc.sql("UPDATE ord_order SET visible = 0 WHERE id = ?").param(shop).update();
        post(code, buyer, body, 163001);
    }

    @Test
    void requiresAnOpenShopBeforeQuoting() throws Exception {
        String body = request("REFUND_ONLY", line(item, 1));
        post("t" + ids.nextId(), buyer, body, 113001);
        jdbc.sql("UPDATE plat_merchant SET status = 'SUSPENDED' WHERE id = ?").param(merchant).update();
        post(code, buyer, body, 111001);
    }

    @Test
    void rejectsDuplicateRowsAndInvalidValuesBeforeCoercion() throws Exception {
        String row = line(item, 1);
        post(code, buyer, request("REFUND_ONLY", row + "," + row), 163003);
        post(code, buyer, request("REFUND_ONLY", ""), 100001);
        post(code, buyer, request("REFUND_ONLY", "null"), 100001);
        post(code, buyer, request("INVALID", row), 100001);
        post(code, buyer, "{}", 100001);
        preview("REFUND_ONLY", 0, 1, 100001);
        preview("REFUND_ONLY", item, 0, 100001);
        preview("REFUND_ONLY", item, -1, 100001);
        preview("REFUND_ONLY", item, Integer.MAX_VALUE, 163003);
        String valid = request("REFUND_ONLY", row);
        post(code, buyer, valid.replace("\"REFUND_ONLY\"", "0"), 100001);
        post(code, buyer, valid.replace("\"" + shop + "\"", "0"), 100001);
        post(code, buyer, valid.replace("\"" + shop + "\"", "1.3"), 100002);
        post(code, buyer, valid.replace("\"" + item + "\"", "1.5"), 100002);
        post(code, buyer, valid.replace(String.valueOf(item), "9223372036854775808"), 100002);
        for (String invalid : List.of("1.5", "1.0", "1e0", "\"1\"", "true", "2147483648")) {
            post(code, buyer, valid.replace("\"quantity\":1", "\"quantity\":" + invalid), 100002);
        }
    }

    private String line(long id, int quantity) {
        return """
                {"itemOrderId":"%d","quantity":%d}
                """.formatted(id, quantity);
    }

    private String request(String type, String rows) {
        return """
                {"shopOrderId":"%d","type":"%s","items":[%s]}
                """.formatted(shop, type, rows);
    }

    private JsonNode preview(String type, long id, int quantity, int expected) throws Exception {
        return post(code, buyer, request(type, line(id, quantity)), expected);
    }

    private JsonNode post(String shopCode, String token, String body, int expected) throws Exception {
        var response = send(shopCode, token, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var result = json.readTree(response.body());
        assertThat(result.get("code").asInt()).as(response.body()).isEqualTo(expected);
        return result.get("data");
    }

    private HttpResponse<String> send(String shopCode, String token, String body) throws Exception {
        var uri = URI.create("http://127.0.0.1:" + port + "/api/mall/v1/" + shopCode + "/after-sales/preview");
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void order(long id, String level, Long parent, Long payId, int quantity, long cash, int points, long freight) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 90, ?, 'EXPRESS', ?, ?, ?, ?, ?, ?, ?,
                        'PAID', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), level, parent, payId, CUSTOMER, LOCATION, quantity,
                cash - freight + 2L * points, points, points, points, freight, cash).update();
    }

    private void shipment(int sequence) {
        long id = ids.nextId();
        jdbc.sql("""
                INSERT INTO ful_shipment (id, merchant_id, shop_order_id, shipment_type, package_seq,
                    company_code, waybill_no, shipped_by, shipped_at, created_at, updated_at)
                VALUES (?, ?, ?, 'DELIVERY', ?, 'SF', ?, 1, NOW(3), NOW(3), NOW(3))
                """).params(id, merchant, shop, sequence, "SF" + id).update();
        jdbc.sql("""
                INSERT INTO ful_shipment_item (id, merchant_id, shipment_id, item_order_id, quantity, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, id, item).update();
    }

    private void sale(long itemId, AfterSaleStatus status, long cash, int points) {
        var sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setShopOrderId(shop);
        sale.setLocationId(LOCATION);
        sale.setAfterSaleNo(numbers.next());
        sale.setType(REFUND_ONLY);
        sale.setStatus(status);
        sale.setReason("售后");
        sale.setRefundAmount(cash);
        sale.setRefundPoints(points);
        sale.setCreatedAt(LocalDateTime.now(clock));
        assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
        var line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(itemId);
        line.setQuantity(1);
        line.setRefundAmount(cash);
        line.setRefundPoints(points);
        line.setCreatedAt(sale.getCreatedAt());
        assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
        transactions.executeWithoutResult(transaction -> afterSales.synchronize(shop, LOCATION, CUSTOMER));
    }
}
