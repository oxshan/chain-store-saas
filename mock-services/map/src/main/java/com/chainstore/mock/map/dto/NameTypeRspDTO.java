package com.chainstore.mock.map.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 高德的 {@code {"name":…, "type":…}} 结构（neighborhood、building）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NameTypeRspDTO {

    private Object name;
    private Object type;

    /** 没有值：{@code {"name":[],"type":[]}}。 */
    public static NameTypeRspDTO empty() {
        return new NameTypeRspDTO(List.of(), List.of());
    }
}
