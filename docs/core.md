# haruhikage-core 架构

`haruhikage-core` 在 macOS 上打开原生窗口，并在窗口里用系统自带的 WKWebView 显示 http(s) 页面。原生调用通过 Java FFM 直接完成，进程内没有外部 shell 进程。本文面向维护者，说明分层结构、公共 API、线程与内存规则和运行参数。

## 分层结构

```
dev.haruhikage.core                    公共 API（只有四个公共类型）
  Haru / HaruApp / WindowOptions / Window
dev.haruhikage.core.internal           公共层：平台选择、主线程队列、生命周期、导航规则
  Backends / CoreRuntime / CoreWindow / NavigationPolicy / CoreUrlValidation
dev.haruhikage.core.internal.platform  后端接口：Backend、AppHandler、WindowHandler、WindowSpec 等
dev.haruhikage.core.internal.mac       macOS 后端：ObjC 运行时绑定、AppKit/WebKit 委托（原生句柄只在这个包里）
dev.haruhikage.core.internal.fallback  回退实现：不开窗口的平台回退
```

分层对应关系参考了 MyGo（`app.go`/`window.go` ↔ 公共 API，`internal/platform` ↔ `internal.platform`，`internal/darwin` ↔ `internal.mac`，`internal/unsupported` ↔ `internal.fallback`），但全部用 Java FFM 重新实现，不使用 MyGo 代码。

- `mac.Objc` 是全模块唯一接触原生句柄（`MemorySegment`、`Linker`）的类：dlopen/dlsym 框架、按签名缓存 `objc_msgSend` 的 `MethodHandle`、注册委托类（`objc_allocateClassPair` + `upcallStub` 作为 IMP）、读写 NSString、 autorelease pool。
- `mac.MacBackend` 负责 `NSApplication` 生命周期、CFRunLoopSource 主线程队列、终止请求拦截（`applicationShouldTerminate:` 返回 `NSTerminateCancel`，Dock 退出走 `haruhikageHandleQuitEvent:withReplyEvent:` Apple Event 处理器）。
- `mac.MacWindow` 创建 `NSWindow` + `WKWebView`，实现 `WKNavigationDelegate` / `WKUIDelegate`。每个窗口一个 confined Arena，窗口关闭后延迟释放（避免在 upcall 栈上关闭 stub 所在的 Arena）。
- 平台选择只做一次：`os.name` 是 macOS 且没有 `haruhikage.headless=true` 时选 `MacBackend`，否则选 `FallbackBackend`。选择发生在第一次使用公共 API 时。

## 公共 API

```java
Haru.app()
    .whenReady(() -> Haru.newWindow(WindowOptions.builder()
        .title("Hello App")
        .size(1024, 720)
        .url("http://127.0.0.1:8080/")
        .build()))
    .run();
```

| 类型 | 成员 | 说明 |
| --- | --- | --- |
| `Haru` | `app()`、`newWindow(WindowOptions)`、`isNativeAvailable()` | 静态入口。`app()` 在 macOS 上先检查 UI 主线程，失败时抛 `IllegalStateException`（信息含 `-XstartOnFirstThread`），且此时没有任何原生初始化 |
| `HaruApp` | `whenReady(Runnable)`、`onExit(Runnable)`、`run()` | `whenReady` 返回同一个对象可链式调用；动作在应用就绪后于 UI 主线程执行一次，已就绪时尽快执行。`run()` 阻塞到应用退出，只能调用一次 |
| `WindowOptions` | `builder()` + 内部类 `Builder`（`title`/`size`/`url`/`build`） | `url` 可省略：省略时窗口打开后显示空白占位内容，应用稍后用 `Window.load(url)` 加载页面。设置了 `url` 时只接受绝对的 http(s) 地址，否则抛 `IllegalArgumentException` |
| `Window` | `load(String url)`、`close()` | 两个方法都可以从任意线程调用；跨线程时异步投递到 UI 主线程，不阻塞等待结果 |

窗口创建时 core 记录一条 INFO 日志（`window created`），供启动顺序验证使用。

