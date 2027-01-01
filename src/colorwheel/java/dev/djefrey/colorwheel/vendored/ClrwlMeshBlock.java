package dev.djefrey.colorwheel.vendored;

import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.djefrey.colorwheel.ColorwheelBufferBuilder;
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;
import net.irisshaders.iris.vertices.BlockSensitiveBufferBuilder;
import net.irisshaders.iris.vertices.ExtendedDataHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The block the vendored model bufferer is meshing on this thread, handed to the buffers it writes so that shader packs
 * get mc_Entity and at_midBlock. Upstream keeps this on Flywheel 1.0.7's mesh emitters instead.
 */
public final class ClrwlMeshBlock
{
    private static final ThreadLocal<ClrwlMeshBlock> CURRENT = ThreadLocal.withInitial(ClrwlMeshBlock::new);

    private boolean terrain;
    private int block = -1;
    private byte renderType = -1;
    private byte emission = -1;
    private int x;
    private int y;
    private int z;
    private BufferBuilder fluidBuffer;

    private ClrwlMeshBlock()
    {
    }

    public static ClrwlMeshBlock get()
    {
        return CURRENT.get();
    }

    /** Meshing a volume of blocks, where at_midBlock.w carries the light emission. */
    public void terrain(boolean terrain)
    {
        this.terrain = terrain;
    }

    public void beginBlock(BlockState state, BlockPos pos)
    {
        set(state, state, ExtendedDataHelper.BLOCK_RENDER_TYPE, pos);
    }

    public void beginFluid(BlockState state, BlockState fluidBlock, BlockPos pos)
    {
        set(fluidBlock, state, ExtendedDataHelper.FLUID_RENDER_TYPE, pos);
    }

    private void set(BlockState idState, BlockState state, int renderType, BlockPos pos)
    {
        var ids = WorldRenderingSettings.INSTANCE.getBlockStateIds();

        if (ids == null)
        {
            return;
        }

        this.block = ids.getOrDefault(idState, -1);
        this.renderType = (byte) renderType;
        this.emission = (byte) state.getLightEmission();
        this.x = pos.getX();
        this.y = pos.getY();
        this.z = pos.getZ();
    }

    public void endBlock()
    {
        block = -1;
        renderType = -1;
        emission = -1;
        x = 0;
        y = 0;
        z = 0;
    }

    public void fluidBuffer(BufferBuilder buffer)
    {
        fluidBuffer = buffer;
    }

    public BufferBuilder fluidBuffer()
    {
        return fluidBuffer;
    }

    public void begin(BufferBuilder buffer)
    {
        if (buffer instanceof ColorwheelBufferBuilder clrwl)
        {
            clrwl.clrwlBeginBlock(block, renderType, emission, terrain, x, y, z);
        }
        else if (buffer instanceof BlockSensitiveBufferBuilder iris)
        {
            iris.beginBlock(block, renderType, emission, x, y, z);
        }
    }

    public void end(BufferBuilder buffer)
    {
        if (buffer instanceof BlockSensitiveBufferBuilder iris)
        {
            iris.endBlock();
        }
    }
}
