package io.github.shoppingnpc.tva.kang;

import java.util.UUID;
import io.github.shoppingnpc.tva.common.Timeline;

/** 康负责分配运行额度。预算不足时拒绝调度。 */
public interface Scheduler {
    UUID schedule(Timeline timeline, long tokenBudget);
}
