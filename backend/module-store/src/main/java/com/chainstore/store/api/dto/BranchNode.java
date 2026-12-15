package com.chainstore.store.api.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 总分关系树的节点。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BranchNode {

    /** 本节点 */
    private BranchInfo branch;

    /** 下级节点，按编码升序；没有时为空列表 */
    @Builder.Default
    private List<BranchNode> children = new ArrayList<>();
}
