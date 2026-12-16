package com.chainstore.order.dto;

import com.chainstore.common.web.PageQuery;
import java.time.LocalDate;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

/** 已核销记录分页查询参数。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class PickupRecordPageReqDTO extends PageQuery {

    private Long locationId;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate from;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate to;
}
