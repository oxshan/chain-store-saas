package com.chainstore.member.internal.dto;

import com.chainstore.common.web.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/** 商户后台会员列表的筛选条件。 */
public class MemberQuery extends PageQuery {

    @Schema(description = "完整手机号（11 位）或手机号后四位", example = "8821")
    private String phone;

    @Schema(description = "入会日期起（含），yyyy-MM-dd", example = "2026-12-01")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate joinedFrom;

    @Schema(description = "入会日期止（含），yyyy-MM-dd", example = "2026-12-31")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate joinedTo;

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone == null || phone.isBlank() ? null : phone.trim();
    }

    public LocalDate getJoinedFrom() {
        return joinedFrom;
    }

    public void setJoinedFrom(LocalDate joinedFrom) {
        this.joinedFrom = joinedFrom;
    }

    public LocalDate getJoinedTo() {
        return joinedTo;
    }

    public void setJoinedTo(LocalDate joinedTo) {
        this.joinedTo = joinedTo;
    }
}
