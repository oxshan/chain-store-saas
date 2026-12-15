package com.chainstore.product.api;

import com.chainstore.common.error.ErrorCode;

/** 商品模块错误码（模块号 14）。 */
public enum ProductErrorCode implements ErrorCode {

    // 类别 0：参数错误
    IMAGE_INVALID(140001, "图片无效，请重新上传"),
    IMAGE_TYPE_INVALID(140002, "仅支持 JPG、PNG、WEBP 格式的图片"),
    SKU_SPEC_DUPLICATE(140003, "规格组合「{0}」重复"),
    SKU_SPEC_INCONSISTENT(140004, "所有 SKU 的规格项必须一致"),
    FREIGHT_TEMPLATE_REQUIRED(140005, "支持快递的商品必须选择运费模板"),
    OPTION_CHOICES_REQUIRED(140006, "加购项「{0}」至少要有一个可选值"),
    SKU_ACTIVE_REQUIRED(140007, "至少要有一个启用的 SKU"),
    SYNC_FIELD_INVALID(140008, "不支持的同步字段：{0}"),

    // 类别 2：业务规则
    PRODUCT_OFF_SHELF(142001, "商品「{0}」已下架"),
    PRODUCT_UNAVAILABLE(142002, "部分商品已失效，请返回购物车重新选择"),
    PRODUCT_LIMIT_EXCEEDED(142003, "商品数已达套餐上限（{0} 个），请联系平台升级套餐"),
    CATEGORY_TOO_DEEP(142004, "分类最多两级"),
    CATEGORY_HAS_CHILDREN(142005, "分类「{0}」下还有子分类"),
    CATEGORY_IN_USE(142006, "分类下还有 {0} 个商品，不能删除"),
    SYNC_NOT_SUPPORTED(142007, "只有连锁 + 独立库存模式需要下发商品"),
    BRANCH_FIELD_NOT_EDITABLE(142008, "总部未开放门店修改「{0}」"),
    HQ_PRODUCT_OFF_SHELF(142009, "总部已下架该商品，门店不能上架"),

    // 类别 3：资源不存在 / 状态冲突
    PRODUCT_NOT_FOUND(143001, "商品不存在"),
    CATEGORY_NOT_FOUND(143002, "分类不存在"),
    SKU_NOT_FOUND(143003, "SKU 不存在"),
    OPTION_NOT_FOUND(143004, "加购项不存在"),
    BRANCH_NOT_FOUND(143005, "门店不存在或不能接收下发"),
    BRANCH_PRODUCT_NOT_FOUND(143006, "门店商品不存在"),
    SYNC_TASK_NOT_FOUND(143007, "同步任务不存在"),

    // 类别 9：系统 / 第三方
    STORAGE_UNAVAILABLE(149001, "对象存储未启用，暂时不能上传图片"),
    STORE_SERVICE_UNAVAILABLE(149002, "门店服务暂不可用，请稍后再试");

    private final int code;
    private final String msg;

    ProductErrorCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public String msg() {
        return msg;
    }
}
