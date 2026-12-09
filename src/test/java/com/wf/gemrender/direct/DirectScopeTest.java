package com.wf.gemrender.direct;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.particle.ParticleBuffer;
import com.wf.gemrender.volume.VolumeBuffer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Level frame stack: nesting, outline gate, innermost-only use, buffer hide choice restored. */
class DirectScopeTest {
    @BeforeAll
    static void renderThread() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.initRenderThread();
        }
    }

    @Test
    void nestsThreeDeepAndRestoresEachEnclosingFrame() {
        int base = DirectRenderer.levelDepth();
        DirectRenderer.beginLevel();
        assertThat(DirectRenderer.levelOutlines()).isTrue();
        try (DirectScope a = DirectScope.open(false)) {
            assertThat(DirectRenderer.levelDepth()).isEqualTo(base + 2);
            assertThat(DirectRenderer.levelOutlines()).isFalse();
            try (DirectScope b = DirectScope.open(true)) {
                assertThat(DirectRenderer.levelOutlines()).isTrue();
                try (DirectScope c = DirectScope.open(false)) {
                    assertThat(DirectRenderer.levelDepth()).isEqualTo(base + 4);
                    assertThat(DirectRenderer.levelPending()).isFalse();
                }
                assertThat(DirectRenderer.levelOutlines()).isTrue();
            }
            assertThat(DirectRenderer.levelOutlines()).isFalse();
        }
        assertThat(DirectRenderer.levelOutlines()).isTrue();
        DirectRenderer.endLevel();
        assertThat(DirectRenderer.levelDepth()).isEqualTo(base);
    }

    @Test
    void outerScopeRefusedWhileInnerOpen() {
        try (DirectScope outer = DirectScope.open(true)) {
            DirectScope inner = DirectScope.open(true);
            assertThatThrownBy(outer::flush).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(outer::close).isInstanceOf(IllegalStateException.class);
            inner.close();
        }
    }

    @Test
    void hideChoiceReEvaluatedOnOpenRestoredOnClose() {
        boolean[] sensor = {false};
        ParticleBuffer particles = ParticleBuffer.getInstance();
        VolumeBuffer volumes = VolumeBuffer.getInstance();
        particles.hideWhen(() -> sensor[0]);
        volumes.hideWhen(() -> sensor[0]);
        try {
            particles.bind();
            volumes.bind();
            sensor[0] = true;
            try (DirectScope feed = DirectScope.open(true)) {
                assertThat(particles.boundHidden()).isTrue();
                assertThat(volumes.boundHidden()).isTrue();
            }
            assertThat(particles.boundHidden()).isFalse();
            assertThat(volumes.boundHidden()).isFalse();
        } finally {
            particles.hideWhen(() -> false);
            volumes.hideWhen(() -> false);
            particles.bind();
            volumes.bind();
        }
    }
}
