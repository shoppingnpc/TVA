package io.github.shoppingnpc.tva.governance;

import java.util.UUID;
import io.github.shoppingnpc.tva.common.Timeline;

/** 时间剧场记录执行历史。回看事件时不重新调用模型。 */
public interface TimeTheater {
    record Event(UUID id, long sequence, String description) {}

    void append(Timeline timeline, Event event);
    java.util.List<Event> history(Timeline timeline);
}
