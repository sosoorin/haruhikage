# Haruhikage

**Bring Sunlight to Spring.**

Build native desktop apps with Java / Spring Boot and modern Web frontends.

> *"なんで春日影やったの！？"* — Inspired by [MyGo](https://github.com/egoist/mygo).
>
> **Status:** Early design & scaffolding stage (WIP).
> **Requirements:** JDK 25+, Spring Boot 4.x, Maven 3.9+.

---

## Architecture & Modules

Haruhikage separates its lightweight native desktop shell from first-class Spring Boot integration:

| Module | Purpose |
| :--- | :--- |
| **`haruhikage-core`** | Lightweight desktop shell with zero Spring dependency: native window management, OS WebView (`WKWebView` / `WebView2` / `WebKitGTK`), system tray, menus, native dialogs, custom local protocol (`app://`), and bidirectional JS ↔ Java IPC. |
| **`haruhikage-spring-boot-starter`** | First-class Spring Boot integration: non-blocking startup orchestration (instant UI window on the main thread while Spring Boot boots on a background virtual thread), loopback random-port (`127.0.0.1:0`) + startup token bridge, and `@DesktopService` typed RPC. |
| **`haruhikage-cli` (`haru`)** | Developer CLI for scaffolding, hot-reload development, TypeScript client generation, environment diagnostics, and native packaging (`haru init`, `haru dev`, `haru generate`, `haru build`, `haru doctor`). |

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

### 2. Standalone Core (Zero Spring)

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
haru init my-app     # Scaffold a Spring Boot + Vite/Web desktop app
haru dev             # Start the native window with frontend HMR
haru generate        # Generate typed TypeScript bindings for Java services
haru build           # Package native installers via jlink & jpackage
haru doctor          # Check JDK 25+, Node/Bun, and system WebView dependencies
```

---

## Roadmap

- **M1 — macOS MVP:** Native Cocoa window (`NSWindow`) + `WKWebView` in `haruhikage-core`, plus `HaruSpring.run(...)` booting Spring Boot on `127.0.0.1` (random port) with a working Spring Boot + Web example.
- **M2 — Typed IPC & Codegen:** Bidirectional JS ↔ Java bridge, `@DesktopService`, and TypeScript client generation (`haru generate`).
- **M3 — CLI & macOS Packaging:** `haru init`, `haru dev` (Vite HMR), `haru build` (`jlink` / `jpackage` `.app` & `.dmg`), and `haru doctor`.
- **M4 — Cross-Platform & Desktop OS APIs:** Windows (`WebView2`), Linux (`WebKitGTK`), system tray, native menus, file dialogs, notifications, and global shortcuts.

---

## License

[MIT](./LICENSE)

---

*Haruhikage is an independent community project and is not affiliated with Broadcom Inc. or the Spring team.*
