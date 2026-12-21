package io.github.shoppingnpc.tva.loki;

import java.util.UUID;
import io.github.shoppingnpc.tva.common.Timeline;

/** 洛基从已完成节点的快照创建分支，原时间线保持不变。 */
public interface BranchEngine {
    Timeline fork(Timeline parent, UUID snapshotId, String instruction);
    void execute(Timeline timeline, UUID dispatchId);
}
