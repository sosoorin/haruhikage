# ani-rss macOS arm64 摸底基准测试

结论：v0.1.1 的 `haru build` 有三件事值得做，本机实测都有效。JDK 25 的 AOT 缓存把 ani-rss 的首个 HTTP 200 从 1719 ms 降到 992 ms（减少 42%）；解压布局和 GC 参数对启动时间几乎没有影响。G1 周期性回收把静置 20 秒的 JVM RSS 从 403 MiB 降到 366 MiB，与 AOT 叠加后是 351 MiB。`jlink` 裁剪运行时加 `jpackage` 把 451 MiB 的完整 JDK 压到 80 MiB，打出 136.1 MiB 的 `.app` 和 105.7 MiB 的 `.dmg`。`jdeps` 的标准一行命令在这个应用上直接报错；换成解包扫描后能跑通，但静态分析看不到 `jdk.localedata` 和 `jdk.charsets`：缺了这两个模块，应用照常启动，只是中文日期格式和 GBK 等字符集悄悄失效，所以打包流程必须带运行时探针。本文只有冷启动和静置 20 秒的数据；30 分钟长稳的峰值 RSS 与 CPU 留待 v0.1.1 功能收口后统一验收，本文没有这部分数字。

## 测试环境与版本

| 项目 | 值 |
| :--- | :--- |
| macOS | 27.2.1（26B131，arm64） |
| 芯片与内存 | Apple M3 Pro（12 核），36 GB |
| JDK | BellSoft Liberica 25.0.5.1+5-LTS（完整安装 451.3 MiB，69 个模块） |
| Maven | 3.10.2 |
| ani-rss 上游提交 SHA | `22f98c03bd94192ed3f2f2a8c4658b8afc223579`（提交说明 3.3.3） |
| ani-rss 的 Spring Boot 版本 | 4.2.0（`spring-boot-starter-parent`） |
| haruhikage 提交 SHA | `4f3690cd57538ea507b2d785f27dfcb2a6592c32`（代码提交为 `e56ef81`、`bc659e3`） |
| haruhikage 模块版本 | 0.1.0-SNAPSHOT（`mvn install` 安装到本地 Maven 仓库） |

两份 JAR 由同一份源码构建：`ani-rss-plain.jar` 是未改动的上游；`ani-rss-haru.jar` 按 [ani-rss.md](./ani-rss.md) 的两处 diff 改造。两者的 JAR 条目只差 `haruhikage-core` 和 `haruhikage-spring-boot-starter` 两个嵌套 JAR，前端模块 `ani-rss-ui` 字节一致。

## 测试口径与限制说明

- **冷启动三指标**：`window_created_ms` 是进程启动到输出 `haruhikage: window created` 的耗时（配置 A 无窗口，记 N/A）；`web_ready_ms` 是进程启动到输出 `haruhikage: web application ready` 的耗时（配置 A 取 `Started AniRssApplication`）；`http_200_ms` 是进程启动到 `http://127.0.0.1:7789/` 首次返回 HTTP 200 的耗时。所有配置用同一个探测方式，所以可以与纯 JAR 横向比较。
- **静置采样**：首个 HTTP 200 之后 20 秒，用 `ps -o rss=` 读 JVM 进程的 RSS（换算为 MiB）；之后的 5 秒内，用 JVM 累计 CPU 时间的增量折算空闲 CPU 占比（单核百分比）。
- **重复次数**：每组 3 次（D0 为 6 次），取中位数并保留最小–最大值。同一批的配置按轮次交错运行，用来抵消时间漂移。
- **每次运行的状态**：空的 `--config` 目录，加一个隔离的 `HOME`。每次都是首次启动：未登录、未配置下载工具、没有订阅。隔离必须同时设置 `CFFIXED_USER_HOME`；只设 `HOME` 时 WKWebView 的数据存储仍然落在真实用户目录下。
- **WebKit 辅助进程的归因**：页面的渲染、网络和 GPU 工作在独立的 XPC 子进程里（`com.apple.WebKit.WebContent`、`Networking`、`GPU`）。归因方式是启动前后对比系统中 `com.apple.WebKit.*` 进程的集合，新增的进程记为本次运行；再用 `lsof` 确认 Networking 进程打开的是隔离目录下的数据存储。表中的 WebKit RSS 是这三个进程的 RSS 之和（中位数：WebContent 77.7、GPU 26.0、Networking 21.8 MiB）。
- **限制**：
  - 表中的 JVM RSS 只是 JVM 进程。整套应用的内存要把 JVM 与 WebKit 辅助进程相加，任何单独一项都不代表全部。
  - RSS 把系统库的共享只读代码页也计入，数值偏高；需要更接近"活动监视器"的数字时看下文的物理占用。
  - 30 分钟长稳的峰值 RSS 与 CPU 没有测，留待 v0.1.1 功能收口后统一验收。GC 调优的效果与观察时长强相关，20 秒的数字不能当作长稳结论。
  - 空配置的首次启动，不代表有订阅、有下载任务时的负载。
  - 只有一台机器、一个会话，期间机器上还有其他常驻进程。最小–最大值反映了这种波动，中位数只用于判断量级。
  - 系统代理处于开启状态，JVM 启动时自动导入；所有配置一致。
  - 未测试：其他硬件、x86_64、其他 JDK 发行版。

