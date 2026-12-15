package com.chainstore.store.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.store.dto.MallLocationRspDTO;
import com.chainstore.store.dto.PickupSlotRspDTO;
import com.chainstore.store.service.MallLocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "门店与自提时段（C 端）", description = "C 端选择门店（按距离排序）与查询可预约自提时段，免登录")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}")
public class MallLocationController {

    private final MallLocationService mallLocationService;

    public MallLocationController(MallLocationService mallLocationService) {
        this.mallLocationService = mallLocationService;
    }

    @Operation(summary = "可选自提门店列表", description = "仅返回营业中且支持自提的门店；传 lat / lng 时按距离由近到远排序，无坐标的门店排最后")
    @GetMapping("/locations")
    public ApiResponse<List<MallLocationRspDTO>> listLocations(
            @PathVariable String shopCode,
            @Parameter(description = "当前位置纬度") @RequestParam(required = false) BigDecimal lat,
            @Parameter(description = "当前位置经度") @RequestParam(required = false) BigDecimal lng,
            @Parameter(description = "按门店名称或地址搜索") @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(mallLocationService.listPickupStores(shopCode, lat, lng, keyword));
    }

    @Operation(summary = "门店可预约自提时段", description = "按日期展开可预约时段，排除不可预约日期与早于最早可约时间的时段，已约满返回 remaining=0")
    @GetMapping("/locations/{id}/pickup-slots")
    public ApiResponse<List<PickupSlotRspDTO>> listPickupSlots(
            @PathVariable String shopCode,
            @PathVariable long id,
            @Parameter(description = "查询起始日期（YYYY-MM-DD）；不传默认今天")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Parameter(description = "连续天数（1-30）；传 date 时默认 1，不传 date 时默认 7")
            @RequestParam(required = false) Integer days,
            @Parameter(description = "商品提前预订时长（分钟），默认 0")
            @RequestParam(required = false) Integer leadMinutes) {
        return ApiResponse.ok(mallLocationService.listPickupSlots(shopCode, id, date, days, leadMinutes));
    }
}
