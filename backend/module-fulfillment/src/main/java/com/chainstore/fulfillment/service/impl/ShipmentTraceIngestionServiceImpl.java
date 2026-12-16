package com.chainstore.fulfillment.service.impl;

import com.chainstore.common.mq.MqOutbox;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.TrackNode;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackStates;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.mapper.ShipmentTraceMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentTrace;
import com.chainstore.fulfillment.service.ShipmentTraceIngestionService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 物流轨迹幂等入库、包裹状态更新与首次签收事件发布实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShipmentTraceIngestionServiceImpl implements ShipmentTraceIngestionService {

    private static final DateTimeFormatter HASH_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_CONTEXT_LEN = 500;
    private static final int MAX_STATE_LEN = 8;
    private static final int MAX_STATE_NAME_LEN = 32;
    private static final int MAX_AREA_NAME_LEN = 128;

    private final ShipmentMapper shipmentMapper;
    private final ShipmentTraceMapper shipmentTraceMapper;
    private final MqOutbox mqOutbox;
    private final Clock clock;
    private final LogisticsCompanyQueryMapper companyMapper;

    /** 计算轨迹去重哈希：{@code md5(trace_time + context)}（32 位小写十六进制）。 */
    public static String computeTraceHash(LocalDateTime traceTime, String context) {
        String raw = HASH_TIME_FORMATTER.format(traceTime) + (context == null ? "" : context);
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    @Transactional
    public boolean applyTrackResult(Long shipmentId, TrackResult result) {
        if (shipmentId == null || result == null) {
            return false;
        }
        Shipment shipment = shipmentMapper.selectByIdForUpdate(shipmentId);
        if (shipment == null) {
            log.warn("包裹不存在，忽略轨迹入库: shipmentId={}", shipmentId);
            return false;
        }
        if (!shipment.getWaybillNo().equals(result.waybillNo())
                || !hasUniqueWaybill(shipment, result.providerCompanyCode())) {
            return false;
        }

        List<TrackNode> nodes = result.nodes();
        Map<String, ShipmentTrace> candidates = new LinkedHashMap<>();
        LocalDateTime latestTraceTime = shipment.getLastTrackAt();
        TrackNode latestNode = null;
        for (TrackNode node : nodes) {
            if (node == null || node.time() == null || node.context() == null || node.context().isBlank()) {
                continue;
            }
            String context = truncate(node.context().trim(), MAX_CONTEXT_LEN);
            String hash = computeTraceHash(node.time(), context);
            candidates.computeIfAbsent(hash, k -> {
                ShipmentTrace trace = new ShipmentTrace();
                trace.setShipmentId(shipment.getId());
                trace.setTraceTime(node.time());
                trace.setContext(context);
                trace.setState(truncate(node.stateCode(), MAX_STATE_LEN));
                trace.setAreaName(truncate(node.areaName(), MAX_AREA_NAME_LEN));
                trace.setTraceHash(hash);
                return trace;
            });
            if (latestNode == null || node.time().isAfter(latestNode.time())) {
                latestNode = node;
            }
            if (latestTraceTime == null || node.time().isAfter(latestTraceTime)) {
                latestTraceTime = node.time();
            }
        }

        if (!candidates.isEmpty()) {
            Set<String> existingHashes = new HashSet<>(
                    shipmentTraceMapper.selectExistingHashes(shipment.getId(), candidates.keySet()));
            for (Map.Entry<String, ShipmentTrace> entry : candidates.entrySet()) {
                if (existingHashes.contains(entry.getKey())) {
                    continue;
                }
                try {
                    shipmentTraceMapper.insert(entry.getValue());
                } catch (DuplicateKeyException ignored) {
                    // 并发重复推送时由唯一索引 uk_ful_shipment_trace_hash 兜底幂等
                }
            }
        }

        String trackState = resolveTrackState(result, latestNode, shipment);
        String trackStateName = resolveTrackStateName(trackState, latestNode, shipment);
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime newSignedAt = null;
        boolean signedNow = TrackStates.isSigned(trackState) || result.signed();
        if (signedNow && shipment.getSignedAt() == null) {
            newSignedAt = resolveSignedAt(nodes, latestTraceTime, now);
        }

        shipmentMapper.updateTrackStatus(
                shipment.getId(),
                truncate(trackState, MAX_STATE_LEN),
                truncate(trackStateName, MAX_STATE_NAME_LEN),
                latestTraceTime,
                newSignedAt,
                now);

        if (newSignedAt != null && ShipmentType.DELIVERY.name().equals(shipment.getShipmentType())) {
            String eventId = ShipmentSignedEvent.TOPIC + ":" + shipment.getId();
            ShipmentSignedEvent event = ShipmentSignedEvent.builder()
                    .eventId(eventId)
                    .merchantId(shipment.getMerchantId())
                    .shipmentId(shipment.getId())
                    .shopOrderId(shipment.getShopOrderId())
                    .signedAt(newSignedAt)
                    .build();
            mqOutbox.publish(ShipmentSignedEvent.TOPIC, null, eventId, event);
            log.info("发货包裹首次签收，已登记 shipment-signed 事件: shipmentId={} shopOrderId={} signedAt={}",
                    shipment.getId(), shipment.getShopOrderId(), newSignedAt);
        }
        return true;
    }

    @Override
    public boolean hasUniqueWaybill(Shipment shipment, String providerCode) {
        if (providerCode == null || providerCode.isBlank()) {
            return false;
        }
        boolean found = false;
        for (LogisticsCompany company : companyMapper.selectByProviderCode(providerCode)) {
            List<Shipment> matches = shipmentMapper.selectByCompanyAndWaybillAcrossMerchants(
                    company.getCode(), shipment.getWaybillNo());
            if (matches.isEmpty()) {
                continue;
            }
            if (found || matches.size() != 1 || !matches.getFirst().getId().equals(shipment.getId())) {
                return false;
            }
            found = true;
        }
        return found;
    }

    private static String resolveTrackState(TrackResult result, TrackNode latestNode, Shipment shipment) {
        if (result.state() != null && !result.state().isBlank()) {
            return result.state().trim();
        }
        if (latestNode != null && latestNode.stateCode() != null && !latestNode.stateCode().isBlank()) {
            return latestNode.stateCode().trim();
        }
        return shipment.getTrackState();
    }

    private static String resolveTrackStateName(String trackState, TrackNode latestNode, Shipment shipment) {
        if (latestNode != null && latestNode.stateName() != null && !latestNode.stateName().isBlank()) {
            if (trackState == null || trackState.equals(latestNode.stateCode())
                    || (latestNode.stateCode() != null
                            && TrackStates.basicOf(trackState).equals(TrackStates.basicOf(latestNode.stateCode())))) {
                return latestNode.stateName().trim();
            }
        }
        String defaultName = TrackStates.defaultNameOf(trackState);
        if (defaultName != null) {
            return defaultName;
        }
        if (latestNode != null && latestNode.stateName() != null && !latestNode.stateName().isBlank()) {
            return latestNode.stateName().trim();
        }
        return shipment.getTrackStateName();
    }

    private static LocalDateTime resolveSignedAt(List<TrackNode> nodes, LocalDateTime latestTraceTime, LocalDateTime now) {
        LocalDateTime signedNodeTime = null;
        for (TrackNode node : nodes) {
            if (node != null && node.time() != null && TrackStates.isSigned(node.stateCode())) {
                if (signedNodeTime == null || node.time().isAfter(signedNodeTime)) {
                    signedNodeTime = node.time();
                }
            }
        }
        if (signedNodeTime != null) {
            return signedNodeTime;
        }
        return latestTraceTime != null ? latestTraceTime : now;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
