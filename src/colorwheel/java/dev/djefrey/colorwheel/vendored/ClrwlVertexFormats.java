package dev.djefrey.colorwheel.vendored;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

public final class ClrwlVertexFormats
{
    /**
     * {@link DefaultVertexFormat#BLOCK} as a distinct instance, so that the engine's mesh buffers can be told apart:
     * BufferBuilderMixin widens only these to Iris's terrain format, and Iris leaves them alone. Upstream Flywheel
     * 1.0.7 has the same constant; the vendored engine meshes into BLOCK itself.
     */
    public static final VertexFormat FLYWHEEL_BLOCK = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Color", VertexFormatElement.COLOR)
            .add("UV0", VertexFormatElement.UV0)
            .add("UV2", VertexFormatElement.UV2)
            .add("Normal", VertexFormatElement.NORMAL)
            .padding(1)
            .build();

    private ClrwlVertexFormats()
    {
    }
}
