package com.chainstore.mock.map.controller;

import com.chainstore.mock.map.dto.ConsoleErrorRspDTO;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** 网页接口的错误：校验失败 400、POI 不存在 404，响应体 {@code {"message":"…"}}。 */
@RestControllerAdvice(assignableTypes = ConsoleApiController.class)
public class ConsoleExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ConsoleErrorRspDTO> invalid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getDefaultMessage()).distinct().collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(new ConsoleErrorRspDTO(message));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ConsoleErrorRspDTO> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(new ConsoleErrorRspDTO(e.getReason()));
    }
}
