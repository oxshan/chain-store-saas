package com.chainstore.store.api.dto;

import java.util.List;

/**
 * 总分关系树的节点。
 *
 * @param branch   本节点
 * @param children 下级节点，按编码升序；没有时为空列表
 */
public record BranchNode(BranchInfo branch, List<BranchNode> children) {

    public BranchNode {
        children = children == null ? List.of() : List.copyOf(children);
    }
}
