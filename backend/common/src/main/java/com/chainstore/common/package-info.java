/**
 * 通用基础设施：统一响应体与分页、错误码与全局异常处理、JSON 约定、商户上下文与多租户、
 * 认证（JWT）、ID / 订单号生成、幂等、消息封装。
 *
 * <p>各能力通过 Spring Boot 自动配置装配（见 {@code META-INF/spring/...AutoConfiguration.imports}），
 * 业务模块只需依赖本模块。本模块不依赖任何业务模块。
 */
package com.chainstore.common;
