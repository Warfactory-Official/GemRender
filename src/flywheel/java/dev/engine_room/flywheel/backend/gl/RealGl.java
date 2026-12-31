package dev.engine_room.flywheel.backend.gl;

import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
//? if neoforge {
import net.neoforged.neoforge.client.blaze3d.validation.ValidationGpuDevice;
import net.neoforged.neoforge.client.blaze3d.validation.ValidationGpuTexture;
//?}

/**
 * The GL objects behind vanilla's device and textures. NeoForge wraps both while its Blaze3D validation is on, as it is
 * by default in a dev run, and a plain cast then throws.
 */
public final class RealGl {
    private RealGl() {
    }

    public static GpuDevice unwrap(GpuDevice device) {
        //? if neoforge {
        if (device instanceof ValidationGpuDevice validation) {
            return validation.getRealDevice();
        }
        //?}
        return device;
    }

    public static GlDevice device() {
        return (GlDevice) unwrap(RenderSystem.getDevice());
    }

    public static GlTexture texture(GpuTexture texture) {
        //? if neoforge {
        if (texture instanceof ValidationGpuTexture validation) {
            return (GlTexture) validation.getRealTexture();
        }
        //?}
        return (GlTexture) texture;
    }
}
