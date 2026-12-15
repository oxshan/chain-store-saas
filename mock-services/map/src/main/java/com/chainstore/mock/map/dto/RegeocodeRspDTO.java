package com.chainstore.mock.map.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.Data;

/** 逆地理编码结果。{@code pois / roads / roadinters / aois} 只在 extensions=all 时返回。 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RegeocodeRspDTO {

    @JsonProperty("formatted_address")
    private Object formattedAddress;
    private AddressComponentRspDTO addressComponent;
    private List<RegeoPoiRspDTO> pois;
    private List<Object> roads;
    private List<Object> roadinters;
    private List<Object> aois;
}
