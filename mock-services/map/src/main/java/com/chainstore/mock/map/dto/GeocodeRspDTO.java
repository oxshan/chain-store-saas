package com.chainstore.mock.map.dto;

import java.util.List;
import lombok.Data;

/** 地理编码响应。 */
@Data
public class GeocodeRspDTO {

    private String status;
    private String info;
    private String infocode;
    private String count;
    private List<GeocodeItemRspDTO> geocodes;
}
