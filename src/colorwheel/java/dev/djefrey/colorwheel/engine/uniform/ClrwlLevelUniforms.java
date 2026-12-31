package dev.djefrey.colorwheel.engine.uniform;

import dev.engine_room.flywheel.api.backend.RenderContext;
//? if >=26.1 {
/*import dev.engine_room.flywheel.backend.engine.uniform.LevelUniforms;
*///?}
import dev.engine_room.flywheel.backend.engine.uniform.UniformBuffer;
import net.minecraft.client.multiplayer.ClientLevel;
//? if >=26.1 {
/*import net.minecraft.client.renderer.state.level.LevelRenderState;
*///?} else {
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;
//?}
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

public final class ClrwlLevelUniforms extends UniformWriter
{
	private static final int SIZE = 16 * 4 + 4 * 16;
	static final UniformBuffer BUFFER = new UniformBuffer(ClrwlUniforms.LEVEL_INDEX, SIZE);

	//? if <26.1 {
	private static final Vector3f LIGHT0_DIRECTION = new Vector3f();
	private static final Vector3f LIGHT1_DIRECTION = new Vector3f();

	public static void levelLights(Vector3f light0, Vector3f light1)
	{
		LIGHT0_DIRECTION.set(light0);
		LIGHT1_DIRECTION.set(light1);
	}
	//?}

	private ClrwlLevelUniforms()
	{
	}

	public static void update(RenderContext context)
	{
		long ptr = BUFFER.ptr();

		ClientLevel level = context.level();
		float partialTick = context.partialTick();
		//? if >=26.1 {
		/*LevelRenderState levelRenderState = context.levelRenderState();
		int cloudColor = levelRenderState.cloudColor;
		*///?} else {
		LevelRenderState levelRenderState = Minecraft.getInstance().gameRenderer.getLevelRenderState();
		int cloudColor = context.camera().attributeProbe().getValue(EnvironmentAttributes.CLOUD_COLOR, partialTick);
		//?}

		int skyColor = levelRenderState.skyRenderState.skyColor;
		ptr = writeVec4(ptr, ARGB.redFloat(skyColor), ARGB.greenFloat(skyColor), ARGB.blueFloat(skyColor), 1f);
		ptr = writeVec4(ptr, ARGB.redFloat(cloudColor), ARGB.greenFloat(cloudColor), ARGB.blueFloat(cloudColor), 1f);

		//? if >=26.1 {
		/*ptr = writeVec3(ptr, LevelUniforms.LIGHT0_DIRECTION);
		ptr = writeVec3(ptr, LevelUniforms.LIGHT1_DIRECTION);

		long dayTime = level.getOverworldClockTime();
		*///?} else {
		ptr = writeVec3(ptr, LIGHT0_DIRECTION);
		ptr = writeVec3(ptr, LIGHT1_DIRECTION);

		long dayTime = level.getDayTime();
		//?}
		long levelDay = dayTime / 24000L;
		float timeOfDay = (float) (dayTime - levelDay * 24000L) / 24000f;
		ptr = writeInt(ptr, (int) (levelDay % 0x7FFFFFFFL));
		ptr = writeFloat(ptr, timeOfDay);

		ptr = writeInt(ptr, level.dimensionType().hasSkyLight() ? 1 : 0);

		float sunAngle = levelRenderState.skyRenderState.sunAngle;
		ptr = writeFloat(ptr, sunAngle);
		float moonAngle = levelRenderState.skyRenderState.moonAngle;
		ptr = writeFloat(ptr, moonAngle);
		float starAngle = levelRenderState.skyRenderState.starAngle;
		ptr = writeFloat(ptr, starAngle);

		int moonPhase = levelRenderState.skyRenderState.moonPhase.index();
		ptr = writeFloat(ptr, DimensionType.MOON_BRIGHTNESS_PER_PHASE[moonPhase]);
		ptr = writeInt(ptr, moonPhase);
		float starBrightness = levelRenderState.skyRenderState.starBrightness;
		ptr = writeFloat(ptr, starBrightness);

		ptr = writeInt(ptr, level.isRaining() ? 1 : 0);
		ptr = writeFloat(ptr, level.getRainLevel(partialTick));
		ptr = writeInt(ptr, level.isThundering() ? 1 : 0);
		ptr = writeFloat(ptr, level.getThunderLevel(partialTick));

		ptr = writeFloat(ptr, level.getSkyDarken());

		ptr = writeInt(ptr, level.dimensionType().cardinalLightType().ordinal());

		// TODO: use defines for custom dimension ids
        int dimensionId;
        ResourceKey<Level> dimension = level.dimension();
        if (Level.OVERWORLD.equals(dimension))
		{
            dimensionId = 0;
        }
		else if (Level.NETHER.equals(dimension))
		{
            dimensionId = 1;
        }
		else if (Level.END.equals(dimension))
		{
            dimensionId = 2;
        }
		else
		{
            dimensionId = -1;
        }
        ptr = writeInt(ptr, dimensionId);

		BUFFER.markDirty();
    }
}
