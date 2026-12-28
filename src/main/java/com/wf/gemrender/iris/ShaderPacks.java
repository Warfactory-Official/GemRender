package com.wf.gemrender.iris;

//? if colorwheel {
import dev.djefrey.colorwheel.accessors.iris.ProgramSetAccessor;
//?}
import dev.engine_room.flywheel.api.backend.Backend;
import dev.engine_room.flywheel.api.backend.BackendManager;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.vertices.ImmediateState;

public final class ShaderPacks {
    private static volatile boolean irisLoaded;

    private ShaderPacks() {
    }

    static void irisLoaded(boolean loaded) {
        irisLoaded = loaded;
    }

    public static boolean inUse() {
        return irisLoaded && IrisApi.getInstance()
                .isShaderPackInUse();
    }

    /** Pack active and the level being drawn into its targets; GUI draws answer false. */
    public static boolean drawingLevel() {
        return inUse() && ImmediateState.isRenderingLevel;
    }

    /**
     * Flywheel instances lose their material's fragment stage (paint, PBR): any pack, except through Colorwheel on a
     * pack with its own Colorwheel programs. Render thread.
     */
    public static boolean dropsMaterials() {
        if (!inUse()) {
            return false;
        }
        Backend backend = BackendManager.currentBackend();
        return !Backend.REGISTRY.getIdOrThrow(backend)
                .getNamespace()
                .equals("colorwheel") || Colorwheel.fallback();
    }

    /** Loaded only once a Colorwheel backend is current. */
    private static final class Colorwheel {
        static boolean fallback() {
            //? if colorwheel {
            return Iris.getCurrentPack()
                    .map(pack -> ((ProgramSetAccessor) pack.getProgramSet(Iris.getCurrentDimension()))
                            .colorwheel$isFallbackMode())
                    .orElse(true);
            //?} else {
            /*return true;
            *///?}
        }
    }
}
