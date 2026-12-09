package com.wf.gemrender.light;

import com.wf.gemrender.render.TextureUnits;
import com.wf.gemrender.water.GpuStampTimer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.*;
import static org.lwjgl.opengl.GL30C.GL_RG32UI;
import static org.lwjgl.opengl.GL30C.GL_RG_INTEGER;

/**
 * Per-section 64-bit light masks, {@code GRID^3} sections toroidal around the camera
 * ({@code cell = section & (GRID - 1)}). Fragments beyond the window alias a near cell: extra loop
 * iterations, never wrong light (exact range + cone in the shader).
 *
 * <p>{@link #compute}: cells written in place by {@link LightGridCompute} from the bound light UBO; else built here
 * and uploaded in dirty boxes. Both run the same float tests.
 */
final class LightGrid {
    static final int GRID = 32;

    static final int UNIT = TextureUnits.LIGHT_GRID;

    /** Blocks added to the bound-sphere box test; loop / dispatch bounds pad twice that. */
    static final float PAD = 1.0f / 64.0f;
    static final float CELL_RADIUS = 8.0f * (float) Math.sqrt(3.0);

    private static final int HALF = GRID / 2;

    private final boolean compute;
    @Nullable
    private final IntBuffer cells;
    private final GpuStampTimer gpu = new GpuStampTimer();

    private int textureId;

    /** Absolute section boxes {min xyz, max xyz}; empty = min > max. */
    private final int[] previous = {1, 1, 1, 0, 0, 0};
    private final int[] current = {1, 1, 1, 0, 0, 0};
    private final int[] lo = new int[3];
    private final int[] hi = new int[3];

    private int cellTests;
    private int cellsLit;
    private long builds;

    LightGrid(boolean compute) {
        this.compute = compute;
        cells = compute ? null : MemoryUtil.memCallocInt(GRID * GRID * GRID * 2);
    }

    boolean compute() {
        return compute;
    }

    void begin() {
        if (!compute) {
            clear(previous);
        }
        System.arraycopy(current, 0, previous, 0, 6);
        current[0] = current[1] = current[2] = 1;
        current[3] = current[4] = current[5] = 0;
        cellTests = 0;
        cellsLit = 0;
        builds++;
    }

    private void clear(int[] box) {
        for (int z = box[2]; z <= box[5]; z++) {
            for (int y = box[1]; y <= box[4]; y++) {
                for (int x = box[0]; x <= box[3]; x++) {
                    int i = index(x, y, z);
                    cells.put(i, 0);
                    cells.put(i + 1, 0);
                }
            }
        }
    }

    private static int index(int sx, int sy, int sz) {
        return ((((sz & (GRID - 1)) * GRID + (sy & (GRID - 1))) * GRID) + (sx & (GRID - 1))) * 2;
    }

    /**
     * Light {@code slot}'s bound sphere (camera-relative) over the window; per cell: section box vs bound box (+
     * {@link #PAD}), cell bounding sphere vs light sphere (point) or sphere + cone (spot).
     * {@code f*} = camera position minus {@code camS* * 16}, as the UBO header.
     */
    void add(int slot, LightFrame.Light light, int camSx, int camSy, int camSz, float fx, float fy, float fz) {
        int[] camS = {camSx, camSy, camSz};
        float[] frac = {fx, fy, fz};
        float[] centre = {light.boundX, light.boundY, light.boundZ};
        for (int a = 0; a < 3; a++) {
            double base = (double) frac[a] + centre[a];
            lo[a] = Math.max(camS[a] - HALF, camS[a] + (int) Math.floor((base - light.boundR - 2.0 * PAD) / 16.0));
            hi[a] = Math.min(camS[a] + HALF - 1, camS[a] + (int) Math.floor((base + light.boundR + 2.0 * PAD) / 16.0));
            if (lo[a] > hi[a]) {
                return;
            }
        }
        if (compute) {
            grow(lo[0], lo[1], lo[2]);
            grow(hi[0], hi[1], hi[2]);
            return;
        }

        int word = slot >> 5;
        int bit = 1 << (slot & 31);
        float reach = light.range + CELL_RADIUS;
        float highX = light.boundX + light.boundR + PAD, lowX = light.boundX - light.boundR - PAD;
        float highY = light.boundY + light.boundR + PAD, lowY = light.boundY - light.boundR - PAD;
        float highZ = light.boundZ + light.boundR + PAD, lowZ = light.boundZ - light.boundR - PAD;
        for (int z = lo[2]; z <= hi[2]; z++) {
            float cornerZ = (float) ((z - camSz) * 16) - fz;
            if (cornerZ > highZ || cornerZ + 16.0f <= lowZ) {
                continue;
            }
            float cz = ((float) ((z - camSz) * 16 + 8) - fz) - light.rz;
            for (int y = lo[1]; y <= hi[1]; y++) {
                float cornerY = (float) ((y - camSy) * 16) - fy;
                if (cornerY > highY || cornerY + 16.0f <= lowY) {
                    continue;
                }
                float cy = ((float) ((y - camSy) * 16 + 8) - fy) - light.ry;
                for (int x = lo[0]; x <= hi[0]; x++) {
                    float cornerX = (float) ((x - camSx) * 16) - fx;
                    if (cornerX > highX || cornerX + 16.0f <= lowX) {
                        continue;
                    }
                    float cx = ((float) ((x - camSx) * 16 + 8) - fx) - light.rx;
                    cellTests++;
                    float d2 = cx * cx + cy * cy + cz * cz;
                    if (d2 >= reach * reach) {
                        continue;
                    }
                    if (light.spot && !coneHitsSphere(light, reach, cx, cy, cz, d2)) {
                        continue;
                    }
                    int i = index(x, y, z) + word;
                    cells.put(i, cells.get(i) | bit);
                    cellsLit++;
                    grow(x, y, z);
                }
            }
        }
    }

