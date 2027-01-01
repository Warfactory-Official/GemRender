package dev.engine_room.flywheel.impl;

import java.util.Optional;

import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.jetbrains.annotations.UnknownNullability;

import dev.engine_room.flywheel.api.Flywheel;
import dev.engine_room.flywheel.api.event.EndClientResourceReloadEvent;
import dev.engine_room.flywheel.api.event.ReloadLevelRendererEvent;
import dev.engine_room.flywheel.backend.compile.FlwProgramsReloader;
import dev.engine_room.flywheel.backend.engine.uniform.Uniforms;
import dev.engine_room.flywheel.lib.util.LevelAttached;
import dev.engine_room.flywheel.lib.util.RendererReloadCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.CrashReportCallables;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientResourceLoadFinishedEvent;
import net.neoforged.neoforge.client.event.RegisterDebugEntriesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

// Level rendering, entity and tick hooks are mixins shared with Fabric; only the rest goes through events.
@Mod(value = Flywheel.ID, dist = Dist.CLIENT)
public final class FlywheelNeoForge {
    @UnknownNullability
    private static ArtifactVersion version;

    public FlywheelNeoForge(IEventBus modEventBus, ModContainer modContainer) {
        version = modContainer.getModInfo().getVersion();

        IEventBus gameEventBus = NeoForge.EVENT_BUS;

        NeoForgeFlwConfig.INSTANCE.registerSpecs(modContainer);

        registerImplEventListeners(gameEventBus, modEventBus);
        registerLibEventListeners(gameEventBus, modEventBus);
        registerBackendEventListeners(gameEventBus, modEventBus);

        CrashReportCallables.registerCrashCallable("Flywheel Backend", BackendManagerImpl::getBackendString);
        FlwImpl.init();
    }

    private static void registerImplEventListeners(IEventBus gameEventBus, IEventBus modEventBus) {
        gameEventBus.addListener((ReloadLevelRendererEvent e) -> BackendManagerImpl.onReloadLevelRenderer(e.level()));

        gameEventBus.addListener(FlwCommands::registerClientCommands);

        // NeoForge raises this only for a reload that succeeded, so the error is always empty.
        gameEventBus.addListener((ClientResourceLoadFinishedEvent e) -> {
            Minecraft minecraft = Minecraft.getInstance();
            ModLoader.postEvent(new EndClientResourceReloadEvent(minecraft, minecraft.getResourceManager(), e.isInitial(), Optional.empty()));
        });

        modEventBus.addListener((RegisterDebugEntriesEvent e) -> {
            e.register(FlwDebugScreenEntry.ID, new FlwDebugScreenEntry());
            e.includeInProfile(FlwDebugScreenEntry.ID, DebugScreenProfile.DEFAULT, DebugScreenEntryStatus.IN_OVERLAY);
            e.includeInProfile(FlwDebugScreenEntry.ID, DebugScreenProfile.PERFORMANCE, DebugScreenEntryStatus.NEVER);
        });

        modEventBus.addListener((EndClientResourceReloadEvent e) -> BackendManagerImpl.onEndClientResourceReload(e.error().isPresent()));

        modEventBus.addListener((FMLCommonSetupEvent e) -> {
            // Registries.COMMAND_ARGUMENT_TYPE is synced and Flywheel is client only, so only the class lookup is filled.
            ArgumentTypeInfos.registerByClass(BackendArgument.class, BackendArgument.INFO);
            ArgumentTypeInfos.registerByClass(DebugModeArgument.class, DebugModeArgument.INFO);
            ArgumentTypeInfos.registerByClass(LightSmoothnessArgument.class, LightSmoothnessArgument.INFO);
        });
    }

    private static void registerLibEventListeners(IEventBus gameEventBus, IEventBus modEventBus) {
        gameEventBus.addListener((LevelEvent.Unload e) -> LevelAttached.invalidateLevel(e.getLevel()));

        modEventBus.addListener((EndClientResourceReloadEvent e) -> RendererReloadCache.onReloadLevelRenderer());
    }

    private static void registerBackendEventListeners(IEventBus gameEventBus, IEventBus modEventBus) {
        gameEventBus.addListener((ReloadLevelRendererEvent e) -> Uniforms.onReloadLevelRenderer());

        modEventBus.addListener((AddClientReloadListenersEvent e) -> e.addListener(
            ResourceLocation.fromNamespaceAndPath(Flywheel.ID, "programs"), FlwProgramsReloader.INSTANCE));
    }

    public static ArtifactVersion version() {
        return version;
    }
}
