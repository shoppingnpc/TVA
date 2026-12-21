package io.github.shoppingnpc.tva.loki;

import io.github.shoppingnpc.tva.common.Timeline;
import java.util.*;
import java.util.function.*;

/** 单线程演示。快照保存不可变事实，多个分支只引用同一份输入。 */
public final class SnapshotEngine implements BranchEngine {
    private record Snapshot(Timeline owner, List<String> facts) {}
    private final Map<UUID, Snapshot> snapshots = new HashMap<>();
    private final Map<Timeline, String> instructions = new HashMap<>();
    private final BiPredicate<Timeline, UUID> claim;
    private final BiConsumer<Timeline, String> record;
    private final BiFunction<String, List<String>, String> analyze;

    public SnapshotEngine(BiPredicate<Timeline, UUID> claim, BiConsumer<Timeline, String> record,
                          BiFunction<String, List<String>, String> analyze) {
        this.claim = claim;
        this.record = record;
        this.analyze = analyze;
    }

    public UUID capture(Timeline parent, List<String> facts) {
        UUID id = UUID.randomUUID();
        snapshots.put(id, new Snapshot(parent, List.copyOf(facts)));
        record.accept(parent, "已保存快照，共 " + facts.size() + " 条记录");
        return id;
    }

    public Timeline fork(Timeline parent, UUID id, String instruction) {
        Snapshot snapshot = snapshots.get(id);
        if (snapshot == null || !snapshot.owner().equals(parent))
            throw new IllegalArgumentException("快照不属于该时间线");
        Timeline branch = new Timeline(UUID.randomUUID(), parent.id(), id);
        instructions.put(branch, instruction);
        record.accept(branch, "创建分支 · " + instruction);
        return branch;
    }

    public void execute(Timeline line, UUID ticket) {
        if (!instructions.containsKey(line) || !claim.test(line, ticket))
            throw new IllegalArgumentException("无效分支或调度凭证");
        record.accept(line, "开始分析");
        String result;
        try {
            result = analyze.apply(instructions.get(line), snapshots.get(line.snapshotId()).facts());
        } catch (RuntimeException ex) {
            record.accept(line, "执行失败 · " + ex.getMessage());
            return;
        }
        record.accept(line, "完成 · " + result);
    }
}
