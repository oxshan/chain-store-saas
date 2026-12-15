package com.chainstore.mock.map.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 门牌信息。没有值的字段是空数组 {@code []}。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StreetNumberRspDTO {

    private Object street;
    private Object number;
    private Object location;
    private Object direction;
    private Object distance;

    public static StreetNumberRspDTO empty() {
        return new StreetNumberRspDTO(List.of(), List.of(), List.of(), List.of(), List.of());
    }
}
