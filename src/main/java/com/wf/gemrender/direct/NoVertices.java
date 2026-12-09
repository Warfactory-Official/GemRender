package com.wf.gemrender.direct;

//? if neoforge && >=1.21 <26.1 {
import com.mojang.blaze3d.vertex.VertexConsumer;

/** Discards every vertex. */
public final class NoVertices implements VertexConsumer {
    public static final NoVertices INSTANCE = new NoVertices();

    private NoVertices() {
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        return this;
    }

    @Override
    public VertexConsumer setColor(int r, int g, int b, int a) {
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        return this;
    }
}
//?} else {
/*public final class NoVertices {
    private NoVertices() {
    }
}
*///?}
