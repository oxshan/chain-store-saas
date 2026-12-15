package com.chainstore.mock.map.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 网页上的调用记录。 */
@Data
public class CallLogRspDTO {

    private Long id;
    private String api;
    private String requestQuery;
    private String clientIp;
    private String status;
    private String infocode;
    private String responseBody;
    private Integer durationMs;
    private LocalDateTime createdAt;
}
