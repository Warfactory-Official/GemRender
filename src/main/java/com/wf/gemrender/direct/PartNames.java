package com.wf.gemrender.direct;

//? if <1.21.11 {
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * {@link ModelPart} name and parent, linked when the parent is constructed: fields ({@code ModelPartMixin},
 * {@link Linked}); without the mixin (unit tests, dedicated-server dist) a weak map.
 */
@ApiStatus.Internal
public final class PartNames {
    /** Parent strong: a model keeps only its child parts, the root would be collected. */
    private static final Map<ModelPart, Link> UNMIXED = new WeakHashMap<>();

    private PartNames() {
    }

    /** {@code ModelPartMixin}. */
    public interface Linked {
        @Nullable
        String gemrender$name();

        @Nullable
        ModelPart gemrender$parent();

        void gemrender$link(String name, ModelPart parent);
    }

    public static void link(ModelPart child, String name, ModelPart parent) {
        if ((Object) child instanceof Linked linked) {
            linked.gemrender$link(name, parent);
            return;
        }
        synchronized (UNMIXED) {
            UNMIXED.put(child, new Link(name, parent));
        }
    }

    /** {@code getChild} name; root (no parent) => {@code "root"}. */
    static String name(ModelPart part) {
        String name;
        if ((Object) part instanceof Linked linked) {
            name = linked.gemrender$name();
        } else {
            synchronized (UNMIXED) {
                Link link = UNMIXED.get(part);
                name = link == null ? null : link.name;
            }
        }
        return name == null ? "root" : name;
    }

    @Nullable
    static ModelPart parent(ModelPart part) {
        if ((Object) part instanceof Linked linked) {
            return linked.gemrender$parent();
        }
        synchronized (UNMIXED) {
            Link link = UNMIXED.get(part);
            return link == null ? null : link.parent;
        }
    }

    /** Links {@code root}'s tree from {@code visit} paths (parts with cubes and their ancestors): no-mixin seam. */
    static void linkTree(ModelPart root) {
        root.visit(new PoseStack(), (pose, path, index, cube) -> {
            ModelPart part = root;
            if (!path.isEmpty()) {
                for (String name : path.substring(1)
                        .split("/")) {
                    ModelPart child = part.getChild(name);
                    link(child, name, part);
                    part = child;
                }
            }
        });
    }

    private record Link(String name, ModelPart parent) {
    }
}
//?}
