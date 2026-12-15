package com.chainstore.mock.map.dto;

import java.util.List;
import lombok.Data;

/** 输入提示响应。 */
@Data
public class InputTipsRspDTO {

    private String status;
    private String info;
    private String infocode;
    private String count;
    private List<TipRspDTO> tips;
}
