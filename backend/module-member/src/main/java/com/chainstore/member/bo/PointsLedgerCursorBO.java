package com.chainstore.member.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端积分明细的游标内容：按 id 倒序翻页。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PointsLedgerCursorBO {

    private Long id;
}
