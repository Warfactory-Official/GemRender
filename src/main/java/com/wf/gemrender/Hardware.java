package com.wf.gemrender;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Properties;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;

/**
 * This machine: sizes, tiers, measured speeds, live throttle. Copies in wflib, GemRender, Boxy differ in the package
 * line only ({@code WF-Ballistics/devtools/sync-hardware.sh}); all copies share the two files and one lock. Java 17,
 * no Minecraft types.
 *
 * <p>{@code config/wf-hardware.properties}: thresholds + overrides, player-edited, read at class load.
 * {@code config/wf-hardware-measured.properties}: speeds, dropped when the machine changes.
 */
public final class Hardware {

    public enum Tier {
        LOW, MID, HIGH;

        static Tier of(long value, long mid, long high) {
            return value >= high ? HIGH : value >= mid ? MID : LOW;
        }
    }

    public record Specs(int threads, long ramMb, long heapMb) {
        static Specs read() {
            long ram = ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os
                    ? os.getTotalMemorySize() >> 20 : 0;
            Runtime rt = Runtime.getRuntime();
            return new Specs(rt.availableProcessors(), ram, rt.maxMemory() >> 20);
        }

        String id() {
            return System.getProperty("os.name") + "/" + threads + "/" + ramMb / 1024;
        }
    }

    private static final Object LOCK = "com.wf.hardware".intern();
    private static final long SETTLE_UNITS = 500;
    private static final long SAMPLE_UNITS = 1000;
    private static final long SAMPLE_NANOS = 250_000_000L;
    private static final int NVX_DEDICATED_KB = 0x9047;
    private static final int ATI_TEXTURE_FREE_KB = 0x87FC;

    /** Relative path: game and server run with cwd = game directory. */
    public static final Hardware HERE = new Hardware(Specs.read(), Path.of("config"));

    public final Specs specs;
    private final Path settingsFile;
    private final Path measuredFile;
    private final Properties settings;
    private final Map<String, Sample> samples = new HashMap<>();
    private volatile Map<String, Double> speeds;

    private static final class Sample {
        long units;
        long nanos;
    }

    /** {@code config} missing => defaults, nothing written. */
    Hardware(Specs specs, Path config) {
        this.specs = specs;
        this.settingsFile = config.resolve("wf-hardware.properties");
        this.measuredFile = config.resolve("wf-hardware-measured.properties");
        synchronized (LOCK) {
            this.settings = load(settingsFile);
            this.speeds = loadSpeeds();
        }
    }

    public Tier cpu() {
        return Tier.of(specs.threads, setting("tier.cpu.mid", 8), setting("tier.cpu.high", 16));
    }

    public Tier heap() {
        return Tier.of(specs.heapMb, setting("tier.heap.mid", 3896), setting("tier.heap.high", 7900));
    }

    /** Render thread, live GL context. Unknown driver => MID. */
    public Tier gpu() {
        long mb = gpuMb();
        return mb < 0 ? Tier.MID : Tier.of(mb, setting("tier.gpu.mid", 5000), setting("tier.gpu.high", 9000));
    }

    /** Render thread. AMD's Windows driver reports free, not total. -1 = unknown. */
    public static long gpuMb() {
        var caps = GL.getCapabilities();
        if (caps.GL_NVX_gpu_memory_info) {
            return GL11C.glGetInteger(NVX_DEDICATED_KB) >> 10;
        }
        if (caps.GL_ATI_meminfo) {
            int[] kb = new int[4];
            GL11C.glGetIntegerv(ATI_TEXTURE_FREE_KB, kb);
            return kb[0] >> 10;
        }
        return -1;
    }

    /** Value for {@code tier}; {@code key} in the settings file wins. */
    public int pick(String key, Tier tier, int low, int mid, int high) {
        return setting(key, tier == Tier.LOW ? low : tier == Tier.MID ? mid : high);
    }

    /** Pool size: {@code share} of the threads, two left for the game, 1..{@code cap}; {@code key} in the file wins. */
    public int workers(String key, double share, int cap) {
        int free = Math.min((int) (specs.threads * share), specs.threads - 2);
        return Math.max(1, setting(key, Math.max(1, Math.min(cap, free))));
    }

