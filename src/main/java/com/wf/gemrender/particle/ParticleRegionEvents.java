package com.wf.gemrender.particle;

import com.wf.gemrender.GemRender;
import dev.engine_room.flywheel.api.event.EndClientResourceReloadEvent;
//? if neoforge {
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
//?} else {
/*import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
*///?}

/** {@link ParticleRegion} and {@link DecalRing} ticks on NeoForge and Forge; Fabric registers in {@code GemRenderFabric}. */
@EventBusSubscriber(modid = GemRender.MOD_ID, value = Dist.CLIENT)
public final class ParticleRegionEvents {
    private ParticleRegionEvents() {
    }

    //? if neoforge {
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ParticleRegion.tickAll();
        DecalRing.tickAll();
    }
    //?} else {
    /*@SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            ParticleRegion.tickAll();
            DecalRing.tickAll();
        }
    }
    *///?}

    @SubscribeEvent
    public static void onEndClientResourceReload(EndClientResourceReloadEvent event) {
        if (event.error()
                .isEmpty()) {
            ParticleRegion.reloadAll();
        }
    }
}
