package io.github.shoppingnpc.tva.governance;

import io.github.shoppingnpc.tva.common.Timeline;
import java.util.*;

public final class MemoryTheater implements TimeTheater {
    private final Map<Timeline, List<Event>> events = new HashMap<>();

    public synchronized void record(Timeline line, String text) {
        append(line, new Event(UUID.randomUUID(), events.getOrDefault(line, List.of()).size() + 1L, text));
    }

    public synchronized void append(Timeline line, Event event) {
        var list = events.computeIfAbsent(line, key -> new ArrayList<>());
        if (event.sequence() != list.size() + 1L) throw new IllegalArgumentException("事件序号不连续");
        list.add(event);
    }

    public synchronized List<Event> history(Timeline line) {
        return List.copyOf(events.getOrDefault(line, List.of()));
    }
}
