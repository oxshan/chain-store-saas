package com.chainstore.mock.map.controller;

import com.chainstore.mock.map.dto.AmapErrorRspDTO;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.service.AmapException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 高德接口的错误响应：HTTP 200 + {@code {"status":"0","info":…,"infocode":…}}。 */
@RestControllerAdvice(assignableTypes = AmapApiController.class)
public class AmapExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AmapExceptionHandler.class);

    @ExceptionHandler(AmapException.class)
    public AmapErrorRspDTO amap(AmapException e) {
        return error(e.info());
    }

    @ExceptionHandler(Exception.class)
    public AmapErrorRspDTO unknown(Exception e) {
        log.error("处理高德接口请求失败", e);
        return error(AmapInfo.UNKNOWN_ERROR);
    }

    private static AmapErrorRspDTO error(AmapInfo info) {
        return new AmapErrorRspDTO("0", info.name(), info.infocode());
    }
}
