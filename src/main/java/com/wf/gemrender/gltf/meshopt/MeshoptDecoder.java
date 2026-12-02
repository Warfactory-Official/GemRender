package com.wf.gemrender.gltf.meshopt;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/** EXT/KHR_meshopt_compression stream decoder; output bit-identical to meshoptimizer's scalar decoder. */
public final class MeshoptDecoder {
    public enum Mode {ATTRIBUTES, TRIANGLES, INDICES}

    public enum Filter {NONE, OCTAHEDRAL, QUATERNION, EXPONENTIAL, COLOR}

    private static final VarHandle I16 = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle I32 = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final int[][] HEADER_BITS = {{0, 2, 4, 8}, {0, 1, 2, 4}, {1, 2, 4, 8}};

    private MeshoptDecoder() {
    }

    /** Writes {@code count * stride} bytes at {@code dst[dstOff]}. */
    public static void decode(byte[] src, int srcOff, int srcLen, byte[] dst, int dstOff,
                              int count, int stride, Mode mode, Filter filter) throws IOException {
        try {
            switch (mode) {
                case ATTRIBUTES -> {
                    vertices(src, srcOff, srcLen, dst, dstOff, count, stride);
                    filter(dst, dstOff, count, stride, filter);
                }
                case TRIANGLES -> triangles(src, srcOff, srcLen, dst, dstOff, count, stride);
                case INDICES -> sequence(src, srcOff, srcLen, dst, dstOff, count, stride);
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("meshopt: truncated or corrupt " + mode + " stream", e);
        }
    }

    private static int dezig(int v) {
        return (v >>> 1) ^ -(v & 1);
    }

    private static void vertices(byte[] s, int so, int sl, byte[] d, int dof, int count, int stride) throws IOException {
        int header = s[so] & 0xff;
        int version = header & 0x0f;
        if ((header & 0xf0) != 0xa0 || version > 1) {
            throw new IOException("meshopt: bad vertex stream header " + header);
        }
        if (stride <= 0 || stride > 256 || (stride & 3) != 0) {
            throw new IOException("meshopt: bad vertex stride " + stride);
        }
        int tailSize = version == 0 ? stride : stride + stride / 4;
        if (sl < 1 + Math.max(tailSize, version == 0 ? 32 : 24)) {
            throw new IOException("meshopt: vertex stream too short");
        }
        int tail = so + sl - tailSize;
        byte[] temp = Arrays.copyOfRange(s, tail, tail + stride);
        int channels = tail + stride;
        int maxBlock = Math.min((0x2000 / stride) & ~15, 0x100);
        byte[] deltas = new byte[maxBlock * stride];
        int[] headerBits = HEADER_BITS[0];
        int p = so + 1;

        for (int base = 0; base < count; base += maxBlock) {
            int n = Math.min(count - base, maxBlock);
            int groups = (n + 15) >> 4;
            int col = groups << 4;
            int headerBytes = (groups + 3) >> 2;
            int control = p;
            if (version != 0) {
                p += stride >> 2;
            }
            Arrays.fill(deltas, 0, col * stride, (byte) 0);

            for (int b = 0; b < stride; b++) {
                int cb = b * col;
                int cm = version == 0 ? 0 : (s[control + (b >> 2)] >>> ((b & 3) << 1)) & 3;
                if (cm == 2) {
                    continue;
                }
                if (cm == 3) {
                    System.arraycopy(s, p, deltas, cb, n);
                    p += n;
                    continue;
                }
                int hp = p;
                p += headerBytes;
                int[] bits = version == 0 ? headerBits : HEADER_BITS[cm + 1];
                for (int g = 0; g < groups; g++) {
                    int bitsPerDelta = bits[(s[hp + (g >> 2)] >>> ((g & 3) << 1)) & 3];
                    int o = cb + (g << 4);
                    switch (bitsPerDelta) {
                        case 0 -> {
                        }
                        case 1 -> {
                            int sb = p;
                            p += 2;
                            for (int m = 0; m < 16; m++) {
                                int v = (s[sb + (m >> 3)] >>> (m & 7)) & 1;
                                deltas[o + m] = (byte) (v == 1 ? s[p++] : 0);
                            }
                        }
                        case 2 -> {
                            int sb = p;
                            p += 4;
                            for (int m = 0; m < 16; m++) {
                                int v = (s[sb + (m >> 2)] >>> (6 - ((m & 3) << 1))) & 3;
                                deltas[o + m] = (byte) (v == 3 ? s[p++] : v);
                            }
                        }
                        case 4 -> {
                            int sb = p;
                            p += 8;
                            for (int m = 0; m < 16; m++) {
                                int v = (s[sb + (m >> 1)] >>> (4 - ((m & 1) << 2))) & 15;
                                deltas[o + m] = (byte) (v == 15 ? s[p++] : v);
                            }
                        }
                        default -> {
                            System.arraycopy(s, p, deltas, o, 16);
                            p += 16;
                        }
                    }
                }
            }

            for (int bg = 0; bg < stride; bg += 4) {
                int mode = version == 0 ? 0 : s[channels + (bg >> 2)] & 3;
                int rot = version == 0 ? 0 : (s[channels + (bg >> 2)] & 0xff) >>> 4;
                int out = dof + base * stride + bg;
                switch (mode) {
                    case 0 -> {
                        for (int k = 0; k < 4; k++) {
                            int cb = (bg + k) * col;
                            int prev = temp[bg + k] & 0xff;
                            int o = out + k;
                            for (int e = 0; e < n; e++, o += stride) {
                                prev = (prev + dezig(deltas[cb + e] & 0xff)) & 0xff;
                                d[o] = (byte) prev;
                            }
                            temp[bg + k] = (byte) prev;
                        }
                    }
                    case 1 -> {
                        for (int k = 0; k < 4; k += 2) {
                            int lo = (bg + k) * col;
                            int hi = lo + col;
                            int prev = (temp[bg + k] & 0xff) | (temp[bg + k + 1] & 0xff) << 8;
                            int o = out + k;
                            for (int e = 0; e < n; e++, o += stride) {
                                prev = (prev + dezig((deltas[lo + e] & 0xff) | (deltas[hi + e] & 0xff) << 8)) & 0xffff;
                                I16.set(d, o, (short) prev);
                            }
                            temp[bg + k] = (byte) prev;
                            temp[bg + k + 1] = (byte) (prev >>> 8);
                        }
                    }
                    case 2 -> {
                        int c0 = bg * col;
                        int c1 = c0 + col;
                        int c2 = c1 + col;
                        int c3 = c2 + col;
                        int prev = (int) I32.get(temp, bg);
                        int o = out;
                        for (int e = 0; e < n; e++, o += stride) {
                            int delta = (deltas[c0 + e] & 0xff) | (deltas[c1 + e] & 0xff) << 8
                                    | (deltas[c2 + e] & 0xff) << 16 | (deltas[c3 + e] & 0xff) << 24;
                            prev ^= Integer.rotateRight(delta, rot);
                            I32.set(d, o, prev);
                        }
                        I32.set(temp, bg, prev);
                    }
                    default -> throw new IOException("meshopt: bad channel mode " + mode);
                }
            }
        }

        if (p != so + sl - Math.max(tailSize, version == 0 ? 32 : 24)) {
            throw new IOException("meshopt: vertex stream length mismatch");
        }
    }

    private static void triangles(byte[] s, int so, int sl, byte[] d, int dof, int count, int stride) throws IOException {
        if ((s[so] & 0xff) != 0xe1 || count % 3 != 0 || (stride != 2 && stride != 4)) {
            throw new IOException("meshopt: bad index stream");
        }
        int tris = count / 3;
        int code = so + 1;
        int data = code + tris;
        int aux = so + sl - 16;
        if (data > aux) {
            throw new IOException("meshopt: index stream too short");
        }
        int next = 0;
        int last = 0;
        int[] edge = new int[32];
        int[] vert = new int[16];
        int eo = 0;
        int vo = 0;
        int out = dof;
        boolean wide = stride == 4;

        for (int t = 0; t < tris; t++) {
            int c = s[code++] & 0xff;
            int b0 = c >>> 4;
            int b1 = c & 15;
            int a;
            int b;
            int v;
            if (b0 < 15) {
                a = edge[(eo - 1 - (b0 << 1)) & 31];
                b = edge[(eo - 2 - (b0 << 1)) & 31];
                if (b1 == 0) {
                    v = next++;
                    vert[vo++ & 15] = v;
                } else if (b1 < 13) {
                    v = vert[(vo - 1 - b1) & 15];
                } else if (b1 == 13) {
                    v = --last;
                    vert[vo++ & 15] = v;
                } else if (b1 == 14) {
                    v = ++last;
                    vert[vo++ & 15] = v;
                } else {
                    int n = 0;
                    for (int sh = 0; ; sh += 7) {
                        int x = s[data++] & 0xff;
                        n |= (x & 0x7f) << sh;
                        if (x < 0x80) {
                            break;
                        }
                    }
                    last += dezig(n);
                    v = last;
                    vert[vo++ & 15] = v;
                }
                edge[eo++ & 31] = b;
                edge[eo++ & 31] = v;
                edge[eo++ & 31] = v;
                edge[eo++ & 31] = a;
            } else {
                if (b1 < 14) {
                    int e = s[aux + b1] & 0xff;
                    int z = e >>> 4;
                    int w = e & 15;
                    a = next++;
                    b = z == 0 ? next++ : vert[(vo - z) & 15];
                    v = w == 0 ? next++ : vert[(vo - w) & 15];
                    vert[vo++ & 15] = a;
                    if (z == 0) {
                        vert[vo++ & 15] = b;
                    }
                    if (w == 0) {
                        vert[vo++ & 15] = v;
                    }
                } else {
                    int e = s[data++] & 0xff;
                    if (e == 0) {
                        next = 0;
                    }
                    int z = e >>> 4;
                    int w = e & 15;
                    if (b1 == 14) {
                        a = next++;
                    } else {
                        int n = 0;
                        for (int sh = 0; ; sh += 7) {
                            int x = s[data++] & 0xff;
                            n |= (x & 0x7f) << sh;
                            if (x < 0x80) {
                                break;
                            }
                        }
                        last += dezig(n);
                        a = last;
                    }
                    if (z == 0) {
                        b = next++;
                    } else if (z == 15) {
                        int n = 0;
                        for (int sh = 0; ; sh += 7) {
                            int x = s[data++] & 0xff;
                            n |= (x & 0x7f) << sh;
                            if (x < 0x80) {
                                break;
                            }
                        }
                        last += dezig(n);
                        b = last;
                    } else {
                        b = vert[(vo - z) & 15];
                    }
                    if (w == 0) {
                        v = next++;
                    } else if (w == 15) {
                        int n = 0;
                        for (int sh = 0; ; sh += 7) {
                            int x = s[data++] & 0xff;
                            n |= (x & 0x7f) << sh;
                            if (x < 0x80) {
                                break;
                            }
                        }
                        last += dezig(n);
                        v = last;
                    } else {
                        v = vert[(vo - w) & 15];
                    }
                    vert[vo++ & 15] = a;
                    if (z == 0 || z == 15) {
                        vert[vo++ & 15] = b;
                    }
                    if (w == 0 || w == 15) {
                        vert[vo++ & 15] = v;
                    }
                }
                edge[eo++ & 31] = a;
                edge[eo++ & 31] = b;
                edge[eo++ & 31] = b;
                edge[eo++ & 31] = v;
                edge[eo++ & 31] = v;
                edge[eo++ & 31] = a;
            }
            if (wide) {
                I32.set(d, out, a);
                I32.set(d, out + 4, b);
                I32.set(d, out + 8, v);
                out += 12;
            } else {
                I16.set(d, out, (short) a);
                I16.set(d, out + 2, (short) b);
                I16.set(d, out + 4, (short) v);
                out += 6;
            }
        }
    }

    private static void sequence(byte[] s, int so, int sl, byte[] d, int dof, int count, int stride) throws IOException {
        if ((s[so] & 0xff) != 0xd1 || (stride != 2 && stride != 4)) {
            throw new IOException("meshopt: bad index sequence stream");
        }
        int p = so + 1;
        int l0 = 0;
        int l1 = 0;
        for (int i = 0; i < count; i++) {
            int n = 0;
            for (int sh = 0; ; sh += 7) {
                int x = s[p++] & 0xff;
                n |= (x & 0x7f) << sh;
                if (x < 0x80) {
                    break;
                }
            }
            int delta = dezig(n >>> 1);
            int v;
            if ((n & 1) == 0) {
                l0 += delta;
                v = l0;
            } else {
                l1 += delta;
                v = l1;
            }
            if (stride == 4) {
                I32.set(d, dof + i * 4, v);
            } else {
                I16.set(d, dof + i * 2, (short) v);
            }
        }
    }

    private static void filter(byte[] d, int off, int count, int stride, Filter f) throws IOException {
        switch (f) {
            case NONE -> {
            }
            case OCTAHEDRAL -> {
                if (stride == 4) {
                    octahedral8(d, off, count);
                } else if (stride == 8) {
                    octahedral16(d, off, count);
                } else {
                    throw new IOException("meshopt: OCTAHEDRAL needs stride 4 or 8");
                }
            }
            case QUATERNION -> {
                if (stride != 8) {
                    throw new IOException("meshopt: QUATERNION needs stride 8");
                }
                quaternion(d, off, count);
            }
            case EXPONENTIAL -> {
                if ((stride & 3) != 0) {
                    throw new IOException("meshopt: EXPONENTIAL needs stride multiple of 4");
                }
                exponential(d, off, count * (stride >> 2));
            }
            case COLOR -> {
                if (stride == 4) {
                    color8(d, off, count);
                } else if (stride == 8) {
                    color16(d, off, count);
                } else {
                    throw new IOException("meshopt: COLOR needs stride 4 or 8");
                }
            }
        }
    }

    private static int round(float v) {
        return (int) (v + (v >= 0f ? 0.5f : -0.5f));
    }

    private static void octahedral8(byte[] d, int off, int count) {
        for (int i = 0, o = off; i < count; i++, o += 4) {
            float x = d[o];
            float y = d[o + 1];
            float z = d[o + 2] - Math.abs(x) - Math.abs(y);
            float t = z >= 0f ? 0f : z;
            x += x >= 0f ? t : -t;
            y += y >= 0f ? t : -t;
            float s = 127f / (float) Math.sqrt(x * x + y * y + z * z);
            d[o] = (byte) round(x * s);
            d[o + 1] = (byte) round(y * s);
            d[o + 2] = (byte) round(z * s);
        }
    }

    private static void octahedral16(byte[] d, int off, int count) {
        for (int i = 0, o = off; i < count; i++, o += 8) {
            float x = (short) I16.get(d, o);
            float y = (short) I16.get(d, o + 2);
            float z = (short) I16.get(d, o + 4) - Math.abs(x) - Math.abs(y);
            float t = z >= 0f ? 0f : z;
            x += x >= 0f ? t : -t;
            y += y >= 0f ? t : -t;
            float s = 32767f / (float) Math.sqrt(x * x + y * y + z * z);
            I16.set(d, o, (short) round(x * s));
            I16.set(d, o + 2, (short) round(y * s));
            I16.set(d, o + 4, (short) round(z * s));
        }
    }

    private static void quaternion(byte[] d, int off, int count) {
        final float scale = 32767f / (float) Math.sqrt(2f);
        for (int i = 0, o = off; i < count; i++, o += 8) {
            int w16 = (short) I16.get(d, o + 6);
            float s = w16 | 3;
            float x = (short) I16.get(d, o);
            float y = (short) I16.get(d, o + 2);
            float z = (short) I16.get(d, o + 4);
            float ww = s * s * 2f - x * x - y * y - z * z;
            float w = (float) Math.sqrt(ww >= 0f ? ww : 0f);
            float ss = scale / s;
            int xf = round(x * ss);
            int yf = round(y * ss);
            int zf = round(z * ss);
            int wf = (int) (w * ss + 0.5f);
            int qc = w16 & 3;
            I16.set(d, o + (((qc + 1) & 3) << 1), (short) xf);
            I16.set(d, o + (((qc + 2) & 3) << 1), (short) yf);
            I16.set(d, o + (((qc + 3) & 3) << 1), (short) zf);
            I16.set(d, o + (qc << 1), (short) wf);
        }
    }

    private static void exponential(byte[] d, int off, int words) {
        for (int i = 0, o = off; i < words; i++, o += 4) {
            int v = (int) I32.get(d, o);
            int m = (v << 8) >> 8;
            int e = v >> 24;
            I32.set(d, o, Float.floatToRawIntBits(Float.intBitsToFloat((e + 127) << 23) * (float) m));
        }
    }

    private static int smear(int a) {
        a |= a >> 1;
        a |= a >> 2;
        a |= a >> 4;
        return a | a >> 8;
    }

    private static void color8(byte[] d, int off, int count) {
        for (int i = 0, o = off; i < count; i++, o += 4) {
            int alpha = d[o + 3] & 0xff;
            int as = smear(alpha);
            int y = d[o] & 0xff;
            int co = d[o + 1];
            int cg = d[o + 2];
            int a = ((alpha << 1) & as) | (alpha & 1);
            float ss = 255f / as;
            d[o] = (byte) (int) ((y + co - cg) * ss + 0.5f);
            d[o + 1] = (byte) (int) ((y + cg) * ss + 0.5f);
            d[o + 2] = (byte) (int) ((y - co - cg) * ss + 0.5f);
            d[o + 3] = (byte) (int) (a * ss + 0.5f);
        }
    }

    private static void color16(byte[] d, int off, int count) {
        for (int i = 0, o = off; i < count; i++, o += 8) {
            int alpha = (short) I16.get(d, o + 6) & 0xffff;
            int as = smear(alpha);
            int y = (short) I16.get(d, o) & 0xffff;
            int co = (short) I16.get(d, o + 2);
            int cg = (short) I16.get(d, o + 4);
            int a = ((alpha << 1) & as) | (alpha & 1);
            float ss = 65535f / as;
            I16.set(d, o, (short) (int) ((y + co - cg) * ss + 0.5f));
            I16.set(d, o + 2, (short) (int) ((y + cg) * ss + 0.5f));
            I16.set(d, o + 4, (short) (int) ((y - co - cg) * ss + 0.5f));
            I16.set(d, o + 6, (short) (int) (a * ss + 0.5f));
        }
    }
}
