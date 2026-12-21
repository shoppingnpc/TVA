package io.github.shoppingnpc.tva.kang;

import io.github.shoppingnpc.tva.common.Timeline;
import java.util.*;

/** 单进程预付额度。发放凭证时扣减，失败也计入本次实验。 */
public final class BudgetScheduler implements Scheduler {
    private final Map<UUID, Timeline> tickets = new HashMap<>();
    private long remaining;

    public BudgetScheduler(long budget) {
        if (budget < 0) throw new IllegalArgumentException("初始额度不能为负");
        remaining = budget;
    }

    public synchronized UUID schedule(Timeline line, long cost) {
        Objects.requireNonNull(line);
        if (cost <= 0) throw new IllegalArgumentException("额度必须为正");
        if (cost > remaining) throw new IllegalStateException("额度不足");
        UUID ticket = UUID.randomUUID();
        tickets.put(ticket, line);
        remaining -= cost;
        return ticket;
    }

    public synchronized boolean claim(Timeline line, UUID ticket) {
        return tickets.remove(ticket, line);
    }

    public synchronized long remaining() { return remaining; }
}
