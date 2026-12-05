package dev.haruhikage.spring;

import dev.haruhikage.core.WindowOptions;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Test shell that records every call into a shared timeline and lets tests drive the
 * core's lifecycle events: the exit sequence (initiated by a user window close or a
 * terminate request) runs the registered hooks exactly once and then stops the loop, like
 * the real core does.
 */
final class FakeDesktopShell implements DesktopShell {

    final List<String> timeline;
    final List<String> loads = new CopyOnWriteArrayList<>();
    private final List<Runnable> exitHooks = new CopyOnWriteArrayList<>();
    private final AtomicBoolean exitSequenceStarted = new AtomicBoolean();
    private final AtomicInteger exitHookExecutions = new AtomicInteger();
    private final CountDownLatch loopEnded = new CountDownLatch(1);
    volatile boolean windowOpened;
    volatile boolean closeWindowRequested;

    FakeDesktopShell(List<String> timeline) {
        this.timeline = timeline;
    }

    @Override
    public boolean isNativeAvailable() {
        return true;
    }

    @Override
    public void prepareAppObject() {
        timeline.add("shell:prepare");
    }

    @Override
    public void openWindow(Consumer<WindowOptions.Builder> customizer) {
        timeline.add("shell:window-opened");
        windowOpened = true;
    }

    @Override
    public void load(String url) {
        loads.add(url);
        timeline.add("shell:load " + url);
    }

    @Override
    public void closeWindow() {
        closeWindowRequested = true;
        timeline.add("shell:close-window-requested");
        fireExitSequence();
    }

    @Override
    public void onExit(Runnable hook) {
        timeline.add("shell:on-exit");
        exitHooks.add(hook);
    }

    @Override
    public void runEventLoop() {
        timeline.add("shell:loop-start");
        try {
            loopEnded.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("the loop await was interrupted", e);
        }
        timeline.add("shell:loop-end");
    }

    /** Simulates the core's exit sequence: hooks run exactly once, then the loop stops. */
    void fireExitSequence() {
        if (exitSequenceStarted.compareAndSet(false, true)) {
            timeline.add("shell:exit-hooks-run");
            for (Runnable hook : exitHooks) {
                exitHookExecutions.incrementAndGet();
                hook.run();
            }
        }
        loopEnded.countDown();
    }

    int exitHookExecutionCount() {
        return exitHookExecutions.get();
    }
}
