package dev.engine_room.flywheel.lib.model.baked;

import java.util.List;

import dev.engine_room.flywheel.lib.internal.DependencyInjection;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

public interface BakedModelParts {
    BakedModelParts INSTANCE = DependencyInjection.load(BakedModelParts.class, "dev.engine_room.flywheel.lib.model.baked.BakedModelPartsImpl");

    ChunkSectionLayer layer(BlockModelPart part, BlockState state);

    void collect(BlockStateModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockModelPart> parts);
}
