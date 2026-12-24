package com.wf.gemrender.texture;

import com.wf.gemrender.Ids;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import static org.assertj.core.api.Assertions.assertThat;

class SheetUpgradesTest {
    private static final ResourceLocation ID = Ids.of("gemrender", "atlas/test");

    private final Queue<Runnable> encoder = new ArrayDeque<>();
    private final Queue<Runnable> render = new ArrayDeque<>();
    private final SheetUpgrades upgrades = new SheetUpgrades(encoder::add, render::add);
    private final List<String> log = new ArrayList<>();

    private void request(String name) {
        upgrades.request(ID, () -> {
            log.add("build " + name);
            return new SheetUpgrades.Swap() {
                @Override
                public void apply() {
                    log.add("apply " + name);
                }

                @Override
                public void discard() {
                    log.add("discard " + name);
                }
            };
        });
    }

    private static void drain(Queue<Runnable> queue) {
        while (!queue.isEmpty()) {
            queue.remove()
                    .run();
        }
    }

    @Test
    void swapsOnTheRenderThreadOnly() {
        request("a");
        drain(encoder);
        assertThat(log).containsExactly("build a");
        drain(render);
        assertThat(log).containsExactly("build a", "apply a");
        assertThat(upgrades.pending()).isZero();
    }

    @Test
    @DisplayName("released while queued: never built")
    void cancelBeforeTheEncode() {
        request("a");
        upgrades.cancel(ID);
        drain(encoder);
        drain(render);
        assertThat(log).isEmpty();
    }

    @Test
    @DisplayName("released between encode and swap: discarded, not registered")
    void cancelBeforeTheSwap() {
        request("a");
        drain(encoder);
        upgrades.cancel(ID);
        drain(render);
        assertThat(log).containsExactly("build a", "discard a");
    }

    @Test
    @DisplayName("resource reload: the old generation's sheet never replaces the new one's")
    void reloadKeepsTheNewest() {
        request("old");
        drain(encoder);
        upgrades.cancel(ID);
        request("new");
        drain(render);
        drain(encoder);
        drain(render);
        assertThat(log).containsExactly("build old", "discard old", "build new", "apply new");
        assertThat(upgrades.pending()).isZero();
    }

    @Test
    @DisplayName("a failed build keeps the preview and does not stop the next one")
    void survivesAFailure() {
        upgrades.request(ID, () -> {
            throw new IllegalStateException("test");
        });
        upgrades.request(Ids.of("gemrender", "atlas/none"), () -> null);
        drain(encoder);
        assertThat(render).isEmpty();
        assertThat(upgrades.pending()).isZero();
        request("next");
        drain(encoder);
        drain(render);
        assertThat(log).containsExactly("build next", "apply next");
    }
}
