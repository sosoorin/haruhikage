package dev.haruhikage.spring;

import dev.haruhikage.core.Haru;
import dev.haruhikage.core.HaruApp;
import dev.haruhikage.core.Window;
import dev.haruhikage.core.WindowOptions;

import java.util.function.Consumer;

/**
 * The real shell: a thin forward to the {@code haruhikage-core} public API.
 */
final class CoreDesktopShell implements DesktopShell {

    private Window window;

    @Override
    public boolean isNativeAvailable() {
        return Haru.isNativeAvailable();
    }

    @Override
    public void prepareAppObject() {
        Haru.app();
    }

    @Override
    public void openWindow(Consumer<WindowOptions.Builder> customizer) {
        WindowOptions.Builder builder = WindowOptions.builder();
        customizer.accept(builder);
        window = Haru.newWindow(builder.build());
    }

    @Override
    public void load(String url) {
        requireWindow().load(url);
    }

    @Override
    public void closeWindow() {
        requireWindow().close();
    }

    @Override
    public void onExit(Runnable hook) {
        HaruApp app = Haru.app();
        app.onExit(hook);
    }

    @Override
    public void runEventLoop() {
        Haru.app().run();
    }

    /** The open window handle; test support for the GUI smoke test child process. */
    Window windowForTesting() {
        return requireWindow();
    }

    /** Whether the window handle exists yet; test support for the GUI smoke test child process. */
    boolean windowAvailableForTesting() {
        return window != null;
    }

    private Window requireWindow() {
        if (window == null) {
            throw new IllegalStateException("the desktop window is not open yet");
        }
        return window;
    }
}
