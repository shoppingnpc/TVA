package io.github.shoppingnpc.tva.loki;

import java.util.*;

/** 短剧本按冻结版本重新推演，结果只取决于剧本、已接受的指令和观察时刻。 */
public final class CaseEngine {
    public record Step(long atMs, int deviationBp, String text, String evidence) {}
    public record Script(String id, int version, String title, String location, String storyStart,
                         String baseline, int redlineBp, long resetDurationMs, List<Step> steps) {
        public Script {
            steps = List.copyOf(steps);
            if (steps.size() < 2 || steps.getFirst().atMs != 0 || resetDurationMs <= 0
                    || redlineBp != 10000 || steps.getLast().deviationBp != redlineBp)
                throw new IllegalArgumentException("剧本起点、重置时长或红线无效");
            long previous = -1;
            for (var s : steps) {
                if (s.atMs <= previous || s.deviationBp < 0 || s.deviationBp > redlineBp
                        || (s.deviationBp == redlineBp && s != steps.getLast()))
                    throw new IllegalArgumentException("剧情时间或偏离值无效");
                previous = s.atMs;
            }
        }
        public long limit() { return steps.getLast().atMs; }
    }

    public enum Status { ACTIVE, RESETTING, PRUNED, BREACHED }
    public record Event(int seq, long atMs, String type, String text, int deviationBp, String evidence) {}
    public record State(Status status, Long nextMs, List<String> evidence, List<Event> events) {}

    public static State at(Script script, long elapsed, Long reset) {
        if (elapsed < 0 || reset != null && (reset < 0 || reset >= script.limit() || reset > elapsed))
            throw new IllegalArgumentException("时间参数无效");
        var events = new ArrayList<Event>();
        var clues = new ArrayList<String>();
        long start = reset == null ? Long.MAX_VALUE : reset;
        long finish = reset == null ? Long.MAX_VALUE : Math.addExact(start, script.resetDurationMs);
        int index = 0, bp = 0;
        Status status = Status.ACTIVE;
        while (true) {
            Step step = script.steps.get(index);
            long due = Math.min(step.atMs, Math.min(start, finish));
            if (due > elapsed) return new State(status, due, List.copyOf(clues), List.copyOf(events));
            int seq = events.size() + 1;
            // 红线 > 重置完成 > 普通剧情 > 接受新指令。
            if (due == script.limit()) {
                status = Status.BREACHED;
                events.add(new Event(seq, due, "BREACHED", step.text, step.deviationBp, null));
                break;
            }
            if (due == finish) {
                status = Status.PRUNED;
                events.add(new Event(seq, due, "PRUNED", "重置完成", bp, null));
                break;
            }
            if (due == step.atMs) {
                bp = step.deviationBp;
                if (step.evidence != null) clues.add(step.evidence);
                events.add(new Event(seq, due, index == 0 ? "NEXUS_DETECTED" : "STEP_REACHED",
                        step.text, bp, step.evidence));
                index++;
            } else {
                status = Status.RESETTING;
                events.add(new Event(seq, due, "RESET_STARTED", "启动重置", bp, null));
                start = Long.MAX_VALUE;
            }
        }
        return new State(status, null, List.copyOf(clues), List.copyOf(events));
    }
}
