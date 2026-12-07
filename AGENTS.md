# AGENTS.md

Haruhikage (**"Bring Sunlight to Spring"**) builds native desktop apps with Java / Spring Boot backends and modern Web frontends inside OS-native WebViews. This is the single entry point for AI agents (`CLAUDE.md` imports this file).

## Hard rules

- **Scope Discipline:** Current milestone is **v0.1.1** (macOS deliverable packaging, default app menu, startup transition, WebView downloads, JDK 25 AOT cache and memory tuning, reproducible benchmarks — see `README.md` for the full roadmap). Implement only what the active milestone requires; keep public APIs minimal and `MyGo`-inspired (`Haru.bind`, `Haru.app()`, `HaruSpring.run(...)`), and avoid premature abstraction.
- **Branding & Trademark Guardrails:**
  - Never create packages under `org.springframework.*` or prefix modules with `spring-boot-starter-*` (always `haruhikage-spring-boot-starter`).
  - Keep `README.md` focused on product value; do not add implementation-locked slogans such as `"Pure Java (FFM), no JNI."`.
- **Dev vs. Runtime Boundary:** Node / Vite is strictly for frontend development and bundling; packaged desktop apps must never require Node at runtime.
- **Cross-Platform Compilability:** Isolate OS-specific FFM bindings behind internal platform abstractions with an unsupported-platform fallback so the repo compiles and passes headless `mvn test` on every OS, even while v0.1 implements macOS first.
- **Spring Boot 4 & Jackson 3 APIs (Do NOT use Spring Boot 3 / Jackson 2 habits):**
  - Jackson 3 uses **`tools.jackson.databind.*`** (`ObjectMapper`, `JsonMapper`), **not** `com.fasterxml.jackson.databind.*` (only annotations like `@JsonProperty` stay in `com.fasterxml.jackson.annotation`).
  - Spring Boot 4 uses **`spring-boot-starter-webmvc`**, not `spring-boot-starter-web`.
- **macOS Main-Thread Model:** AppKit / `NSWindow` / `WKWebView` require **Thread 0** and `-XstartOnFirstThread`. **Never** run `SpringApplication.run(...)` on the UI main thread or block UI startup; launch the native loop/window on Thread 0 and boot Spring on a background virtual thread.
- **FFM & Native Memory Safety:** Never leak raw `MemorySegment` / `Linker` handles into public APIs. Manage allocations with explicit `Arena` lifetimes, validate null pointers/return statuses, and document `--enable-native-access=ALL-UNNAMED` when running native code.
- **WebView Fusion Defaults (v0.1):**
  - Discover the bound Spring port via `WebServerInitializedEvent`: default to `127.0.0.1:0` when `server.port` is unset, while respecting apps that configure an explicit port (e.g., `ani-rss`).
  - Keep WebView cookies/`localStorage` persistent across launches and route external / `target="_blank"` links to the OS default browser.
- **Graceful Shutdown:** Closing the last window or quitting the app must deterministically close Spring's `ConfigurableApplicationContext`.
- **Compiler Flags:** Preserve `<maven.compiler.release>25</maven.compiler.release>` and `<parameters>true</parameters>` in root `pom.xml` (required for Spring parameter binding and TypeScript codegen).

### Module Boundaries

| Module | Base Package | Rules & Responsibilities |
| :--- | :--- | :--- |
| `haruhikage-core` | `dev.haruhikage.core` | **Hard rule: zero Spring dependencies.** Only `tools.jackson.core:jackson-databind` and `org.slf4j:slf4j-api` (no concrete logger binding). Houses native window/WebView shell, lifecycle, and IPC primitives. |
| `haruhikage-spring-boot-starter` | `dev.haruhikage.spring` | Spring Boot 4 integration (`spring-boot-starter-webmvc` must stay `<optional>true</optional>`). Provides `HaruSpring.run(...)`, `WebServerInitializedEvent` port discovery (default `127.0.0.1:0`), and `@DesktopService`. |
| `haruhikage-cli` | `dev.haruhikage.cli` | `haru` developer CLI built on `picocli` and `haruhikage-core`. |

## Commands

Toolchain: JDK 25+ (`.java-version` = `25`), Maven 3.9+, Spring Boot 4, Jackson 3 (see `pom.xml` for exact versions).

```bash
mvn -o validate                                  # Fast offline POM & module validation
mvn test-compile                                 # Resolve dependencies and compile all modules
mvn test                                         # Run headless unit tests across all modules
mvn -pl haruhikage-core test                     # Run tests for a single module
mvn -pl haruhikage-core -Dtest=ClassName test    # Run a single test class
```

## Docs

- `docs/core.md` — `haruhikage-core` architecture: layering, public API, threading and native-memory rules, the navigation policy, the macOS JVM flags (`-XstartOnFirstThread`, `--enable-native-access=ALL-UNNAMED`), and test setup.
- `docs/spring-boot-starter.md` — `haruhikage-spring-boot-starter` usage: the `HaruSpring.run(...)` entry point, desktop defaults, thread model, exit behavior, fallback behavior, and test setup.
- `docs/validation/ani-rss.md` — v0.1 end-to-end validation with ani-rss: reproducible steps, the two-file diff, acceptance evidence, known limitations, and ani-rss's own issues.
- `docs/validation/ani-rss-benchmark.md` — v0.1.1 baseline benchmark of ani-rss on macOS arm64: measurement method, cold-start and idle-memory results across plain JAR / Haruhikage / GC tuning / AOT cache / `jlink` + `jpackage`, trimmed-runtime modules, package sizes, and design inputs for `haru build`.

## Conventions

- **Agent Config:** `.agents/skills/` holds shared project skills; `.claude/{skills,commands,agents}/` holds Claude Code customizations (`.claude/settings.local.json` is git-ignored; shared settings belong in `.claude/settings.json`).
- **Testing:** Keep `mvn test` fast and headless by mocking/abstracting platform boundaries; keep interactive GUI smoke tests (requiring a display and `-XstartOnFirstThread`) isolated from default test runs.
- **Verification:** Run `mvn test` (or `mvn test-compile` when only POM/docs/interfaces changed) before reporting completion.
- **Commits:** Use Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`, `refactor:`, `test:`).
- **Branches:** `develop` is the integration branch and `main` is the stable branch; `main` advances only from `develop` with explicit maintainer confirmation. Work on short-lived kebab-case task branches cut from `develop`, never directly on `main` or `develop`.
- **Pull Requests:** Target `develop` (never `main`), title with a Conventional Commit prefix, and complete every section of `.github/pull_request_template.md`.
