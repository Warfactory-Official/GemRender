package com.wf.gemrender.direct;

import org.joml.Matrix4f;

/** A worn piece as {@link ArmorAppearances#draw} posed it; valid until that appearance's next draw. */
public interface WornPose {
    /** Node {@code name}'s matrix in the draw's {@code PoseStack} space into {@code out}; false => no such node. */
    boolean node(String name, Matrix4f out);
}