## 启动耗时与内存对比表

所有桌面配置都带 `-XstartOnFirstThread --enable-native-access=ALL-UNNAMED`；AOT 缓存和 GC 参数见各配置说明。单位：毫秒、MiB。

| 配置 | 次数 | 窗口创建 | Web 就绪 | 首个 HTTP 200 | JVM RSS | WebKit RSS | 空闲 CPU % |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| A 纯 JAR | 3 | N/A | 1478 (1463–1482) | 1507 (1492–1513) | 288.0 (287.0–294.6) | N/A | 0.0 (0.0–0.2) |
| B 默认（fat JAR） | 3 | 524 (513–530) | 1731 (1715–1732) | 1783 (1769–1795) | 403.2 (400.4–407.5) | 125.7 (125.2–126.5) | 0.2 (0.0–0.2) |
| C1 SerialGC | 3 | 542 (524–545) | 1748 (1742–1766) | 1807 (1787–1821) | 528.1 (474.0–544.8) | 125.2 (124.8–126.8) | 0.0 (0.0–0.2) |
| C2 G1 + 周期回收 | 3 | 544 (537–548) | 1765 (1737–1955) | 1826 (1793–2015) | 366.1 (366.1–366.2) | 126.1 (124.8–126.2) | 1.8 (1.6–1.8) |
| C3 ZGC | 3 | 562 (539–568) | 1779 (1773–1782) | 1839 (1838–1840) | 516.0 (508.9–521.7) | 125.7 (124.7–126.4) | 0.2 (0.2–0.4) |
| D0 解压布局，无 AOT | 6 | 482 (474–523) | 1659 (1644–1746) | 1719 (1699–1813) | 378.8 (359.0–390.6) | 125.4 (124.7–126.7) | 0.2 (0.0–0.2) |
| D1 解压 + AOT | 3 | 437 (405–439) | 976 (951–1013) | 992 (966–1031) | 427.4 (423.7–427.8) | 126.1 (125.8–131.0) | 0.2 |
| D2 解压 + AOT + C2 参数 | 3 | 415 (408–426) | 970 (966–989) | 990 (983–1010) | 350.7 (345.5–353.9) | 124.8 (124.1–124.9) | 2.4 (2.2–2.6) |
| E `.app`（裁剪运行时） | 3 | 520 (511–1212) | 1584 (1559–2438) | 1634 (1614–2494) | 396.3 (387.2–435.5) | 126.2 (125.9–133.5) | 0.2 |
| E2 `.app` + AOT + C2 参数 | 3 | 434 (420–481) | 980 (957–1092) | 993 (976–1111) | 347.9 (346.8–351.0) | 125.3 (124.9–126.0) | 2.4 (2.0–2.6) |

