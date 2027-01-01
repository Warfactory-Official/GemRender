package com.wf.gemrender.direct;

//? if <1.21.11 {
import net.minecraft.client.model.geom.ModelPart;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Arrays;

/**
 * {@code renderToBuffer} consumer recording each drawn part's matrix ({@code ModelPartMixin}: after
 * {@code translateAndRotate}; cube compile skipped). Render thread.
 */
@ApiStatus.Internal
public final class PartCapture extends NoVertices {
    private ModelPart[] parts = new ModelPart[32];
    private Matrix4f[] matrices = new Matrix4f[32];
    private int count;

    PartCapture() {
        for (int i = 0; i < matrices.length; i++) {
            matrices[i] = new Matrix4f();
        }
    }

    void begin() {
        Arrays.fill(parts, 0, count, null);
        count = 0;
    }

    public void record(ModelPart part, Matrix4fc matrix) {
        if (count == parts.length) {
            parts = Arrays.copyOf(parts, count * 2);
            matrices = Arrays.copyOf(matrices, count * 2);
            for (int i = count; i < matrices.length; i++) {
                matrices[i] = new Matrix4f();
            }
        }
        parts[count] = part;
        matrices[count++].set(matrix);
    }

    int count() {
        return count;
    }

    ModelPart part(int index) {
        return parts[index];
    }

    /** {@code part}'s recorded matrix; null => not drawn (hidden, or under a hidden parent). */
    @Nullable
    Matrix4f matrix(ModelPart part) {
        for (int i = 0; i < count; i++) {
            if (parts[i] == part) {
                return matrices[i];
            }
        }
        return null;
    }
}
//?}
