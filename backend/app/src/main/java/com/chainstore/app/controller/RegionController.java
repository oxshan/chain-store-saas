package com.chainstore.app.controller;

import com.chainstore.common.region.Region;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 行政区划是平台通用数据（{@code sys_region}），与店铺无关，所以路径里没有 shopCode。免登录。 */
@Tag(name = "行政区划", description = "省市区三级级联（平台通用，不区分店铺）")
@RestController
public class RegionController {

    private final RegionService regions;

    public RegionController(RegionService regions) {
        this.regions = regions;
    }

    public record RegionView(String code, String name, int level, boolean leaf) {

        static RegionView of(Region region) {
            return new RegionView(region.code(), region.name(), region.level(), region.leaf());
        }
    }

    @Operation(summary = "下级行政区划",
            description = "不传 parentCode 返回全部省；传省编码返回市，传市编码返回区县。leaf=true 表示没有下级"
                    + "（区县，以及东莞、中山、儋州这类不设区的市）。上级不存在时返回空列表")
    @GetMapping("/api/mall/v1/regions")
    public ApiResponse<List<RegionView>> children(
            @Parameter(description = "上级编码；不传 = 省级") @RequestParam(required = false) String parentCode) {
        return ApiResponse.ok(regions.children(parentCode).stream().map(RegionView::of).toList());
    }
}