| 配置 | 形态与参数 |
| :--- | :--- |
| A | `java -jar ani-rss-plain.jar`，无窗口 |
| B | `java -jar ani-rss-haru.jar` |
| C1 | 同 B，加 `-XX:+UseSerialGC -XX:MaxRAMPercentage=25 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30` |
| C2 | 同 B，加 `-XX:+UseG1GC -XX:MaxRAMPercentage=25 -XX:G1PeriodicGCInterval=5000 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30` |
| C3 | 同 B，加 `-XX:+UseZGC -XX:ZUncommitDelay=5`（可选补充） |
| D0 | `java -jar extracted-haru/ani-rss-haru.jar`，不带 AOT 的严格对照 |
| D1 | 同 D0，加 `-XX:AOTCache`，缓存由默认 GC 训练 |
| D2 | 同 D0，加 `-XX:AOTCache` 与 C2 的参数，缓存由同一组参数训练 |
| E | `jpackage` 的 `.app` 内直接启动 `Contents/MacOS/ani-rss`，两个 JVM 参数由启动器封装，使用本文的 30 模块运行时 |
| E2 | 同 E，另封装 C2 参数，并在镜像内放入用打包产物训练的 AOT 缓存（加测） |

读数：

- **窗口壳的启动代价很小**：B 相对 A，Web 就绪晚 253 ms，HTTP 200 晚 276 ms。B 的 JVM RSS 比 A 高 115 MiB，这次没有拆分其中的堆与原生框架部分。
- **解压布局本身的收益也小**：D0 相对 B，HTTP 200 早 64 ms（减少 3.6%）。D 组的 AOT 收益是和 D0 比较得出的，不受"解压比 fat JAR 快"的影响。
- **AOT 缓存是主要收益**：D1 相对 D0，HTTP 200 从 1719 ms 降到 992 ms（减少 42.3%）。E2 相对 E 减少 39.2%。AOT 让窗口创建提前约 45–85 ms，窗口创建到 Web 就绪的间隔从约 1.1–1.2 秒缩短到约 0.55 秒。这期间窗口显示空白占位内容，页面渲染还需要额外的时间（未测），防白屏的过渡仍然需要。
- **GC 调优只影响内存，启动耗时的差别在波动范围内**。`-XX:MaxRAMPercentage=25` 在这个 JDK 上就是默认值，C1、C2 的差别来自其余参数。C2 的空闲 RSS 最低，代价是空闲时约 2% 的 CPU。C1 的 RSS 最高，原因这次没有分析；可以用 `jcmd GC.heap_info` 对比各代的已提交大小来确认。C3 的 RSS 可能因 ZGC 对堆页做多视图映射而偏高，这次没有核实，不建议据此与 G1 比较。
- **AOT 会抬高 RSS**：D1 比 D0 高 49 MiB，原因见下一节的内存构成。
- **新建的 `.app` 首次启动明显更慢**：E 的第一次是 2494 ms，其后是 1614–1634 ms；本次会话里另外三个新生成的镜像首次启动是 2648、3108、6866 ms。原因未确认。

33 次正式运行都以 `SIGTERM` 结束：进程在 0.42 秒内以状态码 143 退出，7789 端口释放，没有残留进程。

## 内存构成诊断（单次）

为了解释 RSS 的差异，对三个配置各做了一次 `vmmap -summary` 与 `footprint` 采样，时刻与主表相同。这是单次读数，只用于解释构成，不用于比较配置优劣。

| 项目 | D0 | D1 | E2 |
| :--- | :--- | :--- | :--- |
| `ps` RSS（MiB） | 377.4 | 429.9 | 343.1 |
| 物理占用（MB） | 287.5 | 328.3 | 242.8 |
| 映射文件：脏页 / 干净页（MB） | 12 / 22 | 64 / 33 | 64 / 32 |
| JVM 堆等匿名页（MB） | 146 | 134 | 61 |
| malloc 小块分配（MB） | 106 | 104 | 94 |

- AOT 缓存以文件映射进入进程，其中读写的区域被访问后成为私有脏页：映射文件的脏页从 12 MB 升到 64 MB。这是 AOT 的真实内存代价，部分被堆占用的下降抵消。
- C2 参数让堆在空闲时收缩（匿名页 146 MB 降到 61 MB），所以 E2 的物理占用反而最低。
- RSS 比物理占用高约 90–100 MB，差额主要是系统库的共享只读代码页。

## 打包体积与模块裁剪明细表

体积按文件字节数统计：单文件取文件大小，目录取其中所有文件大小之和，不含文件系统的块开销。括号里的 MB 是十进制单位，与 Finder 显示的数字一致。

