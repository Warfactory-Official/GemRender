package dev.djefrey.colorwheel.neoforge;

import dev.djefrey.colorwheel.ClrwlPresence;
import dev.djefrey.colorwheel.Colorwheel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = Colorwheel.MOD_ID, dist = Dist.CLIENT)
public final class ClrwlNeoForge
{
    public ClrwlNeoForge(IEventBus modEventBus, ModContainer modContainer)
    {
        if (!ClrwlPresence.active())
        {
            return;
        }

        boolean hasFlywheel = hasFlywheel();

        Colorwheel.init(hasFlywheel);

        if (hasFlywheel)
        {
            IEventBus gameEventBus = NeoForge.EVENT_BUS;

            ClrwlConfigNeoForge.INSTANCE.registerSpecs(modContainer);

            clientInit(gameEventBus, modEventBus);
        }
    }

    private static void clientInit(IEventBus gameEventBus, IEventBus modEventBus)
    {
        gameEventBus.addListener(ClrwlCommandsNeoForge::registerClientCommands);

        if (hasPonder())
        {
            gameEventBus.addListener(EventPriority.LOWEST, ClrwlNeoForge::onRenderWorld);
        }
    }

    public static void onRenderWorld(RenderLevelStageEvent event)
    {
        if (!Colorwheel.getSafeFlw().isColorwheelCurrentBackend())
        {
            return;
        }
    }

    public static boolean hasFlywheel()
    {
        return LoadingModList.get().getModFileById("flywheel") != null;
    }

    public static boolean hasPonder()
    {
        return LoadingModList.get().getModFileById("ponder") != null;
    }
}
