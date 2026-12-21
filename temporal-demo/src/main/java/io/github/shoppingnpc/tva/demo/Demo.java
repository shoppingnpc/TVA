package io.github.shoppingnpc.tva.demo;

import io.github.shoppingnpc.tva.common.Timeline;
import io.github.shoppingnpc.tva.kang.BudgetScheduler;
import io.github.shoppingnpc.tva.loki.SnapshotEngine;
import io.github.shoppingnpc.tva.governance.MemoryTheater;
import java.util.*;

public final class Demo {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        var kang = new BudgetScheduler(30);
        var tva = new MemoryTheater();
        var inputs = new ArrayList<List<String>>();
        var loki = new SnapshotEngine(kang::claim, tva::record, (rule, facts) -> {
            inputs.add(facts);
            if (rule.equals("异常演练")) throw new IllegalStateException("模拟读取超时");
            return rule + "命中 " + facts.stream().filter(x -> x.startsWith(rule)).count() + " 条";
        });

        var root = new Timeline(UUID.randomUUID(), null, null);
        var data = new ArrayList<>(List.of("慢查询 2s", "线程等待 4s", "慢查询 3s"));
        var snapshot = loki.capture(root, data);
        data.clear();
        var original = tva.history(root);
        var sql = loki.fork(root, snapshot, "慢查询");
        var fault = loki.fork(root, snapshot, "异常演练");
        var pool = loki.fork(root, snapshot, "线程等待");
        var denied = loki.fork(root, snapshot, "超额演练");
        var lines = List.of(sql, fault, pool, denied);
        for (var line : lines) {
            UUID ticket;
            try {
                ticket = kang.schedule(line, 10);
            } catch (IllegalStateException ex) {
                tva.record(line, "拒绝调度 · " + ex.getMessage());
                continue;
            }
            loki.execute(line, ticket);
            check(!kang.claim(line, ticket), "凭证被重复使用");
        }

        check(inputs.size() == 3 && inputs.stream().allMatch(x -> x == inputs.getFirst()), "快照未复用");
        check(original.equals(tva.history(root)), "主线被修改");
        long before = kang.remaining();
        var expected = List.of("慢查询命中 2 条", "模拟读取超时", "线程等待命中 1 条", "额度不足");
        System.out.println("世界树 · 时间剧场 | 1 份快照 · 4 条分支");
        for (int i = 0; i < lines.size(); i++) {
            var history = tva.history(lines.get(i));
            check(history.equals(tva.history(lines.get(i))), "回放不一致");
            check(history.getLast().description().endsWith(expected.get(i)), "分支结果错误");
            System.out.println(String.join(" → ", history.stream().map(e -> e.description()).toList()));
        }
        check(before == 0 && kang.remaining() == before && inputs.size() == 3, "额度或调用次数错误");
        System.out.println("自检通过 · 执行 3 次 · 回放额外消耗 0");
    }
}
