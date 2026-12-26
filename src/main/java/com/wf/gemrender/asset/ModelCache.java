package com.wf.gemrender.asset;

import com.wf.gemrender.Hardware;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.RenderThread;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

/**
 * Loads each asset once, off the render thread, and hands out {@link Handle}s that stay valid across
 * resource reloads.
 *
 * <h2>Loading is a request, not a call</h2>
 *
 * <p>{@link Handle#get()} never blocks. It returns the asset if it is loaded and otherwise starts
 * loading it and returns {@code null}, so the frame that first asks for a model draws without it and
 * a later one draws with it. That is the only shape that works here: importing the radar model takes
 * about 300 ms, and the alternative is a render thread stalled for a third of a second at whatever
 * moment a player first looks at something.
 *
 * <p>So a caller must handle {@code null} -- but every caller already had to, because an asset can be
 * missing or broken. Nothing new is being asked of them; the answer "not yet" simply joins "not ever".
 *
 * <p>Nothing here touches the GPU. An import parses, bakes its material maps, stitches an atlas and
 * builds meshes, all of which is arithmetic; the two places it does reach for a GL object --
 * registering a texture, uploading a compressed atlas -- already route themselves through
 * {@code RenderSystem.recordRenderCall}, and the vertex upload is separate and happens on the first
 * draw. See {@code ResidentModels}.
 *
 * <p>{@link Handle#get()} answers only once the import's queued render calls have run: a fence queued
 * on {@link #rendered}'s queue behind them. Without it a model is drawn before its atlas is registered
 * (missing texture), and 26.1's GUI item atlas keeps that picture until the slot is redrawn.
 *
 * <h2>Reloading</h2>
 *
 * <p>A reload is a generation bump: every handle is disposed, the counter moves, and what something had
 * asked for is loaded again: drawn within the last {@link #RECENT_FRAMES} frames first, the rest on the
 * passive lane. A handle nothing asked for stays unloaded. Handles are stable across it, so a mod holds
 * one in a {@code static final} and never learns that the model behind it was replaced.
 *
 * <p>{@link #quiesce()} exists for the state a reload has to reset that is not owned by any one cache
 * -- the morph buffer, the glTF buffer cache. Resetting those while an import is still running would
 * append the old generation's data to the new generation's buffer, so a reload stops accepting
 * requests and waits for the imports in flight before it touches them.
 */
public final class ModelCache<T> {
    private static final int RECENT_FRAMES = 600;
    private static volatile int frame;
    private static final CompletableFuture<Void> COMPLETED = CompletableFuture.completedFuture(null);
    private final String name;
    private final Loader<T> loader;
    private final Disposer<T> disposer;
    private final Executor executor;
    private final Executor fence;
    private final Map<ResourceLocation, Handle<T>> handles = new ConcurrentHashMap<>();
    /**
     * Guards {@link #inFlight} and {@link #quiesced} together, and is what {@link #awaitIdle} waits on.
     */
    private final Object idle = new Object();
    private volatile int generation;
    private int inFlight;
    private boolean quiesced;

    public ModelCache(String name, Loader<T> loader, Disposer<T> disposer) {
        this(name, loader, disposer, Pool.LOADERS);
    }

    /**
     * As above, on a caller's executor.
     *
     * <p>{@code Runnable::run} makes every load synchronous and every {@link Handle#get()} immediate,
     * which is what a test wants and what production must not have.
     */
    public ModelCache(String name, Loader<T> loader, Disposer<T> disposer, Executor executor) {
        this(name, loader, disposer, executor, Runnable::run);
    }

    private ModelCache(String name, Loader<T> loader, Disposer<T> disposer, Executor executor,
                       Executor fence) {
        this.name = name;
        this.loader = loader;
        this.disposer = disposer;
        this.executor = executor;
        this.fence = fence;
    }

    /**
     * Production form: loads on the pool, visible behind the import's render-thread calls.
     */
    public static <T> ModelCache<T> rendered(String name, Loader<T> loader, Disposer<T> disposer) {
        return rendered(name, loader, disposer, Pool.LOADERS);
    }

    public static <T> ModelCache<T> rendered(String name, Loader<T> loader, Disposer<T> disposer, Executor executor) {
        return new ModelCache<>(name, loader, disposer, executor, RenderThread::later);
    }

    /** Loader pool, passive lane, one task at a time. */
    @ApiStatus.Internal
    public static Executor background() {
        return Pool.BACKGROUND;
    }

    /** Render thread, once per frame. */
    @ApiStatus.Internal
    public static void nextFrame() {
        frame++;
    }

    public Handle<T> handle(ResourceLocation id) {
        return handles.computeIfAbsent(id, key -> new Handle<>(this, key));
    }

    /**
     * The asset if it is loaded; otherwise {@code null}, having asked for it.
     */
    @Nullable
    public T get(ResourceLocation id) {
        return handle(id).get();
    }

    /**
     * The asset, waiting for the import if one is running. Never from a loader thread.
     */
    @Nullable
    public T getBlocking(ResourceLocation id) {
        return handle(id).getBlocking();
    }