    /** Sphere (cell, radius CELL_RADIUS, offset v from apex) vs cone of half angle outer, length range. */
    private static boolean coneHitsSphere(LightFrame.Light light, float reach, float vx, float vy, float vz,
                                          float d2) {
        float axial = vx * light.dx + vy * light.dy + vz * light.dz;
        float closest = light.cosOuter * (float) Math.sqrt(Math.max(0.0f, d2 - axial * axial))
                - axial * light.sinOuter;
        return closest <= CELL_RADIUS && axial <= reach && axial >= -CELL_RADIUS;
    }

    private void grow(int x, int y, int z) {
        if (current[0] > current[3]) {
            current[0] = current[3] = x;
            current[1] = current[4] = y;
            current[2] = current[5] = z;
            return;
        }
        current[0] = Math.min(current[0], x);
        current[1] = Math.min(current[1], y);
        current[2] = Math.min(current[2], z);
        current[3] = Math.max(current[3], x);
        current[4] = Math.max(current[4], y);
        current[5] = Math.max(current[5], z);
    }

    /** After {@link #add}s; compute: light UBO bound at {@link LightFrame#UBO_BINDING}. */
    void upload() {
        if (compute) {
            ensureTexture();
            gpu.begin();
            LightGridCompute.build(textureId, previous, current);
            gpu.end();
            return;
        }
        int previousUnit = TextureUnits.activate(UNIT);
        // NativeImage uploads leave ROW_LENGTH / SKIP_* set => full upload overreads `cells` (SIGSEGV).
        glPixelStorei(GL_UNPACK_ROW_LENGTH, GRID);
        glPixelStorei(GL_UNPACK_IMAGE_HEIGHT, GRID);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
        glPixelStorei(GL_UNPACK_SKIP_IMAGES, 0);
        if (textureId == 0) {
            textureId = glGenTextures();
            glBindTexture(GL_TEXTURE_3D, textureId);
            parameters();
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RG32UI, GRID, GRID, GRID, 0, GL_RG_INTEGER, GL_UNSIGNED_INT, cells);
        } else {
            glBindTexture(GL_TEXTURE_3D, textureId);
            uploadBox(previous);
            uploadBox(current);
        }
        resetUnpack();
        TextureUnits.restore(previousUnit);
    }

    /** Zero texture, written only by {@link LightGridCompute} afterwards. */
    private void ensureTexture() {
        if (textureId != 0) {
            return;
        }
        int previousUnit = TextureUnits.activate(UNIT);
        IntBuffer zeros = MemoryUtil.memCallocInt(GRID * GRID * GRID * 2);
        try {
            resetUnpack();
            textureId = glGenTextures();
            glBindTexture(GL_TEXTURE_3D, textureId);
            parameters();
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RG32UI, GRID, GRID, GRID, 0, GL_RG_INTEGER, GL_UNSIGNED_INT, zeros);
        } finally {
            MemoryUtil.memFree(zeros);
            TextureUnits.restore(previousUnit);
        }
    }

    private static void parameters() {
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAX_LEVEL, 0);
    }

    private static void resetUnpack() {
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glPixelStorei(GL_UNPACK_IMAGE_HEIGHT, 0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
        glPixelStorei(GL_UNPACK_SKIP_IMAGES, 0);
    }

    void bind() {
        int previousUnit = TextureUnits.activate(UNIT);
        glBindTexture(GL_TEXTURE_3D, textureId);
        TextureUnits.restore(previousUnit);
    }

    int textureId() {
        return textureId;
    }

    /** Box spans <= GRID per axis => <= 2 wrapped runs per axis. */
    private void uploadBox(int[] box) {
        if (box[0] > box[3]) {
            return;
        }
        int[][] runs = new int[3][];
        for (int a = 0; a < 3; a++) {
            int start = box[a] & (GRID - 1);
            int length = box[a + 3] - box[a] + 1;
            runs[a] = start + length <= GRID ? new int[] {start, length}
                    : new int[] {start, GRID - start, 0, length - (GRID - start)};
        }
        for (int iz = 0; iz < runs[2].length; iz += 2) {
            for (int iy = 0; iy < runs[1].length; iy += 2) {
                for (int ix = 0; ix < runs[0].length; ix += 2) {
                    glPixelStorei(GL_UNPACK_SKIP_PIXELS, runs[0][ix]);
                    glPixelStorei(GL_UNPACK_SKIP_ROWS, runs[1][iy]);
                    glPixelStorei(GL_UNPACK_SKIP_IMAGES, runs[2][iz]);
                    glTexSubImage3D(GL_TEXTURE_3D, 0, runs[0][ix], runs[1][iy], runs[2][iz], runs[0][ix + 1],
                            runs[1][iy + 1], runs[2][iz + 1], GL_RG_INTEGER, GL_UNSIGNED_INT, cells);
                }
            }
        }
    }

    String report() {
        return "grid=" + (compute ? "gpu" : "cpu") + " gridBuilds=" + builds + " cellTests=" + cellTests
                + " cellsLit=" + cellsLit + " gridGpuUs=" + gpu.meanMicros();
    }

    void resetRun() {
        builds = 0;
        gpu.reset();
    }
}
