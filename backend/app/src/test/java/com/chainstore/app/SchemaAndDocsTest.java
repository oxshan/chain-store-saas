package com.chainstore.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Flyway 迁移结果、接口文档三端分组、健康检查。 */
class SchemaAndDocsTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    private Map<String, String> columns(String table) {
        Map<String, String> columns = new java.util.LinkedHashMap<>();
        jdbc.sql("SELECT column_name, column_type FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = ? ORDER BY ordinal_position")
                .param(table).query((rs, i) -> columns.put(rs.getString(1), rs.getString(2).toLowerCase())).list();
        return columns;
    }

    @Test
    void flywayAppliedAllMigrations() {
        List<String> scripts = jdbc.sql("SELECT script FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank")
                .query(String.class).list();

        assertThat(scripts).containsExactly(
                "V202612150001__platform_create_merchant.sql",
                "V202612150002__common_create_demo_note.sql",
                "V202612150003__common_create_mq_outbox.sql",
                "V202612151600__platform_create_admin_plan_application_setting.sql",
                "V202612151601__common_create_audit_log.sql",
                "V202612151602__auth_create_staff_account.sql",
                "V202612151603__store_create_location.sql",
                "V202612151830__common_create_region.sql",
                "V202612151831__common_init_region_data.sql",
                "V202612151832__common_create_sms_log.sql",
                "V202612151833__auth_create_customer.sql",
                "V202612152000__auth_create_staff_location_relation.sql",
                "V202612152210__fulfillment_create_freight_template.sql",
                "V202612152211__fulfillment_create_logistics_company.sql",
                "V202612152330__member_create_member_points_ledger.sql",
                "V202612152340__member_add_phone_last4.sql",
                "V202612152350__store_create_pickup_slot.sql",
                "V202612152355__inventory_create_stock_and_ledger.sql",
                "V202612160100__product_create_catalog.sql",
                "V202612160101__product_create_sync.sql",
                "V202612160200__marketing_create_coupon_and_full_reduction.sql",
                "V202612160210__common_create_notification_log.sql",
                "V202612161000__mall_create_home_config.sql",
                "V202612161105__order_create_cart_item.sql",
                "V202612161212__order_create_item_snapshot.sql",
                "V202612161237__order_create_orders.sql",
                "V202612162200__payment_create_tables.sql",
                "V202612170100__fulfillment_create_pickup_and_shipment.sql",
                "V202612170200__fulfillment_create_track_tables.sql",
                "V202612170201__order_create_after_sale.sql");
    }

    @Test
    void afterSaleTablesMatchTheDataModel() {
        for (String table : List.of("ord_after_sale", "ord_after_sale_item")) {
            assertThat(columns(table))
                    .containsEntry("id", "bigint")
                    .containsEntry("merchant_id", "bigint")
                    .containsEntry("refund_amount", "bigint")
                    .containsEntry("refund_points", "int")
                    .containsEntry("created_at", "datetime(3)")
                    .containsEntry("updated_at", "datetime(3)")
                    .containsEntry("created_by", "bigint")
                    .containsEntry("updated_by", "bigint");
        }
        assertThat(columns("ord_after_sale")).hasSize(21)
                .containsEntry("after_sale_no", "char(18)")
                .containsEntry("shop_order_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("type", "varchar(32)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("reason", "varchar(64)")
                .containsEntry("description", "varchar(500)")
                .containsEntry("return_company_code", "varchar(32)")
                .containsEntry("return_waybill_no", "varchar(64)")
                .containsEntry("reviewed_by", "bigint")
                .containsEntry("reviewed_at", "datetime(3)")
                .containsEntry("reject_reason", "varchar(255)")
                .containsEntry("refunded_at", "datetime(3)");
        assertThat(columns("ord_after_sale_item")).hasSize(11)
                .containsEntry("after_sale_id", "bigint")
                .containsEntry("item_order_id", "bigint")
                .containsEntry("quantity", "int");
        assertThat(orderIndexes("ord_after_sale")).containsExactlyInAnyOrder(
                "0:id", "0:merchant_id,after_sale_no", "1:merchant_id,status,created_at", "1:merchant_id,shop_order_id");
        assertThat(orderIndexes("ord_after_sale_item")).containsExactlyInAnyOrder(
                "0:id", "0:merchant_id,after_sale_id,item_order_id", "1:merchant_id,item_order_id");
    }

    @Test
    void trackTablesMatchTheDataModel() {
        assertThat(columns("ful_shipment_trace")).hasSize(12)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("shipment_id", "bigint")
                .containsEntry("trace_time", "datetime(3)")
                .containsEntry("context", "varchar(500)")
                .containsEntry("state", "varchar(8)")
                .containsEntry("area_name", "varchar(128)")
                .containsEntry("trace_hash", "char(32)")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("ful_shipment_trace")).containsExactlyInAnyOrder(
                "0:id",
                "0:merchant_id,shipment_id,trace_hash",
                "1:merchant_id,shipment_id,trace_time");

        assertThat(columns("ful_track_notify_log")).hasSize(8)
                .containsEntry("id", "bigint")
                .containsEntry("provider", "varchar(32)")
                .containsEntry("company_code", "varchar(32)")
                .containsEntry("waybill_no", "varchar(64)")
                .containsEntry("raw_body", "text")
                .containsEntry("signature_valid", "tinyint(1)")
                .containsEntry("process_result", "varchar(64)")
                .containsEntry("created_at", "datetime(3)")
                .doesNotContainKey("merchant_id")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("ful_track_notify_log")).containsExactlyInAnyOrder(
                "0:id",
                "1:company_code,waybill_no");
    }

    @Test
    void pickupAndShipmentTablesMatchTheDataModel() {
        assertThat(columns("ful_pickup_code")).hasSize(13)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("shop_order_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("code", "char(12)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("verified_by", "bigint")
                .containsEntry("verified_at", "datetime(3)")
                .containsEntry("version", "int")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("ful_pickup_code")).containsExactlyInAnyOrder(
                "0:id",
                "0:merchant_id,code",
                "0:shop_order_id",
                "1:merchant_id,location_id,status,verified_at");

        assertThat(columns("ful_shipment")).hasSize(19)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("shop_order_id", "bigint")
                .containsEntry("shipment_type", "varchar(16)")
                .containsEntry("after_sale_id", "bigint")
                .containsEntry("package_seq", "int")
                .containsEntry("company_code", "varchar(32)")
                .containsEntry("waybill_no", "varchar(64)")
                .containsEntry("shipped_by", "bigint")
                .containsEntry("shipped_at", "datetime(3)")
                .containsEntry("track_subscribed", "tinyint(1)")
                .containsEntry("track_state", "varchar(8)")
                .containsEntry("track_state_name", "varchar(32)")
                .containsEntry("last_track_at", "datetime(3)")
                .containsEntry("signed_at", "datetime(3)")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("ful_shipment")).containsExactlyInAnyOrder(
                "0:id",
                "0:merchant_id,shop_order_id,shipment_type,package_seq",
                "1:merchant_id,shop_order_id",
                "1:company_code,waybill_no",
                "1:merchant_id,after_sale_id");

        assertThat(columns("ful_shipment_item")).hasSize(9)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("shipment_id", "bigint")
                .containsEntry("item_order_id", "bigint")
                .containsEntry("quantity", "int")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("ful_shipment_item")).containsExactlyInAnyOrder(
                "0:id",
                "1:merchant_id,shipment_id",
                "1:merchant_id,item_order_id");
    }

    @Test
    void paymentTablesMatchTheDataModel() {
        assertThat(columns("pay_payment")).hasSize(24)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("pay_no", "char(20)")
                .containsEntry("pay_order_id", "bigint")
                .containsEntry("channel", "varchar(32)")
                .containsEntry("scene", "varchar(32)")
                .containsEntry("sub_mchid", "varchar(32)")
                .containsEntry("payer_id", "bigint")
                .containsEntry("amount", "bigint")
                .containsEntry("paid_amount", "bigint")
                .containsEntry("refunded_amount", "bigint")
                .containsEntry("status", "varchar(32)")
                .containsEntry("prepay_id", "varchar(64)")
                .containsEntry("pay_url", "varchar(512)")
                .containsEntry("channel_trade_no", "varchar(64)")
                .containsEntry("expire_at", "datetime(3)")
                .containsEntry("paid_at", "datetime(3)")
                .containsEntry("close_reason", "varchar(64)")
                .containsEntry("success_order_id", "bigint")
                .containsEntry("version", "int")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("pay_payment")).containsExactlyInAnyOrder(
                "0:id", "0:pay_no", "0:channel,channel_trade_no", "0:merchant_id,success_order_id",
                "1:merchant_id,pay_order_id", "1:status,created_at");

        assertThat(columns("pay_refund")).hasSize(18)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("refund_no", "char(20)")
                .containsEntry("payment_id", "bigint")
                .containsEntry("pay_order_id", "bigint")
                .containsEntry("after_sale_id", "bigint")
                .containsEntry("sub_mchid", "varchar(32)")
                .containsEntry("refund_type", "varchar(32)")
                .containsEntry("amount", "bigint")
                .containsEntry("status", "varchar(32)")
                .containsEntry("channel_refund_no", "varchar(64)")
                .containsEntry("reason", "varchar(128)")
                .containsEntry("refunded_at", "datetime(3)")
                .containsEntry("version", "int")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("pay_refund")).containsExactlyInAnyOrder(
                "0:id", "0:refund_no", "1:merchant_id,payment_id",
                "1:merchant_id,after_sale_id", "1:status,created_at");

        assertThat(columns("pay_notify_log")).containsOnlyKeys(
                        "id", "channel", "notify_type", "notification_id", "biz_no",
                        "raw_body", "signature_valid", "process_result", "error_msg", "cost_ms", "created_at")
                .containsEntry("id", "bigint")
                .containsEntry("channel", "varchar(32)")
                .containsEntry("notify_type", "varchar(16)")
                .containsEntry("notification_id", "varchar(64)")
                .containsEntry("biz_no", "varchar(64)")
                .containsEntry("raw_body", "text")
                .containsEntry("signature_valid", "tinyint(1)")
                .containsEntry("process_result", "varchar(64)")
                .containsEntry("error_msg", "varchar(255)")
                .containsEntry("cost_ms", "int")
                .containsEntry("created_at", "datetime(3)")
                .doesNotContainKey("merchant_id")
                .doesNotContainKey("deleted");
        assertThat(orderIndexes("pay_notify_log")).containsExactlyInAnyOrder(
                "0:id", "1:biz_no", "1:notification_id", "1:created_at");
    }

    @Test
    void payPaymentAllowsMultipleCreatedAttemptsButRejectsSecondSuccess() {
        long merchantId = 99120001L;
        long payOrderId = 99120002L;
        long firstId = 99120011L;
        long secondId = 99120012L;
        try {
            String insertSql = """
                    INSERT INTO pay_payment (id, merchant_id, pay_no, pay_order_id, channel, scene, sub_mchid, amount, status,
                        created_at, updated_at)
                    VALUES (?, ?, ?, ?, 'WECHAT_MOCK', 'H5', '1900000109', 100, ?, NOW(3), NOW(3))
                    """;
            jdbc.sql(insertSql).params(firstId, merchantId, "20261216220000000001", payOrderId, "CREATED").update();
            jdbc.sql(insertSql).params(secondId, merchantId, "20261216220000000002", payOrderId, "CREATED").update();

            List<Long> generatedBefore = jdbc.sql("SELECT success_order_id FROM pay_payment WHERE id IN (?, ?) ORDER BY id")
                    .params(firstId, secondId).query(Long.class).list();
            assertThat(generatedBefore).containsExactly(null, null);

            List<Long> refundedAmounts = jdbc.sql("SELECT refunded_amount FROM pay_payment WHERE id IN (?, ?) ORDER BY id")
                    .params(firstId, secondId).query(Long.class).list();
            assertThat(refundedAmounts).containsExactly(0L, 0L);

            jdbc.sql("UPDATE pay_payment SET status = 'SUCCESS', updated_at = NOW(3) WHERE id = ?")
                    .param(firstId).update();
            assertThat(jdbc.sql("SELECT success_order_id FROM pay_payment WHERE id = ?")
                    .param(firstId).query(Long.class).single()).isEqualTo(payOrderId);

            assertThatThrownBy(() -> jdbc.sql("UPDATE pay_payment SET status = 'SUCCESS', updated_at = NOW(3) WHERE id = ?")
                    .param(secondId).update())
                    .isInstanceOf(DuplicateKeyException.class)
                    .hasMessageContaining("uk_pay_payment_single_success");
        } finally {
            jdbc.sql("DELETE FROM pay_payment WHERE id IN (?, ?)").params(firstId, secondId).update();
        }
    }

    @Test
    void payPaymentChannelTradeNoAllowsMultipleNullsButRejectsDuplicateNonNull() {
        long merchantId = 99120021L;
        long firstOrderId = 99120022L;
        long secondOrderId = 99120023L;
        long firstId = 99120031L;
        long secondId = 99120032L;
        try {
            String insertSql = """
                    INSERT INTO pay_payment (id, merchant_id, pay_no, pay_order_id, channel, scene, sub_mchid, amount, status,
                        channel_trade_no, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 'WECHAT_MOCK', 'H5', '1900000109', 100, 'CREATED', NULL, NOW(3), NOW(3))
                    """;
            jdbc.sql(insertSql).params(firstId, merchantId, "20261216220000000011", firstOrderId).update();
            jdbc.sql(insertSql).params(secondId, merchantId, "20261216220000000012", secondOrderId).update();

            List<String> tradeNosBefore = jdbc.sql("SELECT channel_trade_no FROM pay_payment WHERE id IN (?, ?) ORDER BY id")
                    .params(firstId, secondId).query(String.class).list();
            assertThat(tradeNosBefore).containsExactly(null, null);

            jdbc.sql("UPDATE pay_payment SET channel_trade_no = ?, updated_at = NOW(3) WHERE id = ?")
                    .params("WX_TRADE_99120031", firstId).update();

            assertThatThrownBy(() -> jdbc.sql("UPDATE pay_payment SET channel_trade_no = ?, updated_at = NOW(3) WHERE id = ?")
                    .params("WX_TRADE_99120031", secondId).update())
                    .isInstanceOf(DuplicateKeyException.class)
                    .hasMessageContaining("uk_pay_payment_channel_trade");
        } finally {
            jdbc.sql("DELETE FROM pay_payment WHERE id IN (?, ?)").params(firstId, secondId).update();
        }
    }

    @Test
    void orderTablesMatchTheThreeLevelModel() {
        assertThat(columns("ord_order")).hasSize(52)
                .containsEntry("order_no", "char(18)")
                .containsEntry("level", "varchar(16)")
                .containsEntry("parent_order_id", "bigint")
                .containsEntry("pay_order_id", "bigint")
                .containsEntry("snapshot_id", "bigint")
                .containsEntry("quantity", "int")
                .containsEntry("pay_amount", "bigint")
                .containsEntry("promotion_detail", "json")
                .containsEntry("expired_at", "datetime(3)")
                .containsEntry("pickup_date", "date")
                .containsEntry("pickup_slot_start", "time")
                .containsEntry("pickup_slot_end", "time")
                .containsEntry("extra", "json")
                .containsEntry("version", "int");
        assertThat(columns("ord_order_address")).hasSize(18)
                .containsEntry("order_id", "bigint")
                .containsEntry("address_type", "varchar(16)")
                .containsEntry("district_code", "varchar(12)")
                .containsEntry("district", "varchar(64)")
                .containsEntry("street", "varchar(255)")
                .containsEntry("detail", "varchar(255)");
        assertThat(columns("ord_order_operate_log")).hasSize(14)
                .containsEntry("level", "varchar(16)")
                .containsEntry("operator_id", "bigint")
                .containsEntry("from_content", "json")
                .containsEntry("to_content", "json");
        assertThat(orderIndexes("ord_order")).containsExactlyInAnyOrder(
                "0:id", "0:order_no", "1:merchant_id,level,status,created_at",
                "1:merchant_id,level,location_id,status", "1:merchant_id,parent_order_id",
                "1:merchant_id,customer_id,level,created_at", "1:level,status,expired_at");
        assertThat(orderIndexes("ord_order_address")).containsExactlyInAnyOrder(
                "0:id", "0:merchant_id,order_id,address_type");
        assertThat(orderIndexes("ord_order_operate_log")).containsExactlyInAnyOrder(
                "0:id", "1:merchant_id,order_id");
    }

    private List<String> orderIndexes(String table) {
        return jdbc.sql("""
                SELECT CONCAT(non_unique, ':', GROUP_CONCAT(column_name ORDER BY seq_in_index))
                FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = ?
                GROUP BY index_name, non_unique
                """).param(table).query(String.class).list();
    }

    @Test
    void itemSnapshotsAreUniquePerMerchantAndDigest() {
        assertThat(columns("ord_item_snapshot"))
                .hasSize(17)
                .containsEntry("id", "bigint")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("md5", "char(32)")
                .containsEntry("title", "varchar(128)")
                .containsEntry("image_key", "varchar(255)")
                .containsEntry("spec_text", "varchar(255)")
                .containsEntry("spec_json", "json")
                .containsEntry("options_json", "json")
                .containsEntry("original_price", "bigint")
                .containsEntry("price", "bigint")
                .containsEntry("seven_day_return", "tinyint(1)")
                .containsEntry("presale_lead_minutes", "int")
                .containsEntry("detail", "json")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint");
        assertThat(uniqueIndexColumns("ord_item_snapshot")).containsExactly("id", "merchant_id", "md5");
    }

    @Test
    void cartItemsAreUniquePerCustomerSkuAndOptions() {
        assertThat(columns("ord_cart_item"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("customer_id", "bigint")
                .containsEntry("hq_product_id", "bigint")
                .containsEntry("hq_sku_id", "bigint")
                .containsEntry("options_json", "json")
                .containsEntry("options_hash", "char(32)")
                .containsEntry("qty", "int")
                .containsEntry("selected", "tinyint(1)");
        assertThat(uniqueIndexColumns("ord_cart_item"))
                .containsExactly("id", "merchant_id", "customer_id", "hq_sku_id", "options_hash");
        assertThat(indexColumns("ord_cart_item"))
                .containsExactly("merchant_id", "customer_id", "merchant_id", "customer_id", "hq_sku_id", "options_hash");
    }

    @Test
    void homeConfigIsUniquePerMerchant() {
        assertThat(columns("mall_home_config"))
                .containsEntry("banners", "json")
                .containsEntry("category_entries", "json")
                .containsEntry("product_groups", "json")
                .containsEntry("notice", "varchar(255)")
                .containsEntry("published_at", "datetime(3)");
        assertThat(uniqueIndexColumns("mall_home_config")).containsExactlyInAnyOrder("id", "merchant_id");
    }

    @Test
    void memberTablesMatchTheDataModel() {
        assertThat(columns("mbr_member"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("customer_id", "bigint")
                .containsEntry("phone_last4", "char(4)")
                .containsEntry("points_balance", "int")
                .containsEntry("total_paid_amount", "bigint")
                .containsEntry("order_count", "int");
        List<String> phoneLast4Idx = jdbc.sql("SELECT column_name FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name = 'mbr_member' "
                        + "AND index_name = 'idx_merchant_phone_last4' ORDER BY seq_in_index")
                .query(String.class).list();
        assertThat(phoneLast4Idx).containsExactly("merchant_id", "phone_last4");
    }

    @Test
    void platMerchantMatchesTheDataModel() {
        Map<String, String> columns = columns("plat_merchant");

        assertThat(columns).containsEntry("id", "bigint")
                .containsEntry("shop_code", "varchar(32)")
                .containsEntry("name", "varchar(64)")
                .containsEntry("logo_key", "varchar(255)")
                .containsEntry("business_mode", "varchar(32)")
                .containsEntry("inventory_mode", "varchar(32)")
                .containsEntry("inventory_mode_locked", "tinyint(1)")
                .containsEntry("express_enabled", "tinyint(1)")
                .containsEntry("pickup_enabled", "tinyint(1)")
                .containsEntry("plan_id", "bigint")
                .containsEntry("plan_expire_at", "datetime(3)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("wx_sub_mchid", "varchar(32)")
                .containsEntry("application_id", "bigint")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)")
                .containsEntry("created_by", "bigint")
                .containsEntry("updated_by", "bigint")
                .containsEntry("deleted", "tinyint(1)")
                .doesNotContainKey("merchant_id");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                        + "AND table_name = 'plat_merchant' AND column_name = 'shop_code' AND non_unique = 0")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void outboxTableMatchesTheDataModel() {
        assertThat(columns("sys_mq_outbox"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("topic", "varchar(64)")
                .containsEntry("tag", "varchar(64)")
                .containsEntry("msg_key", "varchar(64)")
                .containsEntry("payload", "json")
                .containsEntry("deliver_at", "datetime(3)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("retry_count", "int");
    }

    @Test
    void customerTablesMatchTheDataModel() {
        assertThat(columns("auth_customer"))
                .containsEntry("id", "bigint")
                .containsEntry("phone", "varchar(20)")
                .containsEntry("nickname", "varchar(64)")
                .containsEntry("avatar_key", "varchar(255)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("created_at", "datetime(3)")
                .doesNotContainKey("merchant_id");
        assertThat(uniqueIndexColumns("auth_customer")).contains("phone");

        assertThat(columns("auth_customer_address"))
                .containsEntry("customer_id", "bigint")
                .containsEntry("receiver_name", "varchar(64)")
                .containsEntry("receiver_phone", "varchar(20)")
                .containsEntry("province_code", "varchar(12)")
                .containsEntry("city_code", "varchar(12)")
                .containsEntry("district_code", "varchar(12)")
                .containsEntry("detail", "varchar(255)")
                .containsEntry("is_default", "tinyint(1)")
                .containsEntry("deleted", "tinyint(1)")
                .doesNotContainKey("merchant_id");
        assertThat(indexColumns("auth_customer_address")).contains("customer_id");
    }

    @Test
    void smsLogAndRegionTablesMatchTheDataModel() {
        assertThat(columns("sys_sms_log")).containsOnlyKeys(
                        "id", "phone", "scene", "content_masked", "provider", "status", "created_at")
                .containsEntry("phone", "varchar(20)")
                .containsEntry("scene", "varchar(32)")
                .containsEntry("provider", "varchar(32)")
                .containsEntry("status", "varchar(32)")
                .containsEntry("created_at", "datetime(3)");
        assertThat(indexColumns("sys_sms_log")).contains("phone", "created_at");

        assertThat(columns("sys_region")).containsOnlyKeys("code", "parent_code", "name", "level")
                .containsEntry("code", "varchar(12)")
                .containsEntry("parent_code", "varchar(12)");
        assertThat(uniqueIndexColumns("sys_region")).containsExactly("code");
    }

    @Test
    void notificationLogTableMatchesTheDataModel() {
        assertThat(columns("sys_notification_log")).containsOnlyKeys(
                        "id", "event_id", "merchant_id", "receiver_phone", "template_code", "params",
                        "status", "retry_count", "fail_reason", "created_at", "updated_at", "created_by", "updated_by")
                .containsEntry("event_id", "varchar(64)")
                .containsEntry("merchant_id", "bigint")
                .containsEntry("receiver_phone", "varchar(20)")
                .containsEntry("template_code", "varchar(64)")
                .containsEntry("params", "json")
                .containsEntry("status", "varchar(16)")
                .containsEntry("retry_count", "int")
                .containsEntry("fail_reason", "varchar(255)")
                .containsEntry("created_at", "datetime(3)")
                .containsEntry("updated_at", "datetime(3)");
        assertThat(uniqueIndexColumns("sys_notification_log")).contains("event_id");
        assertThat(indexColumns("sys_notification_log")).containsSubsequence("merchant_id", "created_at");
    }

    @Test
    void freightTablesMatchTheDataModel() {
        assertThat(columns("ful_freight_template"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("name", "varchar(64)")
                .containsEntry("charge_type", "varchar(32)")
                .containsEntry("free_threshold_amount", "bigint")
                .containsEntry("deleted", "tinyint(1)");
        assertThat(indexColumns("ful_freight_template").getFirst()).isEqualTo("merchant_id");

        assertThat(columns("ful_freight_rule"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("template_id", "bigint")
                .containsEntry("region_codes", "json")
                .containsEntry("is_default", "tinyint(1)")
                .containsEntry("first_unit", "int")
                .containsEntry("first_fee", "bigint")
                .containsEntry("additional_unit", "int")
                .containsEntry("additional_fee", "bigint")
                .containsEntry("deliverable", "tinyint(1)");
        assertThat(indexColumns("ful_freight_rule")).containsExactly("merchant_id", "template_id");

        assertThat(columns("ful_logistics_company"))
                .containsEntry("code", "varchar(32)")
                .containsEntry("name", "varchar(64)")
                .containsEntry("provider_code", "varchar(32)")
                .containsEntry("sort", "int")
                .containsEntry("enabled", "tinyint(1)")
                .doesNotContainKey("merchant_id");
        assertThat(uniqueIndexColumns("ful_logistics_company")).contains("code");
    }

    @Test
    void staffLocationRelationMatchesTheDataModel() {
        assertThat(columns("auth_staff_location_relation")).containsEntry("merchant_id", "bigint")
                .containsEntry("staff_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("created_at", "datetime(3)");
        assertThat(uniqueIndexColumns("auth_staff_location_relation")).containsSubsequence("merchant_id", "staff_id", "location_id");
        // 商户业务表的索引以 merchant_id 开头
        assertThat(indexColumns("auth_staff_location_relation")).startsWith("merchant_id");
    }

    @Test
    void pickupSlotTablesMatchTheDataModel() {
        assertThat(columns("store_pickup_slot_rule"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("weekdays", "varchar(16)")
                .containsEntry("start_time", "time")
                .containsEntry("end_time", "time")
                .containsEntry("slot_minutes", "int")
                .containsEntry("capacity_per_slot", "int");
        assertThat(indexColumns("store_pickup_slot_rule")).startsWith("merchant_id");

        assertThat(columns("store_pickup_blackout"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("blackout_date", "date")
                .containsEntry("reason", "varchar(128)");
        assertThat(uniqueIndexColumns("store_pickup_blackout"))
                .containsSubsequence("merchant_id", "location_id", "blackout_date");

        assertThat(columns("store_pickup_slot_booking"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("slot_date", "date")
                .containsEntry("slot_start", "time")
                .containsEntry("capacity", "int")
                .containsEntry("booked", "int");
        assertThat(uniqueIndexColumns("store_pickup_slot_booking"))
                .containsSubsequence("merchant_id", "location_id", "slot_date", "slot_start");

        assertThat(columns("store_pickup_slot_reservation"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("slot_date", "date")
                .containsEntry("slot_start", "time")
                .containsEntry("biz_no", "varchar(64)")
                .containsEntry("status", "varchar(16)");
        assertThat(uniqueIndexColumns("store_pickup_slot_reservation"))
                .containsSubsequence("merchant_id", "biz_no");
    }

    @Test
    void inventoryTablesMatchTheDataModel() {
        assertThat(columns("inv_sku_stock"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("sku_id", "bigint")
                .containsEntry("available", "int")
                .containsEntry("warn_threshold", "int")
                .containsEntry("version", "int")
                .containsEntry("deleted", "tinyint(1)");
        assertThat(uniqueIndexColumns("inv_sku_stock")).containsSubsequence("merchant_id", "location_id", "sku_id");
        assertThat(indexColumns("inv_sku_stock")).startsWith("merchant_id");

        assertThat(columns("inv_stock_ledger"))
                .containsEntry("merchant_id", "bigint")
                .containsEntry("location_id", "bigint")
                .containsEntry("sku_id", "bigint")
                .containsEntry("change_qty", "int")
                .containsEntry("balance_after", "int")
                .containsEntry("biz_type", "varchar(32)")
                .containsEntry("biz_no", "varchar(64)")
                .containsEntry("reason", "varchar(255)")
                .containsEntry("operator_id", "bigint")
                .doesNotContainKey("deleted");
        assertThat(uniqueIndexColumns("inv_stock_ledger")).containsSubsequence("merchant_id", "biz_type", "biz_no", "sku_id");
        assertThat(indexColumns("inv_stock_ledger")).startsWith("merchant_id");
    }

    private List<String> indexColumns(String table) {
        return jdbc.sql("SELECT column_name FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = ? AND index_name <> 'PRIMARY' ORDER BY index_name, seq_in_index").param(table)
                .query(String.class).list();
    }

    private List<String> uniqueIndexColumns(String table) {
        return jdbc.sql("SELECT column_name FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = ? AND non_unique = 0 ORDER BY index_name, seq_in_index").param(table)
                .query(String.class).list();
    }

    @Test
    void tablesUseInnoDbAndUtf8mb4() {
        List<Map<String, Object>> tables = jdbc.sql("SELECT table_name AS t, engine AS e, table_collation AS c "
                + "FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history'")
                .query().listOfRows();

        assertThat(tables).hasSize(57).allSatisfy(row -> {
            assertThat(row.get("e")).isEqualTo("InnoDB");
            assertThat(row.get("c")).isEqualTo("utf8mb4_0900_ai_ci");
        });
    }

    @Test
    void sessionTimeZoneIsShanghai() {
        assertThat(jdbc.sql("SELECT TIME_FORMAT(TIMEDIFF(NOW(), UTC_TIMESTAMP()), '%H:%i')").query(String.class).single())
                .isEqualTo("08:00");
    }

    private JsonNode docs(String group) throws Exception {
        MvcResult result = mvc.perform(get("/v3/api-docs/" + group)).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void cartDocumentsAllOperationsAndRequiredWriteKeys() throws Exception {
        JsonNode paths = docs("mall").get("paths");
        String cart = "/api/mall/v1/{shopCode}/cart";
        assertThat(paths.get(cart).has("get")).isTrue();
        for (String operation : List.of("post /items", "put /items/{id}", "delete /items/{id}",
                "patch /selection", "post /items/clear-invalid")) {
            String[] parts = operation.split(" ");
            JsonNode params = paths.get(cart + parts[1]).get(parts[0]).get("parameters");
            assertThat(params.values()).anyMatch(parameter -> parameter.get("name").asString().equals("Idempotency-Key")
                    && parameter.get("in").asString().equals("header") && parameter.get("required").asBoolean());
        }
    }

    @Test
    void openApiIsGroupedByPlatformMerchantAndMall() throws Exception {
        JsonNode platform = docs("platform").get("paths");
        JsonNode merchant = docs("merchant").get("paths");
        JsonNode mall = docs("mall").get("paths");

        assertThat(platform.propertyNames()).isNotEmpty().allMatch(p -> p.startsWith("/api/platform/v1/"));
        assertThat(merchant.propertyNames()).contains("/api/merchant/v1/demo-notes", "/api/merchant/v1/demo-notes/{id}")
                .allMatch(p -> p.startsWith("/api/merchant/v1/"));
        // C 端接口都在店铺路径下；例外是不属于任何店铺的平台级接口：行政区划、物流公司、商户入驻申请（申请时还没有店铺）
        assertThat(mall.propertyNames())
                .contains("/api/mall/v1/{shopCode}/auth/sms-code", "/api/mall/v1/{shopCode}/auth/login-by-sms",
                        "/api/mall/v1/{shopCode}/me", "/api/mall/v1/{shopCode}/addresses",
                        "/api/mall/v1/{shopCode}/addresses/{id}", "/api/mall/v1/{shopCode}/addresses/{id}/default",
                        "/api/mall/v1/regions", "/api/mall/v1/logistics-companies", "/api/mall/v1/{shopCode}/shop",
                        "/api/mall/v1/{shopCode}/shop/summary", "/api/mall/v1/{shopCode}/home",
                        "/api/mall/v1/{shopCode}/stores", "/api/mall/v1/{shopCode}/locations",
                        "/api/mall/v1/{shopCode}/locations/{id}/pickup-slots",
                        "/api/mall/v1/{shopCode}/products", "/api/mall/v1/{shopCode}/catalog/products",
                        "/api/mall/v1/{shopCode}/catalog/products/{hqProductId}",
                        "/api/mall/v1/merchant-applications")
                .allMatch(p -> p.startsWith("/api/mall/v1/{shopCode}/") || p.equals("/api/mall/v1/regions")
                        || p.equals("/api/mall/v1/logistics-companies") || p.startsWith("/api/mall/v1/merchant-applications"));
        assertThat(platform.propertyNames()).contains(
                "/api/platform/v1/auth/login", "/api/platform/v1/plans", "/api/platform/v1/plans/{id}",
                "/api/platform/v1/plans/{id}/status", "/api/platform/v1/merchant-applications",
                "/api/platform/v1/merchant-applications/{id}", "/api/platform/v1/merchant-applications/{id}/approve",
                "/api/platform/v1/merchant-applications/{id}/reject", "/api/platform/v1/merchants",
                "/api/platform/v1/merchants/{id}", "/api/platform/v1/merchants/{id}/suspend",
                "/api/platform/v1/merchants/{id}/resume", "/api/platform/v1/merchants/{id}/plan");
        assertThat(merchant.propertyNames()).contains(
                "/api/merchant/v1/settings",
                "/api/merchant/v1/shop-setup/progress",
                "/api/merchant/v1/decoration/home",
                "/api/merchant/v1/inventory/stocks",
                "/api/merchant/v1/inventory/stocks/adjust",
                "/api/merchant/v1/inventory/stocks/batch-init",
                "/api/merchant/v1/inventory/stocks/warn-threshold",
                "/api/merchant/v1/inventory/ledgers",
                "/api/merchant/v1/coupons",
                "/api/merchant/v1/full-reductions");

        // 分页参数以查询参数形式出现在文档里
        List<String> params = new java.util.ArrayList<>();
        merchant.get("/api/merchant/v1/demo-notes").get("get").get("parameters").forEach(p -> params.add(p.get("name").asString()));
        assertThat(params).contains("pageNo", "pageSize", "sort", "status");

        mvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(jsonPath("$.urls[*].url").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "/v3/api-docs/platform", "/v3/api-docs/merchant", "/v3/api-docs/mall")));
    }

    @Test
    void healthEndpointIsPublicButOtherActuatorEndpointsAreNot() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }
}