    /**
     * Disposes every loaded asset, moves the generation on, and re-imports everything asked for.
     *
     * <p>Disposal is synchronous and complete before any import of the new generation starts, because
     * disposal frees GL objects and the caller is the render thread; the imports themselves run on the
     * pool. The returned future completes, with the new generation, once they all have.
     */
    public CompletableFuture<Integer> reload() {
        quiesce();

        List<CompletableFuture<?>> loads;
        int disposed = 0;
        int generation;

        synchronized (this) {
            List<Handle<T>> wanted = handles.values()
                    .stream()
                    .filter(handle -> handle.asked)
                    .toList();

            for (Handle<T> handle : handles.values()) {
                if (handle.dispose()) {
                    disposed++;
                }
            }

            generation = ++this.generation;
            resume();

            loads = new ArrayList<>(wanted.size());
            for (Handle<T> handle : wanted) {
                loads.add(handle.request(frame - handle.lastAsked <= RECENT_FRAMES));
            }
        }

        int freed = disposed;
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> {
                    int failed = failedCount();
                    GemRender.LOGGER.info("{} generation {}: disposed {}, reloaded {}{}",
                            name, generation, freed, loadedCount(),
                            failed == 0 ? "" : ", " + failed + " failed");
                    return generation;
                });
    }

    /**
     * Stops accepting load requests, drops the queued ones and waits for those already running.
     *
     * <p>The window a reload needs in order to reset state that imports write into. Requests made while
     * quiesced are dropped rather than queued -- the reload about to happen will ask for all of them
     * again anyway -- so {@link Handle#get()} answers {@code null} for the moment it lasts.
     *
     * <p>Cleared by {@link #reload()} once the new generation has started. A caller that quiesces and
     * then does not reload has stopped the cache for good, which is why this is not public policy: it
     * is the first half of a reload, not a pause button.
     */
    public void quiesce() {
        synchronized (idle) {
            quiesced = true;
        }
        handles.values()
                .forEach(Handle::abandon);
        synchronized (idle) {
            waitForIdle();
        }
    }

    /**
     * Waits for every import in flight, without stopping new ones.
     */
    public void awaitIdle() {
        synchronized (idle) {
            waitForIdle();
        }
    }

    private void waitForIdle() {
        boolean interrupted = false;
        while (inFlight > 0) {
            try {
                idle.wait();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread()
                    .interrupt();
        }
    }

    private void resume() {
        synchronized (idle) {
            quiesced = false;
        }
    }

    /**
     * Claims a slot for one import, or refuses because the cache is quiesced.
     *
     * <p>The check and the count move together under one monitor, which is what makes {@link #quiesce}
     * airtight: a request that reads "not quiesced" has already been counted by the time the reload can
     * observe the count, so it cannot slip in behind {@link #waitForIdle} and publish into the
     * generation that follows.
     */
    private boolean beginLoad() {
        synchronized (idle) {
            if (quiesced) {
                return false;
            }
            inFlight++;
            return true;
        }
    }

    private void endLoad() {
        synchronized (idle) {
            if (--inFlight == 0) {
                idle.notifyAll();
            }
        }
    }

    public int generation() {
        return generation;
    }

    public int loadedCount() {
        int count = 0;
        for (Handle<T> handle : handles.values()) {
            if (handle.isLoaded()) {
                count++;
            }
        }
        return count;
    }

    public int failedCount() {
        int count = 0;
        for (Handle<T> handle : handles.values()) {
            if (handle.hasFailed()) {
                count++;
            }
        }
        return count;
    }

    /**
     * How many imports are queued or running.
     */
    public int loadingCount() {
        synchronized (idle) {
            return inFlight;
        }
    }

    public Collection<ResourceLocation> wanted() {
        return List.copyOf(handles.keySet());
    }

    @FunctionalInterface
    public interface Loader<T> {
        T load(ResourceLocation id) throws Exception;
    }

    @FunctionalInterface
    public interface Disposer<T> {
        void dispose(ResourceLocation id, T value);
    }

    /**
     * The shared loader pool, created on the first import and never on a launch that has none.
     */
    private static final class Pool {
        static final LoadQueue LOADERS = new LoadQueue("GemRender model loader",
                Hardware.HERE.workers("gemrender.modelLoaders", 1.0,
                        Hardware.HERE.pick("gemrender.modelLoadersMax", Hardware.HERE.heap(), 4, 12, 64)),
                LoadPace.HERE);
        static final Executor BACKGROUND = LOADERS.serial();
    }

    public static final class Handle<T> {
        private final ModelCache<T> cache;
        private final ResourceLocation id;

        private volatile int loadedGeneration = -1;
        private volatile int visibleGeneration = -1;
        @Nullable
        private volatile T value;
        private volatile boolean failed;

        private int pendingGeneration = -1;
        @Nullable
        private CompletableFuture<Void> pending;
        /** Null once started, or on an executor without lanes. */
        @Nullable
        private LoadQueue.Task queued;
        private boolean queuedPassive;
        private volatile boolean asked;
        private volatile int lastAsked;

        private Handle(ModelCache<T> cache, ResourceLocation id) {
            this.cache = cache;
            this.id = id;
        }

        public ResourceLocation id() {
            return id;
        }

        /**
         * The asset if it is loaded; otherwise {@code null}, having started loading it.
         *
         * <p>Asking again next frame is the whole protocol. The import is started once and a second
         * caller joins the first rather than starting another, so a screen full of the same model asks
         * for one import and a broken asset is parsed once and not once a frame.
         */
        @Nullable
        public T get() {
            int now = frame;
            if (lastAsked != now) {
                lastAsked = now;
            }
            if (visibleGeneration == cache.generation) {
                return value;
            }

            request(true);

            // Re-read rather than returning null outright: on a synchronous executor the import has
            // already finished by now, and a caller that could have had the asset should have it.
            // Under the monitor: publish writes loadedGeneration before the fence writes visibleGeneration.
            synchronized (this) {
                return visibleGeneration == cache.generation ? value : null;
            }
        }

        /**
         * The asset, waiting for the import if one is running.
         *
         * <p>For a caller that genuinely cannot proceed without it -- a test, a command reporting state.
         * Never call it from a loader thread, and never from the render thread in a frame: that is the
         * stall this class exists to remove.
         */
        @Nullable
        public T getBlocking() {
            lastAsked = frame;
            request(true).join();
            return loadedGeneration == cache.generation ? value : null;
        }

        /**
         * Loads it when nothing on screen is waiting, for a model likely to be drawn soon. A {@link #get()}
         * meanwhile moves it to the front.
         */
        public void prefetch() {
            request(false);
        }

        /**
         * The import for the current generation: the one already running, or one started here.
         */
        private CompletableFuture<Void> request(boolean urgent) {
            int generation = cache.generation;
            if (loadedGeneration == generation) {
                return COMPLETED;
            }

            synchronized (this) {
                if (loadedGeneration == generation) {
                    return COMPLETED;
                }

                CompletableFuture<Void> running = pending;
                if (running != null && pendingGeneration == generation) {
                    if (urgent && queuedPassive && queued != null) {
                        queuedPassive = false;
                        ((LoadQueue) cache.executor).promote(queued);
                    }
                    return running;
                }

                asked = true;

                if (!cache.beginLoad()) {
                    return COMPLETED;
                }

                pendingGeneration = generation;
                CompletableFuture<Void> started = new CompletableFuture<>();
                pending = started;
                queuedPassive = !urgent;
                Runnable work = () -> {
                    started(started);
                    try {
                        load(generation);
                    } finally {
                        cache.endLoad();
                        started.complete(null);
                    }
                };
                if (cache.executor instanceof LoadQueue lanes) {
                    queued = lanes.submit(work, urgent);
                } else {
                    cache.executor.execute(work);
                }
                return started;
            }
        }

        private synchronized void started(CompletableFuture<Void> load) {
            if (pending == load) {
                queued = null;
            }
        }

        /** Drops the import if no thread has taken it yet. */
        private synchronized void abandon() {
            if (queued == null || !((LoadQueue) cache.executor).cancel(queued)) {
                return;
            }
            CompletableFuture<Void> dropped = pending;
            queued = null;
            pending = null;
            pendingGeneration = -1;
            cache.endLoad();
            dropped.complete(null);
        }

        private void load(int generation) {
            T loaded = null;
            boolean broke = false;

            try {
                loaded = cache.loader.load(id);
            } catch (Exception | LinkageError e) {
                GemRender.LOGGER.error("Could not load {}; it will not render until the next resource "
                        + "reload", id, e);
                broke = true;
            }

            publish(generation, loaded, broke);
        }

        private synchronized void publish(int generation, @Nullable T loaded, boolean broke) {
            if (cache.generation != generation) {
                // Unreachable: a reload quiesces, and a quiesced cache starts no import. Left in place
                // because the alternative to noticing is publishing into a generation nothing will ever
                // dispose. The value is dropped rather than disposed -- disposal frees GL objects and
                // this is a loader thread, where that is an assertion failure, not a leak.
                GemRender.LOGGER.error("Dropping {} imported for generation {}, now {}", id, generation,
                        cache.generation);
                return;
            }

            value = loaded;
            failed = broke;
            loadedGeneration = generation;
            cache.fence.execute(() -> reveal(generation));
        }

        private synchronized void reveal(int generation) {
            if (loadedGeneration == generation) {
                visibleGeneration = generation;
            }
        }

        public boolean isLoaded() {
            return loadedGeneration == cache.generation && value != null;
        }

        /**
         * Whether an import is running for this handle right now.
         */
        public synchronized boolean isLoading() {
            return loadedGeneration != cache.generation && pendingGeneration == cache.generation;
        }

        public boolean hasFailed() {
            return loadedGeneration == cache.generation && failed;
        }

        private synchronized boolean dispose() {
            T disposing = value;
            value = null;
            failed = false;
            loadedGeneration = -1;
            visibleGeneration = -1;
            pendingGeneration = -1;
            pending = null;

            if (disposing == null) {
                return false;
            }
            cache.disposer.dispose(id, disposing);
            return true;
        }
    }
}
