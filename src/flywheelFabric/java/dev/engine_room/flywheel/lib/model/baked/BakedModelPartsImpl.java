package dev.engine_room.flywheel.lib.model.baked;

import java.util.List;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

// Vanilla picks the layer per block state; Fabric Renderer API quads are not collected.
public final class BakedModelPartsImpl implements BakedModelParts {
    public BakedModelPartsImpl() {
    }

    @Override
    public ChunkSectionLayer layer(BlockModelPart part, BlockState state) {
        return ItemBlockRenderTypes.getChunkRenderType(state);
    }

    @Override
    public void collect(BlockStateModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockModelPart> parts) {
        model.collectParts(random, parts);
    }
}
