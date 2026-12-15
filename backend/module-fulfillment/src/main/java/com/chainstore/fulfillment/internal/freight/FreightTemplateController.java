package com.chainstore.fulfillment.internal.freight;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.internal.freight.FreightDtos.ListQuery;
import com.chainstore.fulfillment.internal.freight.FreightDtos.PreviewRequest;
import com.chainstore.fulfillment.internal.freight.FreightDtos.PreviewView;
import com.chainstore.fulfillment.internal.freight.FreightDtos.TemplateRequest;
import com.chainstore.fulfillment.internal.freight.FreightDtos.TemplateSummary;
import com.chainstore.fulfillment.internal.freight.FreightDtos.TemplateView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "运费模板", description = "按件 / 按重量、按省设置运费、满额包邮、不配送地区。老板和管理员可用")
@RestController
@RequestMapping("/api/merchant/v1/freight-templates")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class FreightTemplateController {

    private final FreightTemplateService service;

    public FreightTemplateController(FreightTemplateService service) {
        this.service = service;
    }

    @Operation(summary = "运费模板列表", description = "sort 白名单：updatedAt、id；默认按更新时间倒序")
    @GetMapping
    public ApiResponse<PageResult<TemplateSummary>> page(@ParameterObject ListQuery query) {
        return ApiResponse.ok(service.page(query));
    }

    @Operation(summary = "运费模板详情")
    @GetMapping("/{id}")
    public ApiResponse<TemplateView> get(@PathVariable long id) {
        return ApiResponse.ok(service.get(id));
    }

    @Operation(summary = "新建运费模板", description = "规则里有且只有一条默认规则；同一省份不能出现在两条规则里")
    @PostMapping
    public ApiResponse<TemplateView> create(@Valid @RequestBody TemplateRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "修改运费模板", description = "整体更新，规则全部替换")
    @PutMapping("/{id}")
    public ApiResponse<TemplateView> update(@PathVariable long id, @Valid @RequestBody TemplateRequest request) {
        return ApiResponse.ok(service.update(id, request));
    }

    @Operation(summary = "删除运费模板", description = "被商品使用的模板不能删除（172001）")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    @Operation(summary = "运费试算", description = "templateId（已保存的模板）与 template（编辑中的内容）二选一；不保存任何数据")
    @PostMapping("/preview")
    public ApiResponse<PreviewView> preview(@Valid @RequestBody PreviewRequest request) {
        return ApiResponse.ok(service.preview(request));
    }
}
