package com.wf.gemrender.render;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RenderThreadTest {
    @Test
    @DisplayName("work behind an unfinished step waits, one step per spent budget")
    void keepsOrder() {
        List<String> ran = new ArrayList<>();
        int[] left = {3};
        RenderThread.Steps queue = new RenderThread.Steps();
        queue.add(() -> {
            ran.add("strip");
            return --left[0] == 0;
        });
        queue.add(() -> ran.add("register"));

        queue.run(0);
        queue.run(0);
        assertThat(ran).containsExactly("strip", "strip");
        queue.run(Long.MAX_VALUE);
        assertThat(ran).containsExactly("strip", "strip", "strip", "register");
    }
}
