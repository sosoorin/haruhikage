# AGENTS.md

Haruhikage (**"Bring Sunlight to Spring"**) is a framework for building native desktop applications with Java / Spring Boot backends and modern Web frontends inside OS-native WebViews. This is the engineering guide and guardrails for AI coding agents working in **Haruhikage**.

## Hard rules

- **Scope Discipline:** Current milestone is **M1** (macOS MVP — see `README.md` for the full M1–M4 roadmap). Implement only what the active milestone requires; keep public APIs minimal and `MyGo`-inspired (`Haru.bind`, `Haru.app()`, `HaruSpring.run(...)`), and avoid premature abstraction.
- **Branding & Trademark Guardrails:**
  - Never create packages under `org.springframework.*`, never prefix modules with `spring-boot-starter-*` (always `haruhikage-spring-boot-starter`), and never imply affiliation with Broadcom Inc. or the Spring team.
  - Keep user-facing docs (`README.md`) focused on product value; do not add implementation-locked slogans such as `"Pure Java (FFM), no JNI."`.
- **Spring Boot 4 & Jackson 3 APIs (Do NOT use Spring Boot 3 / Jackson 2 habits):**
  - Jackson 3 uses **`tools.jackson.databind.*`** (e.g., `tools.jackson.databind.ObjectMapper`, `JsonMapper`), **not** `com.fasterxml.jackson.databind.*` (only annotations like `@JsonProperty` remain in `com.fasterxml.jackson.annotation`).
  - Spring Boot 4 split web starters: use **`spring-boot-starter-webmvc`**, not `spring-boot-starter-web`.
- **macOS Main-Thread Model:**
  - AppKit / `NSWindow` / `WKWebView` require **Thread 0** and JVM flag `-XstartOnFirstThread`.
  - **Never** run `SpringApplication.run(...)` on the UI main thread or block UI initialization waiting for Spring. Always start the native event loop / splash window on the main thread and boot the Spring context on a background virtual thread.
- **FFM & Native Memory Safety:**
  - Isolate OS-specific FFM bindings inside internal platform packages (never leak raw `MemorySegment` / `Linker` handles into public APIs).
  - Manage native allocations with explicit `Arena` lifetimes (`Arena.ofConfined()`, `Arena.ofShared()`, `Arena.global()`), validate null pointers/return statuses, and document `--enable-native-access=ALL-UNNAMED` when launching native code.
- **Graceful Shutdown:**
  - Closing the last window / quitting the native app must deterministically close Spring's `ConfigurableApplicationContext` so background threads and embedded web servers do not leak zombie processes.
- **Compiler Flags:** Root `pom.xml` sets `<maven.compiler.release>25</maven.compiler.release>` and `<parameters>true</parameters>` — preserve `<parameters>true</parameters>` (required for Spring parameter binding and TypeScript codegen).

### Module Boundaries

| Module | Base Package | Rules & Responsibilities |
| :--- | :--- | :--- |
| `haruhikage-core` | `dev.haruhikage.core` | **Hard rule: zero Spring dependencies.** Only `tools.jackson.core:jackson-databind` and `org.slf4j:slf4j-api` (no concrete logger binding). Houses native window/WebView shell, lifecycle, custom protocol, and IPC primitives. |
| `haruhikage-spring-boot-starter` | `dev.haruhikage.spring` | Spring Boot 4 integration (`spring-boot-starter-webmvc` must stay `<optional>true</optional>`). Provides `HaruSpring.run(...)`, loopback `127.0.0.1:0` + startup token bridge, `@DesktopService`, and graceful context shutdown. |
| `haruhikage-cli` | `dev.haruhikage.cli` | `haru` developer CLI built on `picocli` and `haruhikage-core`. |

## Commands

Toolchain: JDK 25+ (`.java-version` = `25` for `jenv`), Maven 3.9+, Spring Boot `4.2.0` BOM, Jackson 3, Picocli `4.7.7`.

```bash
mvn -o validate      # Fast offline POM & module validation
mvn test-compile     # Resolve dependencies and compile main + test sources
mvn test             # Run unit tests across all modules
```

## Conventions

### Repository Layout

Each module (`haruhikage-core/`, `haruhikage-spring-boot-starter/`, `haruhikage-cli/`) uses the standard Maven layout: put production code in `src/main/java/` under its base package, resources in `src/main/resources/`, and tests in `src/test/java/` mirroring the production package.

| Path | Purpose |
| :--- | :--- |
| `README.md` | User-facing product docs: value, target API preview, roadmap |
| `AGENTS.md` | This guide: the single entry point for AI agents |
| `CLAUDE.md` | Claude Code shim importing `AGENTS.md` |
| `.github/pull_request_template.md` | Pull request template; every section is required |
| `.claude/skills/` | Claude Code project skills |
| `.claude/commands/` | Claude Code project slash commands |
| `.claude/agents/` | Claude Code project subagents |
| `.agents/skills/` | Project skills shared with agents that read this directory |
| `kanban/` | Local Kander board: never committed, never edited by hand |

`.claude/settings.local.json` holds personal Claude Code settings and is git-ignored; shared project settings belong in `.claude/settings.json`.

### Code Style, Testing & Git

- **Java 25 Idioms:** Prefer `record`, `sealed interface`, pattern matching, and virtual threads where clear; keep public methods fluent and concise.
- **Testing:** Keep `mvn test` fast and headless—mock or abstract platform boundaries in unit tests, and keep interactive GUI smoke tests (requiring a display and `-XstartOnFirstThread`) isolated from default unit test runs.
- **Verification:** Run `mvn test` (or `mvn test-compile` when only POM/docs/interfaces changed) before reporting completion.
- **Commits:** Use Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`, `refactor:`, `test:`).
- **Branches:** `develop` is the integration branch and `main` is the stable branch (Kander `git.branch_mode = main-develop`); `main` advances only from `develop` with explicit maintainer confirmation. Do work on short-lived kebab-case task branches cut from `develop`, never directly on `main` or `develop`.
- **Pull Requests:** When a pull request is used, target `develop` (never `main`), title it with a Conventional Commit prefix, and fill in every section of `.github/pull_request_template.md`.