    private int setting(String key, int fallback) {
        String text = settings.getProperty(key);
        if (text != null) {
            return Integer.parseInt(text.trim());
        }
        synchronized (LOCK) {
            settings.setProperty(key, Integer.toString(fallback));
            append(key, fallback);
        }
        return fallback;
    }

    /** Commented => a changed default still reaches players who never edited the line. */
    private void append(String key, int fallback) {
        if (!Files.isDirectory(settingsFile.getParent())) {
            return;
        }
        String line = "#" + key + "=";
        try {
            String text = Files.exists(settingsFile) ? Files.readString(settingsFile)
                    : "# Warfactory hardware tuning. Remove the # to set a value; restart the game.\n";
            StringBuilder kept = new StringBuilder();
            text.lines().filter(l -> !l.startsWith(line)).forEach(l -> kept.append(l).append('\n'));
            Files.writeString(settingsFile, kept.append(line).append(fallback).append('\n'));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Any thread, around real work. Ignored once {@code work} is known; first {@link #SETTLE_UNITS} = JIT warm-up. */
    public void record(String work, long units, long nanos) {
        if (speeds.containsKey(work)) {
            return;
        }
        synchronized (LOCK) {
            Sample s = samples.computeIfAbsent(work, k -> new Sample());
            s.units += units;
            if (s.units <= SETTLE_UNITS) {
                return;
            }
            s.nanos += nanos;
            long timed = s.units - SETTLE_UNITS;
            if (timed < SAMPLE_UNITS || s.nanos < SAMPLE_NANOS || speeds.containsKey(work)) {
                return;
            }
            Map<String, Double> known = loadSpeeds();
            known.put(work, timed * 1e9 / s.nanos);
            samples.remove(work);
            speeds = known;
            save(known);
        }
    }

    /** Units per second on one thread; empty until measured, normally from an earlier session. */
    public OptionalDouble speed(String work) {
        Double v = speeds.get(work);
        return v == null ? OptionalDouble.empty() : OptionalDouble.of(v);
    }

    private Map<String, Double> loadSpeeds() {
        Properties p = load(measuredFile);
        Map<String, Double> out = new HashMap<>();
        if (specs.id().equals(p.getProperty("machine"))) {
            for (String key : p.stringPropertyNames()) {
                if (!key.equals("machine")) {
                    out.put(key, Double.parseDouble(p.getProperty(key)));
                }
            }
        }
        return out;
    }

    private void save(Map<String, Double> known) {
        if (!Files.isDirectory(measuredFile.getParent())) {
            return;
        }
        Properties p = new Properties();
        p.setProperty("machine", specs.id());
        known.forEach((k, v) -> p.setProperty(k, Double.toString(v)));
        try (Writer w = Files.newBufferedWriter(measuredFile, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            p.store(w, "units per second on one thread; delete to measure again");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Properties load(Path file) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                p.load(r);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return p;
    }

    /**
     * Background share from frame (or tick) times: window p95 over budget => 3/4, under => +1/8, floor 1/4. Fed by one
     * thread, read by any.
     */
    public static final class Pace {
        private static final int WINDOW = 120;
        private static final long PAUSE_NANOS = 1_000_000_000L;
        private static final double FLOOR = 0.25;

        private final long[] times = new long[WINDOW];
        private int count;
        private long last;
        private volatile double share = 1.0;

        /** Gap over a second = pause or loading screen: window restarts. */
        public void frame(long now, long budgetNanos) {
            long took = now - last;
            last = now;
            if (took > PAUSE_NANOS) {
                count = 0;
                return;
            }
            times[count++] = took;
            if (count < WINDOW) {
                return;
            }
            count = 0;
            Arrays.sort(times);
            boolean late = times[WINDOW * 95 / 100] > budgetNanos;
            share = late ? Math.max(FLOOR, share * 0.75) : Math.min(1.0, share + 0.125);
        }

        public int limit(int max) {
            return Math.max(1, (int) Math.round(max * share));
        }
    }
}
