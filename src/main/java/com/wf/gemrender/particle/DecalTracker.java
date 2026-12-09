package com.wf.gemrender.particle;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;

import java.util.Arrays;
import java.util.function.IntConsumer;

/** {@link DecalRing} bookkeeping: per mark (slot, support cell, death tick); each mark checked once per {@link #PERIOD}. */
final class DecalTracker {
    static final int PERIOD = 20;

    private final long[] below;
    private final int[] slots;
    private final int[] dies;
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private int head;
    private int ticks;
    private int cleared;

    DecalTracker(int capacity) {
        below = new long[capacity];
        slots = new int[capacity];
        dies = new int[capacity];
        Arrays.fill(slots, -1);
    }

    void track(int slot, long supportCell, int lifeTicks) {
        below[head] = supportCell;
        slots[head] = slot;
        dies[head] = ticks + lifeTicks;
        head = (head + 1) % slots.length;
    }

    void reset() {
        Arrays.fill(slots, -1);
    }

    /** One tick: marks {@code i == tick mod PERIOD (mod PERIOD)}; expired dropped, unsupported cleared. */
    void sweep(BlockGetter level, DecalRing.Support support, IntConsumer clear) {
        ticks++;
        for (int i = ticks % PERIOD; i < slots.length; i += PERIOD) {
            int slot = slots[i];
            if (slot < 0) {
                continue;
            }
            if (ticks >= dies[i]) {
                slots[i] = -1;
            } else if (!support.holds(level, at.set(below[i]))) {
                clear.accept(slot);
                slots[i] = -1;
                cleared++;
            }
        }
    }

    int cleared() {
        return cleared;
    }

    int tracked() {
        int tracked = 0;
        for (int slot : slots) {
            if (slot >= 0) {
                tracked++;
            }
        }
        return tracked;
    }
}
