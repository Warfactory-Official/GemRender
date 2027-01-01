package com.wf.gemrender.direct;

public final class DirectReload {
    private DirectReload() {
    }

    public static void run() {
        DirectStaging.clear();
        ResidentModels.freeAll();
        InstanceCull.freeAll();
        DirectRenderer.freeAll();
        DirectRenderer.releaseGuest();
        DirectProgram.getInstance()
                .delete();
        DirectProgram.multi()
                .delete();
        DirectTextures.clear();
        //? if <1.21.11 {
        LayerRig.invalidate();
        EntityCapture.invalidate();
        //?}
        //? if <26.1 {
        CoveredSkins.clear();
        //?}
    }
}