导航规则（v0.1）：

| 导航请求 | 结果 |
| --- | --- |
| 与窗口当前地址同源的 http/https 地址 | 在 WebView 中加载 |
| 与窗口当前地址不同源的 http/https 地址 | 交给系统默认浏览器，WebView 不加载 |
| 新窗口请求（`target="_blank"`、`window.open`），任何地址 | 交给系统默认浏览器，WebView 不加载 |
| 非 http/https 的地址（例如 `file:`、`mailto:`） | 不加载，不打开，记录一条日志 |

"同源"的定义：协议、主机和端口都相同（省略端口按 scheme 默认端口归一化）。同源比较的基准地址随应用发起的加载更新：初始是窗口选项的 `url`；占位窗口（未设置 `url`）在第一次 `Window.load(url)` 之前没有地址，页面发起的 http(s) 导航一律视为跨源。规则实现在 `NavigationPolicy`，是一个纯函数，由单元测试覆盖。页面发起的 iframe（子框架）跨源导航只取消不打开浏览器；应用自己通过 `Window.load(url)` 发起的加载不受跨源规则限制。应用菜单、托盘、对话框、下载、JS↔Java 桥（`Haru.bind`）属于后续阶段。

## 线程与内存规则

- UI 主线程是启动进程的第一个线程（Thread 0）。所有 AppKit/WebKit 调用都在这个线程上执行；`run()` 开始时再检查一次主线程。
- 其他线程的调用进入先进先出队列，由 `CFRunLoopSource`（挂在主 run loop 的 common modes 上）唤醒 UI 主线程执行；upcall 回调里捕获所有 Java 异常并记录日志，异常不允许穿过 upcall。
- 应用的原生内存由一个 confined `Arena` 管理，生命周期是 `run()` 的调用期；`run()` 返回时（无论关窗退出还是终止请求退出）该 Arena 关闭。每个窗口的原生内存在窗口关闭后的下一轮主线程清理由独立 Arena 释放。
- 公共 API 不出现任何原生类型——`java.lang.foreign` 的类型只存在于 `internal.mac` 包内部，公共类型由反射测试约束。
- 事件循环之外的原生调用段用 `objc_autoreleasePoolPush`/`Pop` 包住。

## 运行参数（macOS）

```
java -XstartOnFirstThread --enable-native-access=ALL-UNNAMED ...
```

- `-XstartOnFirstThread`：让 JVM 跑在进程的第一个线程上（AppKit 要求）。缺失时 `Haru.app()` 立即抛 `IllegalStateException`。
- `--enable-native-access=ALL-UNNAMED`：放行 FFM 的受限操作。
- `haruhikage.headless=true`（系统属性）：强制使用回退实现，不开窗口。
- 只在 macOS arm64 上验证；`x86_64` 未验证（`objc_msgSend_stret` 的差异未处理）。

## 数据与持久化

WebView 使用系统默认的持久化数据存储（`WKWebsiteDataStore defaultDataStore`）。Cookie 按主机保存，localStorage 按来源（含端口）保存：应用使用固定端口时，登录状态在进程重启后保留；随机端口时 localStorage 不保留（v0.2 的固定来源代理解决）。

## 测试

- 默认 `mvn test`：无界面。公共 API 用假后端（测试源码里的 `FakeBackend`）驱动生命周期；导航规则、平台选择、回退行为、公共 API 形状（四个公共类型、无 `java.lang.foreign` 类型、无 Spring 依赖）都有单元测试。GUI 烟雾测试组 `gui` 默认排除。
- `mvn -pl haruhikage-core test -Pgui`：在 macOS（arm64，已登录桌面会话）上运行六个场景——加载本地页面、数据持久化（同一 `HOME` 隔离目录启动进程两次）、外部链接、关窗退出、终止请求退出、缺少 `-XstartOnFirstThread` 时失败。子进程带 `-XstartOnFirstThread --enable-native-access=ALL-UNNAMED` 启动，数据写入临时目录。
