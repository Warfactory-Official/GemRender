package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import net.minecraft.SharedConstants;
//? if >=1.21.11 {
/*import net.minecraft.client.model.animal.cow.CowModel;
import net.minecraft.client.model.animal.pig.PigModel;
*///?} else {
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.PigModel;
//?}
import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EntityAppearancesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static EntityAppearance named() {
        return new EntityAppearance() {
            @Nullable
            @Override
            public GemRenderGltfModel model(@Nullable LivingEntity entity, net.minecraft.client.model.EntityModel<?> m) {
                return null;
            }

            @Override
            public boolean pose(@Nullable LivingEntity entity, net.minecraft.client.model.EntityModel<?> m,
                                GemRenderGltfModel gltf, Matrix4f[] palette) {
                return false;
            }
        };
    }

    @Test
    void typeBeforeNearestClassBeforeSuperclass() {
        var pigRoot = PigModel.createBodyLayer(CubeDeformation.NONE)
                .bakeRoot();
        var cowRoot = CowModel.createBodyLayer()
                .bakeRoot();
        //? if >=1.21.11 {
        /*var pig = new PigModel(pigRoot);
        var cow = new CowModel(cowRoot);
        *///?} else {
        PigModel<?> pig = new PigModel<>(pigRoot);
        CowModel<?> cow = new CowModel<>(cowRoot);
        //?}
        EntityAppearance quadruped = named();
        EntityAppearance pigClass = named();
        EntityAppearance pigType = named();

        EntityAppearances.register(QuadrupedModel.class, quadruped);
        assertThat(EntityAppearances.find(EntityType.PIG, pig)).isSameAs(quadruped);
        assertThat(EntityAppearances.find(null, cow)).isSameAs(quadruped);

        EntityAppearances.register(PigModel.class, pigClass);
        assertThat(EntityAppearances.find(EntityType.PIG, pig)).isSameAs(pigClass);
        assertThat(EntityAppearances.find(EntityType.COW, cow)).isSameAs(quadruped);

        EntityAppearances.register(EntityType.PIG, pigType);
        assertThat(EntityAppearances.find(EntityType.PIG, pig)).isSameAs(pigType);
        assertThat(EntityAppearances.find(EntityType.COW, pig)).isSameAs(pigClass);
    }

    @Test
    void nonModelClassRefused() {
        assertThatThrownBy(() -> EntityAppearances.register(String.class, named()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
