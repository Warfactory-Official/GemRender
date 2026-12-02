package com.wf.gemrender.gltf.meshopt;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

/**
 * glb with meshopt-compressed bufferViews -> plain glb, so the vendored jgltf parser sees no extension.
 * Views decode in parallel above {@link #PARALLEL_BYTES}.
 */
public final class MeshoptGlb {
    public static final String EXT = "EXT_meshopt_compression";
    public static final String KHR = "KHR_meshopt_compression";
    private static final int PARALLEL_BYTES = 128 * 1024;
    private static final int MAGIC = 0x46546C67;
    private static final int CHUNK_JSON = 0x4E4F534A;
    private static final int CHUNK_BIN = 0x004E4942;
    private static final int BYTE = 5120;
    private static final int UNSIGNED_BYTE = 5121;
    private static final int SHORT = 5122;
    private static final int UNSIGNED_SHORT = 5123;
    private static final int FLOAT = 5126;

    private MeshoptGlb() {
    }

    public static InputStream expand(InputStream in) throws IOException {
        byte[] data = in.readAllBytes();
        byte[] out = expand(data);
        return new ByteArrayInputStream(out);
    }

    /** {@code glb} itself when it carries neither extension. */
    public static byte[] expand(byte[] glb) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN);
        if (glb.length < 20 || b.getInt(0) != MAGIC || b.getInt(16) != CHUNK_JSON) {
            return glb;
        }
        int jsonLen = b.getInt(12);
        String text = new String(glb, 20, jsonLen, StandardCharsets.UTF_8);
        if (!text.contains(EXT) && !text.contains(KHR)) {
            return glb;
        }
        int binHeader = 20 + jsonLen;
        if (binHeader + 8 > glb.length || b.getInt(binHeader + 4) != CHUNK_BIN) {
            throw new IOException("meshopt glb without a BIN chunk");
        }
        int binOff = binHeader + 8;
        int binLen = b.getInt(binHeader);

        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        JsonArray views = json.getAsJsonArray("bufferViews");
        List<Job> jobs = new ArrayList<>();
        int[] offsets = new int[views.size()];
        int total = 0;
        long compressed = 0;
        for (int i = 0; i < views.size(); i++) {
            JsonObject view = views.get(i).getAsJsonObject();
            total = (total + 3) & ~3;
            offsets[i] = total;
            int length = view.get("byteLength").getAsInt();
            JsonObject ext = extension(view);
            if (ext != null) {
                jobs.add(Job.of(ext, total, length, binOff, binLen));
                compressed += ext.get("byteLength").getAsInt();
            }
            total += length;
        }

        byte[] bin = new byte[(total + 3) & ~3];
        for (int i = 0; i < views.size(); i++) {
            JsonObject view = views.get(i).getAsJsonObject();
            if (extension(view) == null) {
                int src = binOff + (view.has("byteOffset") ? view.get("byteOffset").getAsInt() : 0);
                System.arraycopy(glb, src, bin, offsets[i], view.get("byteLength").getAsInt());
            }
        }
        if (compressed >= PARALLEL_BYTES && jobs.size() > 1) {
            try {
                jobs.parallelStream().forEach(j -> run(j, glb, bin));
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
        } else {
            for (Job j : jobs) {
                j.decode(glb, bin);
            }
        }

        for (int i = 0; i < views.size(); i++) {
            JsonObject view = views.get(i).getAsJsonObject();
            view.addProperty("buffer", 0);
            view.addProperty("byteOffset", offsets[i]);
            JsonObject exts = view.getAsJsonObject("extensions");
            if (exts != null) {
                exts.remove(EXT);
                exts.remove(KHR);
                if (exts.size() == 0) {
                    view.remove("extensions");
                }
            }
        }
        byte[] full = dequantize(json, views, bin);
        JsonArray buffers = new JsonArray();
        JsonObject buffer = new JsonObject();
        buffer.addProperty("byteLength", full.length);
        buffers.add(buffer);
        json.add("buffers", buffers);
        strip(json, "extensionsUsed");
        strip(json, "extensionsRequired");
        return write(json.toString().getBytes(StandardCharsets.UTF_8), full);
    }

    /** vendored readers take FLOAT animation outputs / normals / tangents; gltfpack stores them as normalized ints. */
    private static byte[] dequantize(JsonObject json, JsonArray views, byte[] bin) {
        JsonArray accessors = json.getAsJsonArray("accessors");
        Set<Integer> targets = new LinkedHashSet<>();
        for (JsonElement a : json.has("animations") ? json.getAsJsonArray("animations") : new JsonArray()) {
            for (JsonElement s : a.getAsJsonObject().getAsJsonArray("samplers")) {
                quantized(accessors, s.getAsJsonObject().get("output").getAsInt(), targets);
            }
        }
        for (JsonElement m : json.has("meshes") ? json.getAsJsonArray("meshes") : new JsonArray()) {
            for (JsonElement p : m.getAsJsonObject().getAsJsonArray("primitives")) {
                JsonObject primitive = p.getAsJsonObject();
                attributes(primitive.getAsJsonObject("attributes"), accessors, targets);
                for (JsonElement t : primitive.has("targets") ? primitive.getAsJsonArray("targets") : new JsonArray()) {
                    attributes(t.getAsJsonObject(), accessors, targets);
                }
            }
        }
        if (targets.isEmpty()) {
            return bin;
        }
        int used = (bin.length + 3) & ~3;
        List<float[]> blocks = new ArrayList<>();
        int extra = 0;
        for (int index : targets) {
            JsonObject accessor = accessors.get(index).getAsJsonObject();
            blocks.add(values(accessor, views, bin));
            extra += blocks.get(blocks.size() - 1).length * 4;
        }
        byte[] grown = Arrays.copyOf(bin, used + extra);
        ByteBuffer out = ByteBuffer.wrap(grown).order(ByteOrder.LITTLE_ENDIAN);
        int position = used;
        int block = 0;
        for (int index : targets) {
            float[] values = blocks.get(block++);
            JsonObject accessor = accessors.get(index).getAsJsonObject();
            JsonObject view = new JsonObject();
            view.addProperty("buffer", 0);
            view.addProperty("byteOffset", position);
            view.addProperty("byteLength", values.length * 4);
            for (float v : values) {
                out.putFloat(position, v);
                position += 4;
            }
            accessor.addProperty("bufferView", views.size());
            accessor.remove("byteOffset");
            accessor.addProperty("componentType", FLOAT);
            accessor.remove("normalized");
            accessor.remove("min");
            accessor.remove("max");
            views.add(view);
        }
        return grown;
    }

    private static void attributes(JsonObject attributes, JsonArray accessors, Set<Integer> targets) {
        for (String semantic : new String[]{"NORMAL", "TANGENT"}) {
            if (attributes.has(semantic)) {
                quantized(accessors, attributes.get(semantic).getAsInt(), targets);
            }
        }
    }

    private static void quantized(JsonArray accessors, int index, Set<Integer> targets) {
        JsonObject accessor = accessors.get(index).getAsJsonObject();
        if (accessor.get("componentType").getAsInt() != FLOAT && accessor.has("normalized") && accessor.get("normalized").getAsBoolean()) {
            targets.add(index);
        }
    }

    private static float[] values(JsonObject accessor, JsonArray views, byte[] bin) {
        JsonObject view = views.get(accessor.get("bufferView").getAsInt()).getAsJsonObject();
        int type = accessor.get("componentType").getAsInt();
        int size = type == BYTE || type == UNSIGNED_BYTE ? 1 : 2;
        int components = switch (accessor.get("type").getAsString()) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            default -> throw new IllegalArgumentException("normalized accessor " + accessor.get("type"));
        };
        int count = accessor.get("count").getAsInt();
        int stride = view.has("byteStride") ? view.get("byteStride").getAsInt() : size * components;
        int base = view.get("byteOffset").getAsInt() + (accessor.has("byteOffset") ? accessor.get("byteOffset").getAsInt() : 0);
        ByteBuffer in = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        float[] values = new float[count * components];
        for (int i = 0; i < count; i++) {
            for (int c = 0; c < components; c++) {
                int at = base + i * stride + c * size;
                values[i * components + c] = switch (type) {
                    case BYTE -> Math.max(in.get(at) / 127f, -1f);
                    case UNSIGNED_BYTE -> (in.get(at) & 0xff) / 255f;
                    case SHORT -> Math.max(in.getShort(at) / 32767f, -1f);
                    case UNSIGNED_SHORT -> (in.getShort(at) & 0xffff) / 65535f;
                    default -> throw new IllegalArgumentException("normalized componentType " + type);
                };
            }
        }
        return values;
    }

    private static void run(Job job, byte[] glb, byte[] bin) {
        try {
            job.decode(glb, bin);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonObject extension(JsonObject view) {
        JsonObject exts = view.getAsJsonObject("extensions");
        if (exts == null) {
            return null;
        }
        JsonObject ext = exts.getAsJsonObject(EXT);
        return ext != null ? ext : exts.getAsJsonObject(KHR);
    }

    private static void strip(JsonObject json, String key) {
        JsonArray list = json.getAsJsonArray(key);
        if (list == null) {
            return;
        }
        JsonArray kept = new JsonArray();
        for (JsonElement e : list) {
            String name = e.getAsString();
            if (!name.equals(EXT) && !name.equals(KHR)) {
                kept.add(e);
            }
        }
        if (kept.isEmpty()) {
            json.remove(key);
        } else {
            json.add(key, kept);
        }
    }

    private static byte[] write(byte[] json, byte[] bin) {
        int jsonPadded = (json.length + 3) & ~3;
        ByteBuffer out = ByteBuffer.allocate(12 + 8 + jsonPadded + 8 + bin.length).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(MAGIC).putInt(2).putInt(out.capacity());
        out.putInt(jsonPadded).putInt(CHUNK_JSON).put(json);
        for (int i = json.length; i < jsonPadded; i++) {
            out.put((byte) ' ');
        }
        out.putInt(bin.length).putInt(CHUNK_BIN).put(bin);
        return out.array();
    }

    private record Job(int srcOff, int srcLen, int dstOff, int count, int stride,
                       MeshoptDecoder.Mode mode, MeshoptDecoder.Filter filter) {
        static Job of(JsonObject ext, int dstOff, int length, int binOff, int binLen) throws IOException {
            if (ext.has("buffer") && ext.get("buffer").getAsInt() != 0) {
                throw new IOException("meshopt: compressed data outside the glb BIN chunk");
            }
            int off = ext.has("byteOffset") ? ext.get("byteOffset").getAsInt() : 0;
            int len = ext.get("byteLength").getAsInt();
            if (off < 0 || len < 0 || off + len > binLen) {
                throw new IOException("meshopt: compressed range outside the BIN chunk");
            }
            int count = ext.get("count").getAsInt();
            int stride = ext.get("byteStride").getAsInt();
            if ((long) count * stride != length) {
                throw new IOException("meshopt: count*byteStride != byteLength");
            }
            MeshoptDecoder.Mode mode = MeshoptDecoder.Mode.valueOf(ext.get("mode").getAsString());
            MeshoptDecoder.Filter filter = ext.has("filter")
                    ? MeshoptDecoder.Filter.valueOf(ext.get("filter").getAsString().toUpperCase(Locale.ROOT))
                    : MeshoptDecoder.Filter.NONE;
            return new Job(binOff + off, len, dstOff, count, stride, mode, filter);
        }

        void decode(byte[] glb, byte[] bin) throws IOException {
            MeshoptDecoder.decode(glb, srcOff, srcLen, bin, dstOff, count, stride, mode, filter);
        }
    }
}
