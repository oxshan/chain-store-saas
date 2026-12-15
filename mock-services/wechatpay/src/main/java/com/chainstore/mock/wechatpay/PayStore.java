package com.chainstore.mock.wechatpay;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 子商户、订单、退款的存取。状态变更都用带条件的 UPDATE，不"先查再改"。 */
@Component
public class PayStore {

    public static final int MAX_LIST_SIZE = 200;

    private final JdbcClient jdbc;

    public PayStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record SubMerchant(String subMchid, String name, LocalDateTime createdAt) {
    }

    public record Order(long id, String spMchid, String spAppid, String subMchid, String subAppid, String outTradeNo,
            String transactionId, String prepayId, String tradeType, String tradeState, String description, String attach,
            long total, long refunded, String notifyUrl, String payerOpenid, LocalDateTime timeExpire,
            LocalDateTime successTime, LocalDateTime createdAt) {
    }

    public record Refund(long id, String refundId, String spMchid, String subMchid, String outRefundNo, String outTradeNo,
            String transactionId, String reason, String notifyUrl, long refund, long total, String status,
            LocalDateTime successTime, LocalDateTime createdAt) {
    }

    // ---- 子商户 ----

    public void insertSubMerchant(String subMchid, String name, LocalDateTime now) {
        jdbc.sql("INSERT INTO sub_merchant (sub_mchid, name, created_at) VALUES (?, ?, ?)").params(subMchid, name, now).update();
    }

    public Optional<SubMerchant> findSubMerchant(String subMchid) {
        return jdbc.sql("SELECT sub_mchid, name, created_at FROM sub_merchant WHERE sub_mchid = ?").param(subMchid)
                .query(PayStore::subMerchant).optional();
    }

    public List<SubMerchant> recentSubMerchants() {
        return jdbc.sql("SELECT sub_mchid, name, created_at FROM sub_merchant ORDER BY id DESC LIMIT " + MAX_LIST_SIZE)
                .query(PayStore::subMerchant).list();
    }

    // ---- 订单 ----

