# haruhikage-spring-boot-starter

`haruhikage-spring-boot-starter` 把一个 Spring Boot 4 Web（servlet）应用变成 macOS 桌面应用：`HaruSpring.run(...)` 打开原生窗口（WKWebView），在后台虚拟线程上启动 Spring，Web 服务就绪后窗口加载应用的页面。本文面向使用者和维护者，说明公共 API、默认值、线程模型、退出行为和测试。

## 用法

```java
@SpringBootApplication
public class MyApplication {

    public static void main(String[] args) {
        HaruSpring.run(MyApplication.class, args);
    }
}
```

在 macOS 上运行（进程启动参数，不是程序参数）：

```
java -XstartOnFirstThread --enable-native-access=ALL-UNNAMED -jar my-app.jar
```

窗口标题和初始大小可以通过定制器调整：

```java
HaruSpring.run(MyApplication.class, args, builder -> builder.title("ani-rss").size(1100, 800));
```

定制器只调整窗口外观。`v0.1` 不提供自动配置类；只有显式的 `HaruSpring.run` 入口。

## 默认值

桌面路径把两个属性加为 Spring 的最低优先级默认属性：

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `server.address` | `127.0.0.1` | 桌面窗口只加载本机地址；只监听本机以减少暴露面 |
| `server.port` | `0` | 临时端口；实际端口由 `WebServerInitializedEvent` 报告 |

应用用任何更高优先级的方式（`application.properties`、命令行参数、环境变量等）配置了其中一个属性时，那个属性的值不变。Web 服务就绪后，窗口加载 `协议://主机:端口/context-path/`：协议取 `server.ssl.enabled`；主机取服务绑定的地址，通配地址（`0.0.0.0`、`::`、未设置）变成 `127.0.0.1`；端口是事件报告的实际端口；路径取 `server.servlet.context-path`，带开头和结尾的 `/`。地址就绪时记录一条 INFO 日志。

窗口打开时显示空白占位内容，不依赖任何 HTTP 服务；页面在 Web 服务就绪后才加载。

## 线程模型

- UI 主线程（Thread 0，需要 `-XstartOnFirstThread`）：创建应用对象、创建占位窗口、注册退出钩子、启动 Spring 线程、运行原生事件循环。
- Spring 线程：名为 `haruhikage-spring` 的虚拟线程，上下文类加载器与调用线程相同；`SpringApplication.run(...)` 在它上面执行，启动过程由 INFO 日志记录线程名。
- 缺少 `-XstartOnFirstThread` 时，`Haru.app()` 在 Spring 启动之前抛出 `IllegalStateException`（信息含参数名），进程以非零状态码结束。

## 退出行为

- 关闭最后一个窗口（或 Dock 菜单退出、终止请求）：退出钩子在 UI 主线程上同步关闭 `ConfigurableApplicationContext`，事件循环结束，进程以状态码 `0` 结束。
- 窗口在 Web 服务就绪之前关闭：走同一条路径；启动中的上下文由 Spring Boot 的关闭钩子在进程退出时关闭。`SpringApplication.run` 此时可能抛出异常，仍按正常退出处理，状态码 `0`。
- Spring 上下文自行关闭（应用代码调用 `close()`）：窗口关闭，进程以状态码 `0` 结束。
- SIGTERM：JVM 的关闭钩子关闭上下文，进程以状态码 `143` 结束；starter 不为 SIGTERM 添加代码。
- Spring 启动失败：日志保留原始异常堆栈（Spring Boot 以通常方式报告），窗口关闭，进程以状态码 `1` 结束。
- 应用不是 servlet Web 应用（例如 `spring.main.web-application-type=none`）：应用就绪时日志说明 `HaruSpring` 需要 Web 应用，上下文关闭，进程以状态码 `1` 结束。
- 结束流程只执行一次：窗口关闭与失败同时发生时，先触发者决定退出码。

## 回退行为

平台没有原生外壳时（非 macOS，或系统属性 `haruhikage.headless=true`），`HaruSpring.run(...)` 的行为与 `SpringApplication.run(...)` 完全相同：在调用线程上启动 Spring，不修改地址和端口，返回运行中的上下文，不创建窗口，不启动新线程。

`v0.1` 只支持 servlet Web 应用（`spring-boot-starter-webmvc`）。reactive 应用不属于本阶段范围。

## 依赖说明

`haruhikage-spring-boot-starter` 依赖 `haruhikage-core` 与 `org.springframework.boot:spring-boot-starter`；`spring-boot-starter-webmvc` 保持 `<optional>true</optional>`，由应用自己引入。

## 测试

- 默认 `mvn test`：无界面。地址计算是纯函数；桌面配置用真实的内嵌 Tomcat 验证三种属性组合；编排逻辑用假外壳驱动退出路径（正常退出、提前关窗、启动失败、无 Web 服务、外部关闭上下文、结束流程只执行一次）；回退路径在 `-Dharuhikage.headless=true` 的子 JVM 里验证。
- `mvn -pl haruhikage-spring-boot-starter test -Pgui`：在 macOS（arm64，已登录桌面会话）上运行六个 GUI 烟雾场景——正常退出、提前关窗、启动失败、没有 Web 服务、缺少 `-XstartOnFirstThread`、SIGTERM。子进程带 `-XstartOnFirstThread --enable-native-access=ALL-UNNAMED` 启动，`HOME` 写入临时目录；事件以带时间戳的 JSON 行写到标准输出。
