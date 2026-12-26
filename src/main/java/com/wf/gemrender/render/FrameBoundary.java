package com.wf.gemrender.render;

import com.wf.gemrender.asset.LoadPace;
import com.wf.gemrender.asset.ModelCache;
import com.wf.gemrender.direct.DirectStaging;
import com.wf.gemrender.texture.BlockCompute;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.ApiStatus;

/**
 * Once per rendered frame, before anything draws ({@code GameRendererFrameMixin}): never per level render (offscreen
 * views nest {@code renderLevel}) or per upload, else resident bone blocks are evicted mid-frame and re-sent.
 */
@ApiStatus.Internal
public final class FrameBoundary {
    private FrameBoundary() {
    }

    public static void run() {
        BoneBuffer.direct()
                .endFrame();
        PoseCache.getInstance()
                .endFrame();
        FrameCost.getInstance()
                .endFrame();
        DirectStaging.frame();
        BlockCompute.HERE.frame(Minecraft.getInstance().level != null);
        ModelCache.nextFrame();
        LoadPace.HERE.frame(System.nanoTime(), Minecraft.getInstance().level != null);
    }
}
