package com.chainstore.common.web;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 页码分页请求（查询参数）：{@code pageNo}、{@code pageSize}、{@code sort}。
 *
 * <p>直接作为 Controller 方法参数接收查询参数；接口自己的筛选条件可以继承本类。
 * {@code pageNo} 小于 1 按 1，{@code pageSize} 超过 100 按 100。
 */
public class PageQuery {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    @Schema(description = "页码，从 1 开始", defaultValue = "1")
    private int pageNo = 1;

    @Schema(description = "每页条数，最大 100", defaultValue = "20")
    private int pageSize = DEFAULT_PAGE_SIZE;

    @Schema(description = "排序：字段,asc|desc，可多个；字段须在接口白名单内", example = "createdAt,desc")
    private List<String> sort = List.of();

    public int getPageNo() {
        return pageNo;
    }

    public void setPageNo(int pageNo) {
        this.pageNo = Math.max(pageNo, 1);
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize < 1 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
    }

    public List<String> getSort() {
        return sort;
    }

    public void setSort(List<String> sort) {
        this.sort = sort == null ? List.of() : List.copyOf(sort);
    }

    /** 从 0 开始的偏移量。 */
    public long offset() {
        return (long) (pageNo - 1) * pageSize;
    }

    /**
     * 解析并校验排序参数。
     *
     * @param allowedFields 接口允许排序的字段白名单
     * @param defaults      没传 sort 时使用的默认排序
     * @throws BizException 字段不在白名单内或方向不是 asc / desc
     */
    public List<SortOrder> sortOrders(java.util.Set<String> allowedFields, SortOrder... defaults) {
        List<String> raw = normalize(sort);
        if (raw.isEmpty()) {
            return List.of(defaults);
        }
        List<SortOrder> orders = new ArrayList<>(raw.size());
        for (String item : raw) {
            String[] parts = item.split(",", -1);
            String field = parts[0].trim();
            String direction = parts.length > 1 ? parts[1].trim() : "asc";
            boolean asc = "asc".equalsIgnoreCase(direction);
            if (parts.length > 2 || !allowedFields.contains(field) || (!asc && !"desc".equalsIgnoreCase(direction))) {
                throw new BizException(CommonErrorCode.SORT_NOT_ALLOWED, item);
            }
            orders.add(new SortOrder(field, asc));
        }
        return orders;
    }

    /**
     * 转成 MyBatis-Plus 的分页对象。
     *
     * @param sortColumns 白名单：接口字段名 → 数据库列名。只有这里列出的字段可以排序，列名不会来自用户输入
     * @param defaults    没传 sort 时使用的默认排序（字段同样须在白名单内）
     */
    public <E> Page<E> toPage(Map<String, String> sortColumns, SortOrder... defaults) {
        Page<E> page = Page.of(pageNo, pageSize);
        for (SortOrder order : sortOrders(sortColumns.keySet(), defaults)) {
            String column = sortColumns.get(order.field());
            if (column == null) {
                throw new IllegalArgumentException("默认排序字段不在白名单内: " + order.field());
            }
            page.addOrder(order.ascending() ? OrderItem.asc(column) : OrderItem.desc(column));
        }
        return page;
    }

    /**
     * 单个 {@code sort=createdAt,desc} 会被 Spring 按逗号拆成 ["createdAt","desc"]，
     * 多个 sort 参数则保持 ["createdAt,desc","id,asc"]；这里统一还原成后一种形式。
     */
    private static List<String> normalize(List<String> sort) {
        List<String> values = sort.stream().filter(s -> s != null && !s.isBlank()).toList();
        if (values.size() == 2 && !values.get(0).contains(",") && isDirection(values.get(1))) {
            return List.of(values.get(0) + "," + values.get(1));
        }
        return values;
    }

    private static boolean isDirection(String value) {
        return "asc".equalsIgnoreCase(value.trim()) || "desc".equalsIgnoreCase(value.trim());
    }
}
