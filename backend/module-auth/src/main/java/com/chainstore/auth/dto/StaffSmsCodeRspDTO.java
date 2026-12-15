package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class StaffSmsCodeRspDTO {

    @Schema(description = "多少秒后可以再次获取")
    private int retryAfterSeconds;
}