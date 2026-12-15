package com.chainstore.mall.api;

import com.chainstore.common.error.ErrorCode;

/** 商城装修与 C 端浏览错误码（模块号 21）。 */
public enum MallErrorCode implements ErrorCode {

    // 参数 / 配置校验（0）
    DECORATION_BANNER_LIMIT(210001, "轮播图最多配置 {0} 张"),
    DECORATION_CATEGORY_LIMIT(210002, "首页分类入口最多配置 {0} 个"),
    DECORATION_GROUP_LIMIT(210003, "首页商品分组最多配置 {0} 个"),
    DECORATION_LINK_INVALID(210004, "跳转链接不合法：{0}"),
    DECORATION_IMAGE_KEY_INVALID(210005, "图片地址不合法或不属于当前商户"),
    DECORATION_GROUP_PRODUCT_LIMIT(210006, "单个商品分组最多选择 {0} 件商品"),
    IMAGE_TYPE_INVALID(210007, "仅支持 JPG、PNG、WEBP 格式的图片"),
    IMAGE_SIZE_INVALID(210008, "图片大小不能超过 5MB"),

    // 系统 / 第三方（9）
    STORAGE_UNAVAILABLE(219001, "文件服务暂不可用");

    private final int code;
    private final String msg;

    MallErrorCode(int code, String msg) {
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
