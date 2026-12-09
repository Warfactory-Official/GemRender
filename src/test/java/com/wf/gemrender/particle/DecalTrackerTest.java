package com.wf.gemrender.particle;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DecalTrackerTest {
    private static final int CAPACITY = 100;

    @Test
    void lostSupportClearedWithinOnePeriod() {
        DecalTracker tracker = new DecalTracker(CAPACITY);
        Set<Long> solid = new HashSet<>();
        for (int i = 0; i < CAPACITY; i++) {
            long cell = BlockPos.asLong(i, 0, 0);
            solid.add(cell);
            tracker.track(1000 + i, cell, 10_000);
        }
        List<Integer> cleared = new ArrayList<>();
        DecalRing.Support support = (level, under) -> solid.contains(under.asLong());
        solid.remove(BlockPos.asLong(37, 0, 0));
        solid.remove(BlockPos.asLong(3, 0, 0));
        for (int t = 0; t < DecalTracker.PERIOD; t++) {
            tracker.sweep(null, support, cleared::add);
        }
        assertThat(cleared).containsExactlyInAnyOrder(1037, 1003);
        assertThat(tracker.cleared()).isEqualTo(2);
        assertThat(tracker.tracked()).isEqualTo(CAPACITY - 2);
    }

    @Test
    void expiredMarksDroppedWithoutClearing() {
        DecalTracker tracker = new DecalTracker(CAPACITY);
        tracker.track(5, BlockPos.asLong(0, 0, 0), 30);
        List<Integer> cleared = new ArrayList<>();
        for (int t = 0; t < 2 * DecalTracker.PERIOD; t++) {
            tracker.sweep(null, (level, under) -> true, cleared::add);
        }
        assertThat(tracker.tracked()).isZero();
        assertThat(cleared).isEmpty();
    }

    @Test
    void eachMarkCheckedOncePerPeriod() {
        DecalTracker tracker = new DecalTracker(CAPACITY);
        for (int i = 0; i < CAPACITY + 7; i++) {
            tracker.track(i, BlockPos.asLong(i, 0, 0), 10_000);
        }
        int[] checks = new int[CAPACITY + 7];
        for (int t = 0; t < 3 * DecalTracker.PERIOD; t++) {
            tracker.sweep(null, (level, under) -> {
                checks[under.getX()]++;
                return true;
            }, slot -> {
            });
        }
        for (int i = 7; i < CAPACITY + 7; i++) {
            assertThat(checks[i]).as("mark %d", i).isEqualTo(3);
        }
        assertThat(checks).as("overwritten marks").startsWith(0, 0, 0, 0, 0, 0, 0);
    }
}