| 产物 | 体积 |
| :--- | :--- |
| `ani-rss-plain.jar` | 59,201,099 字节（56.5 MiB） |
| `ani-rss-haru.jar`（fat JAR） | 59,262,703 字节（56.5 MiB） |
| 解压布局（应用 JAR 1.7 MiB + 113 个依赖 JAR） | 56.3 MiB |
| 完整 Liberica JDK 25（`Contents/Home`） | 451.3 MiB，69 个模块 |
| `jlink` 运行时，只给 `jdeps --print-module-deps` 的输出 | 66.8 MiB（18 个显式模块，镜像内 24 个） |
| `jlink` 运行时，本文的最终清单 | 80.1 MiB（30 个显式模块，镜像内 33 个） |
| 同上，加 `--include-locales=en,zh-CN,zh-Hans` | 70.3 MiB |
| AOT 缓存（解压布局训练） | 84,967,424 字节（81.0 MiB） |
| AOT 缓存（打包产物训练） | 83,181,568 字节（79.3 MiB） |
| `ani-rss.app`（应用 56.3 MiB + 运行时 79.2 MiB） | 136.1 MiB（142.7 MB） |
| `ani-rss.app` 加 AOT 缓存（E2） | 215.4 MiB |
| `ani-rss-3.3.3.dmg`（UDZO，不含 AOT） | 110,810,329 字节（105.7 MiB，110.8 MB） |

`jlink` 命令：`jlink --strip-debug --no-man-pages --no-header-files --compress=zip-6 --add-modules <清单> --output runtime`。

| 来源 | 模块 | 数量 |
| :--- | :--- | :--- |
| 静态分析可见 | `java.base`, `java.compiler`, `java.datatransfer`, `java.desktop`, `java.instrument`, `java.logging`, `java.management`, `java.naming`, `java.net.http`, `java.prefs`, `java.scripting`, `java.security.jgss`, `java.security.sasl`, `java.sql`, `java.xml`, `jdk.attach`, `jdk.httpserver`, `jdk.jdi`, `jdk.jfr`, `jdk.management`, `jdk.unsupported` | 21 |
| 只在运行时出现 | `java.smartcardio`, `java.xml.crypto`, `jdk.charsets`, `jdk.crypto.cryptoki`, `jdk.internal.le`, `jdk.localedata`, `jdk.management.jfr`, `jdk.net`, `jdk.security.jgss` | 9 |
| `jlink` 自动带入的传递依赖 | `java.transaction.xa`, `jdk.internal.jvmstat`, `jdk.jdwp.agent` | 3 |

最终清单是前两行的并集，共 30 个模块。用这份运行时启动应用达到 HTTP 200、静置 60 秒：日志里没有 ERROR 和异常，告警的种类与完整 JDK 下一致。

三个探针说明了"跑通"不够：

| 运行时 | 中文长日期 | GBK / Big5 / EUC-JP | 访问 EC 证书站点 |
| :--- | :--- | :--- | :--- |
| 完整 JDK | `2026年12月5日星期六` | 支持 | TLS 1.3 握手成功 |
| 只用 `jdeps` 输出 | `2026 Dec 5, Sat` | 不支持 | TLS 1.3 握手成功 |
| 最终清单 | `2026年12月5日星期六` | 支持 | TLS 1.3 握手成功 |
| 最终清单 + `--include-locales=en,zh-CN,zh-Hans` | `2026年12月5日星期六` | 支持 | TLS 1.3 握手成功 |

- 只用 `jdeps` 输出的运行时也能把应用启动到 HTTP 200（2333 ms），没有任何报错，但中文日期格式退化为英文样式，三个扩展字符集不可用。
- `--include-locales=en,zh-CN` 带不回中文数据（结果仍是 `2026 Dec 5, Sat`），要加上书写系统标签 `zh-Hans`。
- 交接时预期要补的 `jdk.crypto.ec` 在这个 JDK 上不需要：不含该模块的运行时里，`Security.getProviders()` 仍然列出 `SunEC`，EC、XDH、Ed25519 都可用。

## 实测踩坑与对 v0.1.1 `haru build` 的设计输入

### `jdeps` 在真实依赖上不能直接用

