package com.chainstore.fulfillment.internal.logistics;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 物流公司是平台通用字典，与商户、店铺无关，所以 C 端路径里没有 shopCode。 */
@Tag(name = "物流公司", description = "启用的物流公司（平台字典）")
@RestController
public class LogisticsCompanyController {

    private final LogisticsCompanyMapper mapper;

    public LogisticsCompanyController(LogisticsCompanyMapper mapper) {
        this.mapper = mapper;
    }

    public record CompanyView(
            @Schema(description = "本系统编码，发货时提交它", example = "SF") String code,
            @Schema(description = "名称", example = "顺丰速运") String name,
            @Schema(description = "快递 100 公司编码", example = "shunfeng") String providerCode) {
    }

    @Operation(summary = "物流公司列表（C 端）", description = "免登录；只返回启用的，按 sort 升序")
    @GetMapping("/api/mall/v1/logistics-companies")
    public ApiResponse<List<CompanyView>> mallList() {
        return ApiResponse.ok(enabled());
    }

    @Operation(summary = "物流公司列表（商户后台）", description = "只返回启用的，按 sort 升序")
    @GetMapping("/api/merchant/v1/logistics-companies")
    public ApiResponse<List<CompanyView>> merchantList() {
        return ApiResponse.ok(enabled());
    }

    private List<CompanyView> enabled() {
        return mapper.selectList(Wrappers.<LogisticsCompany>lambdaQuery()
                        .eq(LogisticsCompany::getEnabled, true)
                        .orderByAsc(LogisticsCompany::getSort)
                        .orderByAsc(LogisticsCompany::getId))
                .stream().map(c -> new CompanyView(c.getCode(), c.getName(), c.getProviderCode())).toList();
    }
}
