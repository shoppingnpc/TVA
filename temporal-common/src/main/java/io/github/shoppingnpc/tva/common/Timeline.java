package io.github.shoppingnpc.tva.common;

import java.util.UUID;

/** 每条时间线拥有独立编号。主线的父线编号和分支快照编号均为空。 */
public record Timeline(UUID id, UUID parentId, UUID snapshotId) {}