    public void insertOrder(Order o, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO pay_order (sp_mchid, sp_appid, sub_mchid, sub_appid, out_trade_no, prepay_id, trade_type, trade_state,
                    description, attach, total, notify_url, payer_openid, time_expire, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'NOTPAY', ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(o.spMchid(), o.spAppid(), o.subMchid(), o.subAppid(), o.outTradeNo(), o.prepayId(), o.tradeType(),
                        o.description(), o.attach(), o.total(), o.notifyUrl(), o.payerOpenid(), o.timeExpire(), now, now)
                .update();
    }

    public Optional<Order> findOrder(String spMchid, String outTradeNo) {
        return jdbc.sql("SELECT * FROM pay_order WHERE sp_mchid = ? AND out_trade_no = ?").params(spMchid, outTradeNo)
                .query(PayStore::order).optional();
    }

    public Optional<Order> findOrderByTransactionId(String spMchid, String transactionId) {
        return jdbc.sql("SELECT * FROM pay_order WHERE sp_mchid = ? AND transaction_id = ?").params(spMchid, transactionId)
                .query(PayStore::order).optional();
    }

    public Optional<Order> findOrderByPrepayId(String prepayId) {
        return jdbc.sql("SELECT * FROM pay_order WHERE prepay_id = ?").param(prepayId).query(PayStore::order).optional();
    }

    public List<Order> recentOrders() {
        return jdbc.sql("SELECT * FROM pay_order ORDER BY id DESC LIMIT " + MAX_LIST_SIZE).query(PayStore::order).list();
    }

    /** 未支付 → 支付成功。返回 false 说明订单已经不是未支付（重复点击、已关单）。 */
    public boolean markPaid(long id, String transactionId, String payerOpenid, LocalDateTime now) {
        return jdbc.sql("""
                UPDATE pay_order SET trade_state = 'SUCCESS', transaction_id = ?, payer_openid = COALESCE(payer_openid, ?),
                    success_time = ?, updated_at = ?
                WHERE id = ? AND trade_state = 'NOTPAY'
                """).params(transactionId, payerOpenid, now, now, id).update() == 1;
    }

    /** 未支付 → 已关闭。 */
    public boolean markClosed(long id, LocalDateTime now) {
        return jdbc.sql("UPDATE pay_order SET trade_state = 'CLOSED', updated_at = ? WHERE id = ? AND trade_state = 'NOTPAY'")
                .params(now, id).update() == 1;
    }

    /** 占用可退金额：已支付且累计退款不超过订单金额时才成功，同时把订单置为"转入退款"。 */
    public boolean reserveRefund(long id, long amount, LocalDateTime now) {
        return jdbc.sql("""
                UPDATE pay_order SET refunded = refunded + ?, trade_state = 'REFUND', updated_at = ?
                WHERE id = ? AND trade_state IN ('SUCCESS', 'REFUND') AND refunded + ? <= total
                """).params(amount, now, id, amount).update() == 1;
    }

    // ---- 退款 ----

    public void insertRefund(Refund r) {
        jdbc.sql("""
                INSERT INTO pay_refund (refund_id, sp_mchid, sub_mchid, out_refund_no, out_trade_no, transaction_id, reason,
                    notify_url, refund, total, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PROCESSING', ?)
                """)
                .params(r.refundId(), r.spMchid(), r.subMchid(), r.outRefundNo(), r.outTradeNo(), r.transactionId(), r.reason(),
                        r.notifyUrl(), r.refund(), r.total(), r.createdAt())
                .update();
    }

    public Optional<Refund> findRefund(String spMchid, String outRefundNo) {
        return jdbc.sql("SELECT * FROM pay_refund WHERE sp_mchid = ? AND out_refund_no = ?").params(spMchid, outRefundNo)
                .query(PayStore::refund).optional();
    }

    public List<Refund> recentRefunds() {
        return jdbc.sql("SELECT * FROM pay_refund ORDER BY id DESC LIMIT " + MAX_LIST_SIZE).query(PayStore::refund).list();
    }

    /** 处理中、且申请时间不晚于 before 的退款。 */
    public List<Refund> processingRefunds(LocalDateTime before) {
        return jdbc.sql("SELECT * FROM pay_refund WHERE status = 'PROCESSING' AND created_at <= ? ORDER BY id LIMIT 50")
                .param(before).query(PayStore::refund).list();
    }

    /** 处理中 → 退款成功。 */
    public boolean markRefundSucceeded(long id, LocalDateTime now) {
        return jdbc.sql("UPDATE pay_refund SET status = 'SUCCESS', success_time = ? WHERE id = ? AND status = 'PROCESSING'")
                .params(now, id).update() == 1;
    }

    private static SubMerchant subMerchant(ResultSet rs, int i) throws SQLException {
        return new SubMerchant(rs.getString("sub_mchid"), rs.getString("name"), rs.getObject("created_at", LocalDateTime.class));
    }

    private static Order order(ResultSet rs, int i) throws SQLException {
        return new Order(rs.getLong("id"), rs.getString("sp_mchid"), rs.getString("sp_appid"), rs.getString("sub_mchid"),
                rs.getString("sub_appid"), rs.getString("out_trade_no"), rs.getString("transaction_id"), rs.getString("prepay_id"),
                rs.getString("trade_type"), rs.getString("trade_state"), rs.getString("description"), rs.getString("attach"),
                rs.getLong("total"), rs.getLong("refunded"), rs.getString("notify_url"), rs.getString("payer_openid"),
                rs.getObject("time_expire", LocalDateTime.class), rs.getObject("success_time", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class));
    }

    private static Refund refund(ResultSet rs, int i) throws SQLException {
        return new Refund(rs.getLong("id"), rs.getString("refund_id"), rs.getString("sp_mchid"), rs.getString("sub_mchid"),
                rs.getString("out_refund_no"), rs.getString("out_trade_no"), rs.getString("transaction_id"), rs.getString("reason"),
                rs.getString("notify_url"), rs.getLong("refund"), rs.getLong("total"), rs.getString("status"),
                rs.getObject("success_time", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class));
    }
}
