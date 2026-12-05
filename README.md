# Haruhikage

**Bring Sunlight to Spring.**

Build native desktop apps with seamless Java / Spring Boot and Web frontend fusion.

> *"なんで春日影やったの！？"* — Inspired by [MyGo](https://github.com/egoist/mygo).
>
> **Status:** v0.1 macOS MVP complete; v0.2 in planning.
> **Requirements:** JDK 25+, Spring Boot 4.x, Maven 3.9+.

---

## Architecture & Modules

Haruhikage separates its lightweight native desktop shell from first-class Spring Boot integration:

| Module | Purpose |
| :--- | :--- |
| **`haruhikage-core`** | Lightweight desktop shell: native window management, OS WebView (`WKWebView` / `WebView2` / `WebKitGTK`), system tray, menus, native dialogs, and bidirectional JS ↔ Java IPC. |
| **`haruhikage-spring-boot-starter`** | First-class Spring Boot integration: non-blocking startup orchestration (instant UI window on the main thread while Spring Boot boots on a background virtual thread), automatic local port discovery (defaults to `127.0.0.1:0` when unset while respecting configured ports), and `@DesktopService` typed RPC. |
| **`haruhikage-cli` (`haru`)** | Developer CLI for hot-reload development, TypeScript client generation, and native packaging (`haru dev`, `haru generate`, `haru build`). |

---

## Target API Preview

### 1. Spring Boot Integration

```java
@SpringBootApplication
public class MyDesktopApp {
    public static void main(String[] args) {
        // Opens the native window immediately on the main UI thread
        // while booting the Spring context on a background virtual thread.
        HaruSpring.run(MyDesktopApp.class, args, win -> win
            .title("My Spring App")
            .size(1200, 800)
            .splash("/splash.html")
        );
    }
}

@DesktopService
public class GreeterService {
    public String greet(String name) {
        return "Hello from Spring, " + name;
    }
}
```

### 2. Standalone Core

```java
public class Main {
    public static class Greeter {
        public String greet(String name) {
            return "Hello, " + name;
        }
    }

    public static void main(String[] args) {
        Haru.bind(new Greeter());

        Haru.app()
            .whenReady(() -> Haru.newWindow(WindowOptions.builder()
                .title("Hello App")
                .size(1024, 720)
                .url("/")
                .build()))
            .run();
    }
}
```

### 3. Generated TypeScript Client

```ts
import { GreeterService } from "./haru";

const message = await GreeterService.greet("Ada");
```

---

## Planned CLI Workflow

```bash
haru dev             # Start the native window with frontend HMR
haru generate        # Generate typed TypeScript bindings for Java services
haru build           # Package native installers via jlink & jpackage
```

---

## Roadmap

- **v0.1 — Seamless Fusion (macOS MVP):** Native `NSWindow` + `WKWebView` + `HaruSpring.run(...)` turning a real Spring Boot + Web app (validated end-to-end with [ani-rss](https://github.com/wushuo894/ani-rss); see the [validation report](./docs/validation/ani-rss.md)) into a single macOS desktop app.
- **v0.2 — Transparent Port Proxy, Typed IPC & Packaging:** In-app virtual-origin proxy (fixed frontend origin transparently routed to dynamic backend ports), bidirectional JS ↔ Java bridge (`@DesktopService` + TypeScript client), built-in default application menu on macOS (standard quit/edit/window shortcuts), and `haru` CLI (`dev` / `build`).
- **v0.3 — Cross-Platform & Desktop APIs:** Windows (`WebView2`), Linux (`WebKitGTK`), desktop essentials (tray, menu API, dialogs, WebView downloads, single-instance lock, and in-app relaunch), and a background-resident mode: closing the last window keeps the app and Spring running until the user quits from the tray.
- **Future — Self-Update:** Signed in-app update support, to be designed and scheduled once `haru build` native installer packaging is in place.
- **Future — Native UI:** Optional native UI rendering engine alongside WebView windows.

---

## Documentation

- [`docs/core.md`](./docs/core.md) — `haruhikage-core` architecture, threading model, navigation policy, and macOS JVM flags (zh-CN).
- [`docs/spring-boot-starter.md`](./docs/spring-boot-starter.md) — `HaruSpring.run(...)` usage, desktop defaults, exit behavior, and fallback mode (zh-CN).
- [`docs/validation/ani-rss.md`](./docs/validation/ani-rss.md) — v0.1 end-to-end validation with ani-rss, reproducible steps, acceptance evidence, and known limitations (zh-CN).

---

## License

[MIT](./LICENSE)
