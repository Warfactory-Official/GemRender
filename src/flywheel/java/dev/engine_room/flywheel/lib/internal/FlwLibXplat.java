package dev.engine_room.flywheel.lib.internal;

import dev.engine_room.flywheel.impl.FlwLibXplatImpl;
import dev.engine_room.flywheel.lib.model.SimpleModel;
import dev.engine_room.flywheel.lib.model.baked.BakedModelBuilder;
import dev.engine_room.flywheel.lib.model.baked.BlockModelBuilder;

public interface FlwLibXplat {
    FlwLibXplat INSTANCE = new FlwLibXplatImpl();

    SimpleModel buildBakedModelBuilder(BakedModelBuilder builder);

    SimpleModel buildBlockModelBuilder(BlockModelBuilder builder);
}
