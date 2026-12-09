package com.wf.gemrender.render;

import org.jetbrains.annotations.ApiStatus;

import java.util.Arrays;

/** Best-fit free list over {@code [0, capacity)}, sorted by start; adjacent free spans merge. */
@ApiStatus.Internal
public final class Spans {
    private int[] starts = new int[64];
    private int[] lengths = new int[64];
    private int count;
    private int capacity;

    public Spans(int capacity) {
        reset(capacity);
    }

    public void reset(int initial) {
        count = 0;
        capacity = 0;
        grow(initial);
    }

    public int capacity() {
        return capacity;
    }

    /** Start of {@code size} free units, or -1. */
    public int take(int size) {
        int best = -1;
        for (int i = 0; i < count; i++) {
            int length = lengths[i];
            if (length >= size && (best < 0 || length < lengths[best])) {
                best = i;
                if (length == size) {
                    break;
                }
            }
        }
        if (best < 0) {
            return -1;
        }
        int start = starts[best];
        if (lengths[best] == size) {
            System.arraycopy(starts, best + 1, starts, best, count - best - 1);
            System.arraycopy(lengths, best + 1, lengths, best, count - best - 1);
            count--;
        } else {
            starts[best] += size;
            lengths[best] -= size;
        }
        return start;
    }

    public void free(int start, int size) {
        int at = Arrays.binarySearch(starts, 0, count, start);
        if (at >= 0) {
            throw new IllegalStateException("span " + start + " freed twice");
        }
        at = -at - 1;
        boolean joinsBefore = at > 0 && starts[at - 1] + lengths[at - 1] == start;
        boolean joinsAfter = at < count && start + size == starts[at];
        if (joinsBefore && joinsAfter) {
            lengths[at - 1] += size + lengths[at];
            System.arraycopy(starts, at + 1, starts, at, count - at - 1);
            System.arraycopy(lengths, at + 1, lengths, at, count - at - 1);
            count--;
        } else if (joinsBefore) {
            lengths[at - 1] += size;
        } else if (joinsAfter) {
            starts[at] = start;
            lengths[at] += size;
        } else {
            if (count == starts.length) {
                starts = Arrays.copyOf(starts, count * 2);
                lengths = Arrays.copyOf(lengths, count * 2);
            }
            System.arraycopy(starts, at, starts, at + 1, count - at);
            System.arraycopy(lengths, at, lengths, at + 1, count - at);
            starts[at] = start;
            lengths[at] = size;
            count++;
        }
    }

    public void grow(int newCapacity) {
        int from = capacity;
        capacity = newCapacity;
        free(from, newCapacity - from);
    }
}