- 交接给的命令对解压后的 114 个 JAR 直接报错：`Module io.modelcontextprotocol.sdk.mcp.core not found, required by io.modelcontextprotocol.sdk.mcp`。`--ignore-missing-deps` 管不了模块描述符里的 `requires`。113 个依赖里有 26 个在根目录带 `module-info.class`，另有 14 个只在 `META-INF/versions` 里带。
- 把模块化 JAR 挪到 `--class-path` 上仍然报错（换成 `com.networknt.schema`）；逐个分析 26 个模块化 JAR，有 12 个失败。
- 可行的做法是解包扫描：把应用类和所有依赖解到同一个目录，删掉 `module-info.class`，再对这个目录执行 `jdeps`。约 8 秒完成，零报错。
- `--print-module-deps` 输出的是归约后的清单。本例中它省略的 `java.logging`、`java.xml`、`java.management`、`java.datatransfer` 由 `jlink` 的传递解析自动补上（镜像内 24 个，多于显式给出的 18 个）。清单以 `runtime/bin/java --list-modules` 的结果为准。
- 设计输入：`haru build` 不要把 `jdeps --print-module-deps` 的输出直接当作最终模块清单。

### 静态分析看不到的模块，靠实跑加探针补

- 模块清单的来源是三者取并集：解包扫描的静态结果；一次 60 秒代表性运行里实际加载的类所在的模块（`-Xlog:class+load=info`，共 12066 个类，涉及 22 个 JDK 模块）；探针的结果。
- 运行时出现的模块里有 9 个不在静态结果中。影响已实测的是 `jdk.localedata`（中文日期格式）和 `jdk.charsets`（GBK 等字符集）。其余 7 个这次只确认"被加载过"，没有逐个验证缺失后的后果。
- `jdk.jshell` 在运行时只加载了一个服务提供者探测类，纳入会连带 `jdk.compiler`，最终清单不含它。
- 设计输入：`haru build` 生成运行时后要跑探针，至少覆盖 locale 数据和字符集。面向中文用户裁剪 locale 时，选择器要带 `zh-Hans`。

### AOT 缓存

- 解压布局可以直接做训练和回放。Spring Boot 4.2 的 `tools extract` 产出的应用 JAR 不带 loader，manifest 是 `Main-Class: ani.rss.AniRssApplication` 加相对路径的 `Class-Path`。
- 用一步式 `-XX:AOTCacheOutput=<文件>` 训练即可。训练运行用 `SIGTERM` 结束时也会写出缓存。回放用 `-XX:AOTCache=<文件>`，以 `-Xlog:aot=info` 输出的 `Opened AOT cache` 作为加载证据；本文的回放全部加载成功，没有告警。
- 训练运行比正常运行慢（HTTP 200 约 2.4–2.5 秒）。转储时有 8 个 spring-core 的类报 `cannot be archived because it was not defined from ... as claimed`，不影响使用，原因没有分析。
- 体积与内存是代价：缓存约 80 MiB，与运行时相当；它让 RSS 高出约 49 MiB（见内存构成）。
- GC 不需要与训练时一致：G1 训练的缓存用 `-XX:+UseSerialGC` 回放，日志没有告警。压缩指针等其他配置是否必须一致，这次没有做反例测试。
- 不含 `jdk.jlink` 的裁剪运行时也能生成缓存，所以可以用打包产物本身做训练。
- 缓存失效时 JVM 不退出，而是静默退化成无 AOT 启动，只在 `-Xlog:aot` 里留下 `timestamp has changed`、`shared class paths mismatch`。设计输入：`haru build` 要在打包后核验缓存确实加载。
- 缓存校验的是依赖 JAR 的名称、大小和修改时间，与绝对路径无关（把镜像连同时间戳复制到另一个路径，缓存照常加载）。

### `jpackage`

