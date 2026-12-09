package com.wf.gemrender.direct;

//? if <26.1 {
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// 26.1: ItemStack needs bound components (no data load in unit tests).
class ArmorAppearancesTest {
    // Bootstrap may throw past the item registry on 1.20.1; see ParticleSweepScaleTest.
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        try {
            Bootstrap.bootStrap();
        } catch (Throwable pastWhatTheRegistriesNeeded) {
            // Checked below.
        }
    }

    @Test
    void lookupByItem() {
        ArmorAppearance helmet = (entity, stack, slot) -> null;
        ArmorAppearances.register(Items.GOLDEN_HELMET, helmet);
        assertThat(ArmorAppearances.get(new ItemStack(Items.GOLDEN_HELMET))).isSameAs(helmet);
        assertThat(ArmorAppearances.get(new ItemStack(Items.GOLDEN_BOOTS))).isNull();
        assertThat(ArmorAppearances.get(ItemStack.EMPTY)).isNull();
    }
}
//?}
