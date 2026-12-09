package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.gltf.RigPatch;
import net.minecraft.client.model.HumanoidModel;

import java.util.List;
import java.util.Map;

/**
 * Wearer body with more joints than vanilla's six parts (elbows, knees, ...), installed by the mod that draws that
 * body: {@link ArmorAppearances#setRig}. Applies to models declared through
 * {@link com.wf.gemrender.asset.GemRenderModels#armor}.
 */
public interface ArmorRig {
    /**
     * Vanilla part -> glTF node, by name: {@link ArmorAppearance#bones} default. A name the asset lacks is skipped (a
     * helmet has no leg).
     */
    Map<String, String> DEFAULT_BONES = Map.of(
            "head", "head",
            "body", "body",
            "left_arm", "left_arm",
            "right_arm", "right_arm",
            "left_leg", "left_leg",
            "right_leg", "right_leg");

    /** Part order of {@code slots} in {@link #pose}. */
    List<String> PARTS = List.of("head", "body", "left_arm", "right_arm", "left_leg", "right_leg");

    /** Import: {@code bones} = vanilla part -> node name, {@link #DEFAULT_BONES} keys. */
    void patch(RigPatch.Rig rig, Map<String, String> bones);

    /**
     * Per draw, after the vanilla part poses: {@code parts} = the wearer's posed parts, {@code slots} = node slot per
     * {@link #PARTS} entry, {@code -1} = absent.
     */
    void pose(HumanoidModel<?> parts, NodeTable table, float[] state, int[] slots);
}