- `--java-options '-XstartOnFirstThread' --java-options '--enable-native-access=ALL-UNNAMED'` 可以封装进启动器，产物直接启动，命令行上不带任何 JVM 参数。bundle 标识的选项名是 `--mac-package-identifier`。
- **`jpackage` 复制 JAR 时不保留修改时间**。把缓存放进输入目录再打一次包，JAR 的修改时间变了，缓存随之失效，回放静默退化成无 AOT 启动。可行的流程是：打包，用打包产物训练，把缓存文件放进镜像；不要带着缓存重新打包。
- 启动器配置文件 `Contents/app/<name>.cfg` 在签名封装之内。注入缓存文件、修改配置之后，`codesign --verify --deep --strict` 报 `file added` 与 `file modified`。设计输入：签名必须是 `haru build` 的最后一步。
- 本次测试里启动器没有读取 `JAVA_OPTS` 环境变量（设置后没有生效）。经启动器做训练时，训练参数写进了配置文件。
- 签名现状：不指定 `--mac-sign` 时，`jpackage` 产出 ad-hoc 签名（`Signature=adhoc`，无团队标识）。本机 `codesign --verify` 通过，应用可以运行；`spctl -a -t exec` 的结果是 `rejected`。按这个评估结果，下载到其他机器的副本会被 Gatekeeper 拦截（这次没有在另一台机器上验证）。Developer ID 签名与公证这次没有条件测试。

### 其他

- 本次测试开始时，本地 Maven 仓库里 2026-12-04 安装的 `haruhikage-spring-boot-starter` 比 `HEAD` 旧（7 个类里有 2 个不同）。重装之后才构建基准用的 JAR。做基准前要重新 `mvn install`。
- 这台机器的 `~/.mavenrc` 让没有 `.java-version` 的目录回落到 JDK 21。在仓库外构建时，要加 `MAVEN_SKIP_RC=1` 并显式指定 JDK 25。

## 顺带发现：`window created` 日志会丢失

这不是打包问题，也没有在本次任务里修改框架代码，需要单独决定是否处理。

- 现象：5 次 AOT 训练运行的输出里都没有 `haruhikage: window created` 这一行，而窗口确实创建了（WebKit 辅助进程都在，页面加载了），也没有任何错误日志。
- 机制：Spring Boot 4.2.0 的 `LogbackLoggingSystem.beforeInitialize()` 往 logback 加一个 `TurboFilter`，它的 `decide()` 无条件返回 `DENY`，直到日志系统初始化完成才移除。这期间所有线程经 logback 的日志都会被丢弃。Spring Boot 自己的早期日志仍然可见（下文的复现里，`No active profile set` 与 `Starting AniRssApplication` 在同一毫秒输出），haruhikage 在 UI 主线程上打的这条日志没有这样的保护。
- 正常模式下窗口在这段时间之后创建，所以通常能看到。训练模式让主线程变慢，窗口创建落进了这个区间。
- 复现（不依赖 AOT）：用一个命名管道当作 Spring 的附加配置文件，把配置读取拖慢 6 秒。结果同样是窗口存在、日志行缺失、无错误。
- 影响：功能不受影响。[ani-rss.md](./ani-rss.md) 用这一行作为"启动后出现原生窗口"的证据，`haru dev` 或 `haru build` 若依赖这一行判断启动顺序，结果不可靠。

## 复现步骤

以下 `$BENCH` 表示仓库外的临时目录。

1. 在 haruhikage 仓库执行 `mvn install`，确认本地 Maven 仓库里的模块与 `HEAD` 一致。
2. 把上游 ani-rss 克隆到 `$BENCH`，切到上文的目标提交，执行 `mvn package -DskipTests`，把产物另存为 `ani-rss-plain.jar`。
3. 按 [ani-rss.md](./ani-rss.md) 的两处 diff 改造后重新构建，另存为 `ani-rss-haru.jar`。
4. 解压：`java -Djarmode=tools -jar ani-rss-haru.jar extract --destination extracted-haru`。
5. 按上文各配置的命令逐个启动。每次用空的 `--config` 目录和隔离的 `HOME`，在首个 HTTP 200 之后静置 20 秒采样，再以 `SIGTERM` 结束并确认端口释放。
6. AOT：训练时加 `-XX:AOTCacheOutput=$BENCH/app.aot`，回放时换成 `-XX:AOTCache=$BENCH/app.aot -Xlog:aot=info`。
7. 模块清单：解包后执行 `jdeps --ignore-missing-deps --multi-release 25 --list-deps <目录>`，与一次带 `-Xlog:class+load=info` 的运行结果取并集。
8. 打包：`jlink` 生成运行时，再执行 `jpackage --type app-image` 与 `--type dmg`，通过 `--runtime-image`、`--input`、`--main-jar`、`--java-options`、`--mac-package-identifier` 指定内容。
