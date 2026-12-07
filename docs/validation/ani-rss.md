# ani-rss 端到端验证

结论：v0.1 在 ani-rss 上成立。把上游 ani-rss 的入口换成 `HaruSpring.run(...)` 并加上 starter 依赖之后，它作为单个 macOS 桌面应用运行：原生窗口内呈现 ani-rss 自己的 Web 界面，登录状态跨进程重启保留，关窗与 Dock 菜单退出都能让进程干净结束。验证中发现的问题都已分类记录（见"已知限制"和"ani-rss 自身的问题"），其中没有需要修改 `haruhikage-core` 或 `haruhikage-spring-boot-starter` 的缺陷。

## 环境

| 项目 | 值 |
| :--- | :--- |
| macOS | 27.2.1（arm64） |
| JDK | BellSoft Liberica 25.0.5.1 |
| Maven | 3.10.2 |

## 版本

| 项目 | 值 |
| :--- | :--- |
| ani-rss 上游提交 SHA | `22f98c03bd94192ed3f2f2a8c4658b8afc223579`（默认分支，提交说明 3.3.3） |
| ani-rss 版本 | 3.3.3 |
| ani-rss 的 Spring Boot 版本 | 4.2.0（`spring-boot-starter-parent`） |
| haruhikage 提交 SHA | v0.1 里程碑提交 |
| haruhikage 模块版本 | 0.1.0-SNAPSHOT（`mvn install` 安装到本地 Maven 仓库） |

## 前置条件

- 可以访问 GitHub（克隆上游仓库）和 Maven Central（构建依赖）。
- ani-rss 的前端模块（`ani-rss-ui`）通过 frontend-maven-plugin 在首次构建时下载 Node v26.12.1 和 pnpm 12.15.0，走 `pnpm install` 下载 npm 依赖。
- 构建与运行都需要 JDK 25。注意：如果你的机器用 jenv 且 `~/.mavenrc` 里有 `JAVA_HOME=$(jenv prefix)`，在没有 `.java-version` 文件的目录里 Maven 会回落到 jenv 全局版本。在克隆目录里执行 `jenv shell 25`（或放置 `.java-version` 文件）可以让构建使用 JDK 25。本次验证在临时克隆目录里用 `jenv shell 25` 构建，验证后未在克隆中留下任何文件。
- 网络受限时可以给克隆和构建配置代理；本次验证克隆经本机代理完成，构建本身（依赖已缓存后）无需代理。

## 步骤

以下 `$TMP` 表示仓库外的临时目录，验证后可整体删除。

### 1. 安装 haruhikage 模块

```sh
cd <haruhikage 任务 worktree>
mvn install
```

模块以 `0.1.0-SNAPSHOT` 安装进本地 Maven 仓库。本次验证运行成功（退出码 0）。

### 2. 克隆 ani-rss

```sh
mkdir -p "$TMP"
git clone https://github.com/wushuo894/ani-rss "$TMP/ani-rss"
git -C "$TMP/ani-rss" log -1 --format=%H
```

本次验证克隆到的提交 SHA 见"版本"一节。

### 3. 修改临时克隆

按"改动"一节的内容修改两处：

- `ani-rss-application/pom.xml`：加上 starter 依赖；
- `ani-rss-application/src/main/java/ani/rss/AniRssApplication.java`：入口换成 `HaruSpring.run(...)`。

这些改动不提交，只保留在克隆的工作区里。

### 4. 构建

```sh
cd "$TMP/ani-rss"
mvn package -DskipTests
```

产物是 `ani-rss-application/target/ani-rss.jar`（本次验证约 59 MB）。首次构建包含前端模块的 Node/pnpm 下载，本次验证经代理耗时 24 分 45 秒（其中前端 24 分 20 秒）；依赖缓存后的增量构建约 12 秒。

### 5. 运行

```sh
mkdir -p "$TMP/config" "$TMP/run"
cd "$TMP/run"
java -XstartOnFirstThread --enable-native-access=ALL-UNNAMED \
  -jar "$TMP/ani-rss/ani-rss-application/target/ani-rss.jar" \
  --config="$TMP/config"
```

- `--config=` 指定 ani-rss 的配置目录（它的入口类把 `--config=` 映射为 `CONFIG` 系统属性）；不带该参数时 ani-rss 会用 `~/ani-rss`。
- 两个 JVM 参数是桌面模式必需：`-XstartOnFirstThread` 让 AppKit 主循环占用线程 0，`--enable-native-access=ALL-UNNAMED` 允许 FFM 调用。
- ani-rss 在 `application.yaml` 里配置了显式的 `server.port: 7789` 和 `server.address: 0.0.0.0`，starter 尊重显式配置（Tomcat 监听 `0.0.0.0:7789`），窗口加载地址按本机回环地址计算。

## 改动

临时克隆的完整 diff（两处）：

