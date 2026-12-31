package com.wf.gemrender.spike;

import net.minecraft.world.item.Item;
//? if <1.21.11 && !fabric {
import java.util.function.Consumer;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
//?}
//? if neoforge {
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
//?} else if forge {
/*import net.minecraftforge.client.extensions.common.IClientItemExtensions;
*///?}

public class SpikeItem extends Item {
	public SpikeItem(Properties properties) {
		super(properties);
	}

	//? if <1.21.11 && !fabric {
	@Override
	public void initializeClient(Consumer<IClientItemExtensions> consumer) {
		consumer.accept(new IClientItemExtensions() {
			@Override
			public BlockEntityWithoutLevelRenderer getCustomRenderer() {
				return DirectSpike.itemRenderer();
			}
		});
	}
	//?}
}