```diff
diff --git a/ani-rss-application/pom.xml b/ani-rss-application/pom.xml
index b263fb9..7d99c2a 100644
--- a/ani-rss-application/pom.xml
+++ b/ani-rss-application/pom.xml
@@ -32,6 +32,11 @@
     </repositories>

     <dependencies>
+        <dependency>
+            <groupId>dev.haruhikage</groupId>
+            <artifactId>haruhikage-spring-boot-starter</artifactId>
+            <version>0.1.0-SNAPSHOT</version>
+        </dependency>
         <dependency>
             <groupId>org.mnode.ical4j</groupId>
             <artifactId>ical4j</artifactId>
diff --git a/ani-rss-application/src/main/java/ani/rss/AniRssApplication.java b/ani-rss-application/src/main/java/ani/rss/AniRssApplication.java
index 7f9c1ab..e954bb2 100644
--- a/ani-rss-application/src/main/java/ani/rss/AniRssApplication.java
+++ b/ani-rss-application/src/main/java/ani/rss/AniRssApplication.java
@@ -3,7 +3,7 @@ package ani.rss;
 import ani.rss.entity.Global;
 import cn.hutool.core.util.ObjectUtil;
 import cn.hutool.core.util.StrUtil;
-import org.springframework.boot.SpringApplication;
+import dev.haruhikage.spring.HaruSpring;
 import org.springframework.boot.autoconfigure.SpringBootApplication;
 import org.springframework.scheduling.annotation.EnableScheduling;

@@ -18,7 +18,8 @@ public class AniRssApplication {
     public static void main(String[] args) {
         Global.ARGS = List.of(ObjectUtil.defaultIfNull(args, new String[]{}));
         loadProperty();
-        SpringApplication.run(AniRssApplication.class, args);
+        HaruSpring.run(AniRssApplication.class, args,
+                builder -> builder.title("ani-rss").size(1280, 800));
     }

     public static void loadProperty() {
```

## 验收清单

| 验收项 | 结果 | 证据 |
| :--- | :--- | :--- |
| 记录三项版本信息 | 通过 | 见"版本"一节 |
| 临时克隆只有两处改动 | 通过 | `git diff` 只有上述两个文件 |
| 启动后出现原生窗口 | 通过 | 应用日志 `haruhikage: window created: ani-rss` |
| 窗口加载服务就绪事件报告的地址 | 通过 | 应用日志 `haruhikage: web application ready at http://127.0.0.1:7789/`（`WebServerInitializedEvent` 报告端口 7789，`0.0.0.0` 归一化为 `127.0.0.1`） |
| 用户确认：首次设置、登录、基本操作正常 | 通过 | 用户在对话中确认"基本操作正常"（2026-12-05） |
| 用户确认：进程重启后不需要重新登录 | 通过 | 用户在对话中确认"确实是已经登录的状态"（2026-12-05）；重启后日志没有任何"登录已失效" |
| 用户确认：外部链接在系统默认浏览器打开，窗口不跳转 | 通过 | 用户在对话中确认外链已测（2026-12-05） |
| 关闭窗口后进程结束、无残留 | 通过 | 用户关窗后日志出现 Tomcat 优雅关闭与 ani-rss 的"程序退出..."；`pgrep -fl ani-rss.jar` 无结果 |
| Dock 菜单退出后进程结束、无残留 | 通过 | 用户 Dock 右键退出后同一组日志证据；`pgrep -fl ani-rss.jar` 无结果 |
| 发现的问题都有处理结果 | 通过 | 见下两节；v0.1 范围内无需修复的缺陷 |
| `docs/validation/ani-rss.md` 存在、`AGENTS.md` 有索引 | 通过 | 本文档与 `AGENTS.md` 的 Docs 一节 |
| 本机已有的 ani-rss 克隆没有改动 | 通过 | 验证前后 `git -C <本机克隆> status --porcelain` 均为空 |
| 本仓库没有提交 ani-rss 代码或构建产物、任务 worktree 干净 | 通过 | 任务分支只含本文档与 `AGENTS.md` 索引；`git status` 干净 |

## 已知限制（属于后续阶段）

- **⌘Q 不退出应用**：v0.1 不创建应用菜单（NSMenu），⌘Q 等默认菜单快捷键没有宿主菜单项（⌘C/⌘V 等编辑快捷键预期也受影响，待输入框实测确认）。Dock 图标右键 → 退出可用，关窗按钮可用。框架内置默认应用菜单排在 v0.1.1，通用菜单 API 排在 v0.2。
- **下载类操作**：界面里通过 `window.open` 触发的下载（例如日志页的"下载日志"）没有专门处理，WebView 下载支持排在 v0.1.1。
- **应用内重启与自更新**：ani-rss 依赖退出码与外层循环实现重启和更新（基于 3.2.44 源码推断：重启和替换 JAR 后均调用 `System.exit(0)`，由外部脚本或监管进程重新拉起；本次验证的 3.3.3 因 GitHub API 返回 403 未实测）。单进程融合模式下没有外层监管进程，预期重启会退化为退出，自更新也会退化为退出。应用内重启（显式 API）排在 v0.2，基于 `haru build` 产物的签名自更新排在 v0.3。
- **登录状态依赖 WebView 的持久化存储**：token 存在 WebView `localStorage`，数据保存在系统默认的 WKWebView 数据存储里，不在 `--config` 目录。删除系统 WebView 数据或换用户账户后需要重新登录。
- **登录有效期默认 3 小时**：ani-rss 自己的配置（`loginEffectiveHours`），跨重启验证前把它调到了 24 小时。

## ani-rss 自身的问题

- **"禁止多端登录"开启时（默认开启），进程每次重启都会作废所有已登录会话**。`AuthUtil.verify` 要求 token 里的会话 ID 与进程内的会话 ID 严格相等，而开启该选项时每次启动生成新会话 ID。这不是桌面模式引入的行为，服务器部署重启也一样。解决方式是 ani-rss 自带的设置：设置 → 安全 → 取消"禁止多端登录"（本次验证已按此操作并复验通过）。另外注意：在该选项从开改为关之后，改动前签发的 token 仍然无效，需要重新登录一次。
- **版本更新检查失败**：`UpdateService` 请求 `https://api.github.com/repos/wushuo894/ani-rss/releases/latest` 返回 403（网络环境对 GitHub API 的限流），与本任务的改动无关。
