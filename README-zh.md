<h1 align="center">lkrequest-java</h1>

<p align="center">
  <strong>基于 Rust、可在字节级控制 TLS / HTTP/2 / HTTP/3 指纹的 Java HTTP 客户端。</strong>
</p>

<p align="center">
  浏览器预设 · 代理与连接池 · HTTP/3 · 同步与异步 · Java FFM，无需 JNI
</p>

<p align="center">
  <a href="https://github.com/EZXLabs/lkrequest-java/actions/workflows/ci.yml"><img alt="CI" src="https://img.shields.io/github/actions/workflow/status/EZXLabs/lkrequest-java/ci.yml?branch=main&style=flat-square&label=CI"></a>
  <a href="https://central.sonatype.com/artifact/com.ezxlabs/lkrequest"><img alt="Maven Central" src="https://img.shields.io/maven-central/v/com.ezxlabs/lkrequest?style=flat-square&logo=apachemaven&label=Maven%20Central"></a>
  <img alt="Java 22 or later" src="https://img.shields.io/badge/java-%E2%89%A5%2022-ED8B00?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="Powered by Rust" src="https://img.shields.io/badge/powered%20by-Rust-CE422B?style=flat-square&logo=rust&logoColor=white">
  <img alt="Platforms: Linux, macOS and Windows" src="https://img.shields.io/badge/platform-linux%20%7C%20macos%20%7C%20windows-lightgrey?style=flat-square">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/badge/license-Apache--2.0-blue?style=flat-square"></a>
</p>

<p align="center">
  <a href="#安装">安装</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#用法">用法</a> ·
  <a href="src/main/java/com/ezxlabs/lkrequest/examples">示例</a> ·
  <a href="CHANGELOG.md">更新日志</a> ·
  <a href="README.md">English</a>
</p>

[`lkrequest`](https://github.com/EZXLabs/lkrequest-rs)（一个支持**字节级 TLS / HTTP2 / HTTP3(QUIC) 指纹控制**的 Rust HTTP 客户端）的 **Java 绑定库**，基于 Java Panama / FFM（`java.lang.foreign`，JEP 454）实现。

用于浏览器指纹模拟、反检测研究与网页抓取——让 Java 也能精确复刻真实浏览器的 TLS ClientHello、HTTP/2 SETTINGS、QUIC 传输参数与请求头顺序。

---

## ⚠️ 环境要求

| 项 | 要求 |
|---|---|
| **JDK 最低版本** | **Java 22**。本库以 `release 22` 编译，且 FFM 在 JDK 22 才定稿（JEP 454），**低于 22 无法运行**。 |
| 推荐版本 | **JDK 25**（开发与测试所用；22/23/24/25+ 均可运行） |
| **启动参数** | 必须加 `--enable-native-access=ALL-UNNAMED`（见 [注意事项](#注意事项)） |
| 构建工具 | Maven |

---

## 特性

- **浏览器指纹预设** — Chrome / Firefox / Safari 的 TLS + HTTP/2 指纹，按名字选用（`Client.create("chrome_150")`）；`Client.createDefault()` 使用 `chrome_155`；`LkPreset.names()` 列出当前库支持的 preset
- **指纹随机化** — 每连接的 TLS 扩展顺序抖动（漂移 JA3、仍是真实浏览器）；跨层合成指纹需 `synthetic-fp` 特性的库
- **自定义 profile** — `LkPreset.exportJson()` 把 preset 导出为完整的 profile bundle，改不改都可以再用 `presetJson()` / `presetFile()` 加载回来（bundle 被拒时 `LkException.presetError()` 给出原因）；`tlsProfileJson()` / `h2ProfileJson()` / `quicTlsProfileJson()` 单独替换某一层；`LkPreset.extractTlsProfile()` 把抓到的 ClientHello 转成可编辑的 TLS profile
- **同步 + 异步** — 每个请求都有 `send()` 与 `sendAsync()`（`CompletableFuture`，底层虚拟线程阻塞等待，`cancel(true)` 真正中止在途请求）
- **流式响应** — `sendStreaming()` / `readAsync()` 分块读取大响应，`abort()` 主动中断
- **HTTP/2 与 HTTP/3(QUIC)** — Alt-Svc 自动升级、`http3Only()` / `http3WithFallback()`、H3 头序控制（QUIC 需 `quic-h3` 特性的库）
- **连接池** — `SessionPool` / `ProxyPool`：代理轮换（轮询 / 随机）、健康检查、坏代理熔断、动态 `ProxyProvider`
- **Cookie 管理** — Session / Request / Response 三级，含属性设置、完整属性读取（`CookieInfo`：domain、path、Secure、HttpOnly、SameSite、过期时间）与按请求覆盖
- **Multipart 上传** — 文本 + 文件分块
- **重试策略** — 固定间隔 / 指数退避（可加抖动）
- **超时与重发** — 分阶段超时、总超时与响应读空闲超时，每一项都能关闭（长连接流用 `disableTimeoutTotal()`）；连接被关闭后重发（`retryOnConnectionClose`）与 HTTP/2 回退 HTTP/1.1（`fallbackH2ToH1`）需显式开启
- **尝试上限与摘要** — 在 Client / Session / Request 三级限制一个请求能新建多少连接（`connectAttemptLimit`）、能重发几次（`extraHttpAttemptLimit`）；`attemptSummary()` 报告请求实际做了什么
- **代理** — HTTP CONNECT / SOCKS5（含鉴权），可按 Client / Session / Request 分层设置；`ProxyConfig` 承载 URL 表达不了的凭据（`Preshared` / `PrivateToken` 等静态 HTTP 鉴权方案，经 `Proxy-Authorization` 或 `Authorization` 发送）
- **MASQUE 代理（实验性）** — `masque://`（RFC 9298 CONNECT-UDP）经 HTTP/3 代理隧道承载 QUIC/HTTP3，用 `MasqueConfig` 配置；需以 `masque` 特性构建的库
- **自定义 DNS** — 预置解析器（System / Google / Cloudflare / Quad9），或自定义 `DnsResolver` 回调；其中 DoH 预置需以 `doh` 特性构建的库
- **SOCKS5 UDP 探测** — `socks5UdpProbe()` 检测 UDP ASSOCIATE 支持（用于 QUIC-over-SOCKS5）
- **自动解压** — gzip / br / deflate / zstd，可经 `AcceptEncoding` 控制
- **证书管理** — 自定义 CA、关闭校验、系统证书、ECH、TLS keylog、TLS 会话缓存（`tlsSessionCache` / `tlsSessionCacheTtl`）；Trust Anchor Identifiers 协商（`trustAnchorPolicy` / `addTrustAnchorBinding`），每条 TLS 连接的协商结果见 `diagnostics().trustAnchor()`
- **头 / Cookie 顺序** — Client / Session / Request 三级可配；`h2PriorityWeight()` 可单独覆盖某个请求的 HTTP/2 HEADERS 优先级权重；`http1TitleCaseHeaders(false)` 让 HTTP/1.1 头名改用小写（默认 Title-Case）
- **连接预热** — `preconnect()` / `preconnectAsync()` 提前建连降低首包延迟
- **请求诊断** — `diagnostics()` 以 `RequestDiagnostics` 返回每请求分阶段耗时（DNS / TCP / TLS / QUIC / TTFB / total）与连接信息
- **运行时指标** — `LkMetrics.snapshot()` 拉取进程级字节 / 连接 / 请求计数（真实计数需 `telemetry` 特性的库）
- **类型化错误** — `LkException` 携带错误码、阶段、可重试标志、HTTP 状态与诊断
- **句柄自管理** — 所有 native 句柄实现 `AutoCloseable`（try-with-resources 显式释放）+ Cleaner 兜底（忘记 close 时 GC 回收），`close()` 幂等

---

## 安装

Maven：

```xml
<dependency>
    <groupId>com.ezxlabs</groupId>
    <artifactId>lkrequest</artifactId>
    <version>0.1.1</version>
</dependency>
```

Gradle（Kotlin DSL）：

```kotlin
implementation("com.ezxlabs:lkrequest:0.1.1")
```

---

## 快速开始

最小 GET —— 所有句柄都用 try-with-resources 显式关闭：

```java
import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.Session;
import com.ezxlabs.lkrequest.Response;

try (Client client = Client.createDefault();
     Session session = client.newSession();
     Response resp = session.get("https://example.com/").send()) {

    System.out.println(resp.status());              // 200
    System.out.println(resp.negotiatedVersion());   // HTTP_2
    System.out.println(resp.text());
}
```

带指纹预设的 POST JSON：

```java
try (Client client = Client.create("chrome_150");
     Session session = client.newSession();
     Response resp = session.post("https://httpbin.org/post")
             .header("x-demo", "lkrequest")
             .query("from", "readme")
             .json("{\"name\":\"Zero\",\"lang\":\"java\"}")
             .send()) {

    resp.errorForStatus();          // 4xx/5xx 抛 LkException，否则返回自身
    System.out.println(resp.text());
}
```

---

## 用法

### 构建与发送请求

```java
try (Response resp = session.post("https://httpbin.org/post")
        .header("accept", "application/json")
        .query("page", "1")
        .bearerAuth("my-token")          // 或 .basicAuth(user, pass)
        .json("{\"hello\":\"world\"}")    // 或 .text(...) / .body(bytes) / .form(map)
        .timeout(Duration.ofSeconds(10))
        .send()) {

    System.out.println(resp.status() + " " + resp.firstHeader("content-type").orElse(""));
}
```

### 自定义 Client

`ClientBuilder` 是链式构建器：

```java
try (Client client = Client.builder()
        .preset("chrome_150")
        .verify(true)
        .useNativeCerts(true)
        .addDefaultHeader("accept-language", "en-US,en;q=0.9")
        .timeoutTotal(Duration.ofSeconds(30))
        .maxConnectionsPerSession(16)
        .fallbackH2ToH1(true)
        .build()) {
    // ...
}
```

### Session 配置与重试

```java
try (Session session = new SessionBuilder(client)
        .proxy("socks5://user:pass@host:1080")
        .maxRedirects(5)
        .http2Only()                      // 或 http3WithFallback() / http3Only() ...
        .defaultAcceptEncoding(AcceptEncoding.GZIP, AcceptEncoding.BR)
        .retryExponential(3, Duration.ofMillis(50), Duration.ofMillis(500), true)
        .build()) {                       // 或 retryFixed(2, Duration.ofMillis(100))
    // ...
}
```

### 尝试上限与摘要

连接池里的连接被关闭后重发请求默认是关闭的。开启后，尝试上限按请求限制重发次数；Session 与 Request 继承上一级的上限，只能收紧不能放宽。

```java
try (Client client = Client.builder()
        .retryOnConnectionClose(true)       // 允许在池中连接被关闭后重发
        .extraHttpAttemptLimit(2)           // ……每个请求最多重发两次
        .connectAttemptLimit(3)             // 每个请求最多新建三条 TCP/QUIC 连接
        .build();
     Session session = client.newSession();
     Response resp = session.get(url).attemptSummary(true).send()) {
    AttemptSummary summary = resp.attemptSummary().orElseThrow();
    System.out.println(summary.httpSubmissions() + " 次发送，" + summary.connectInitiations() + " 条新连接");
}
```

失败的请求在 `LkException.attemptSummary()` 里带着摘要，其中 `denialReason()` 说明为什么没有重发。

### Cookie

```java
session.setCookie("https://example.com", "token", "abc123");
Optional<String> token = session.getCookie("https://example.com", "token");

// 带属性读取：domain / path / Secure / HttpOnly / SameSite / 过期时间
List<CookieInfo> sent = session.getCookiesWithAttrs("https://example.com/"); // 会发往该 URL 的 cookie
List<CookieInfo> all = session.getAllCookies();                               // 整个 jar，跨所有域名
for (CookieInfo c : all) {
    System.out.println(c.name() + " @ " + c.domain().orElse("-") + c.path()
            + c.expires().map(e -> "，过期时间 " + e).orElse("，会话 cookie"));
}

// 按请求覆盖 jar 中的值
session.get(url).cookieOverride("token", "fresh-value").send();
```

### Multipart 上传

```java
MultipartBody mp = MultipartBody.builder()
        .text("title", "report")
        .file("document", "report.pdf", "application/pdf", pdfBytes)
        .build();

try (Response resp = session.post("https://example.com/upload").multipart(mp).send()) {
    // ...
}
```

### 流式响应

`StreamingResponse` 分块读取；`read()` 自然读完返回 `null`，`abort()`/`close()` 之后再 `read()` 抛 `STREAM_CLOSED`（不是 EOF）。

```java
try (StreamingResponse stream = session.get("https://example.com/large-file").sendStreaming()) {
    byte[] chunk;
    while ((chunk = stream.read()) != null) {
        process(chunk);
    }
}
```

总超时（默认 120 秒）也覆盖读取响应体的时间。长时间下载或 server-sent events 应关掉总超时，改为限制每次读取的等待时间：

```java
client = Client.builder().disableTimeoutTotal().timeoutReadIdle(Duration.ofSeconds(30)).build();
```

### 异步与取消

`sendAsync()` 立即返回 `CompletableFuture`，底层由一根虚拟线程阻塞等待；`cancel(true)` 会传播到 native 真正中止请求。

```java
List<CompletableFuture<String>> futures = urls.stream()
        .map(url -> session.get(url).sendAsync()
                .handle((resp, ex) -> {
                    if (ex != null) return url + " → 失败";
                    try (resp) { return url + " → " + resp.status(); }
                }))
        .toList();

CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
```

还有 `sendStreamingAsync()`、`preconnectAsync()`、`SessionPool`/`ProxyPool.acquireAsync()`、`readAsync()`。

### 代理

```java
// 单代理：Session 级 or 请求级
session = new SessionBuilder(client).proxy("http://user:pass@proxy:8080").build();
session.get(url).proxy("socks5://other:1080").send();   // 按请求覆盖

// 代理池：轮换 URL、标记坏代理
try (ProxyPool pool = new ProxyPoolBuilder()
        .addProxies(List.of("socks5://p1:1080", "http://p2:8080"))
        .rotation(RotationStrategy.ROUND_ROBIN)
        .build();
     ProxyGuard guard = pool.acquire()) {
    String proxyUrl = guard.url();
}

// 会话池：每个 session 绑定不同代理
try (SessionPool sp = new SessionPoolBuilder(client)
        .addProxy("http://p1:8080")
        .maxSessions(8)
        .build();
     SessionPoolGuard g = sp.acquire();
     Response resp = g.requestNew("GET", "https://example.com").send()) {
    // guard 关闭即归还；sp.markBad(g) 之后关闭则直接丢弃该会话
}
```

动态代理来源：实现 `ProxyProvider` 接口，传给 `ProxyPoolBuilder.provider(...)` 或 `SessionPoolBuilder.provider(...)`。

URL 表达不了的凭据走 `ProxyConfig`。builder 会复制它，所以仍需自行关闭：

```java
try (ProxyConfig proxy = ProxyConfig.parse("http://proxy.example:8080")
        .httpAuth("Preshared", "my-psk")                   // 或 .userPass(user, pass)
        .authHeader(ProxyAuthHeader.PROXY_AUTHORIZATION);  // 或 AUTHORIZATION
     Session session = new SessionBuilder(client).proxy(proxy).build()) {
    // ProxyPoolBuilder.addProxy(proxy) 同样接受
}

// ProxyPool.markBad 要的是代理的 identity，不是 URL；每次调用计一次失败，
// 累计到 badProxyConfig(...) 的阈值（默认 3）才移出轮换
try (ProxyConfig p2 = ProxyConfig.parse("http://p2:8080")) {
    pool.markBad(p2.identity());
}
```

### QUIC / HTTP3

QUIC/H3 需要以 `quic-h3` 特性构建的 native 库；先用 `featureSupported` 探测：

```java
if (LkRequest.featureSupported("quic-h3")) {
    try (Session session = new SessionBuilder(client)
            .http3WithFallback()          // 优先 H3，失败回退 H2
            .build()) {
        // ...
    }
}
```

### MASQUE 代理（实验性）

`masque://` 代理（RFC 9298 CONNECT-UDP）经一条外层 HTTP/3 连接把 QUIC/HTTP3 送达目标，需以 `masque` 特性构建的 native 库。内置库未启用该特性，`new MasqueConfig()` 会直接抛异常——`featureSupported` 没有 `masque` 项，构造它就是探测手段。经此类代理的 HTTP/1.1、HTTP/2 请求会报代理错误，而不会改走直连。

```java
try (MasqueConfig masque = new MasqueConfig()
        .addCaCertsPem(privateCaPem)       // 只作用于到代理这一跳的信任锚
        .useNativeCerts(false);
     ProxyConfig proxy = ProxyConfig.parse("masque://proxy.example");
     Client client = Client.builder().masque(masque).build();
     Session session = new SessionBuilder(client).proxy(proxy).http3Only().build()) {
    // ...
}
```

健康检查默认跳过 MASQUE 代理；需要为池配置 `masqueTunnelProbe(masque)`（须同时配 `healthCheck(...)`）才会真实探测。

### 自定义 DNS

```java
// 预置解析器
client = Client.builder().dns(DnsConfig.CLOUDFLARE).build();
// 或指定地址： .dnsCustom("1.1.1.1:53")
// 或自定义回调： .dnsResolver(myResolver)   // 实现 DnsResolver 接口
```

> ⚠️ `DnsConfig.GOOGLE_HTTPS` / `CLOUDFLARE_HTTPS` / `QUAD9_HTTPS`（DNS over HTTPS）需以 `doh` 特性构建的 native 库。内置库未启用，且 native 侧无法报错：这三个值会静默改用其他解析器。请改用 `dnsCustom(...)` 或 `DnsResolver`。

### 指纹随机化

```java
// EXTENSION_ORDER 始终可用：每连接抖动扩展顺序，漂移 JA3 但仍是真实浏览器
client = Client.builder()
        .preset("chrome_150")
        .randomize(RandomizeMode.EXTENSION_ORDER, /* layers 位掩码 */ -1)
        .build();
```

`RandomizeMode.RECOMBINE` / `FULL` 合成非浏览器指纹（用于黑名单模型的目标），需以 `synthetic-fp` 特性构建的库，否则 `build()` 报错。

### 自定义 profile

```java
String bundle = LkPreset.exportJson("chrome_158");   // preset 的所有层，一个 JSON 文档
// ……修改它，或存成文件……
try (Client custom = Client.builder().presetJson(bundle).build()) {   // 或 presetFile(path)
    // ...
} catch (LkException e) {
    e.presetError().ifPresent(err -> System.out.println(err.code() + " at " + err.path()));
}
```

`tlsProfileJson()`、`h2ProfileJson()`、`quicTlsProfileJson()` 用 `fingerprintInfoJson()` 报告的格式单独替换某一层。改过的字段本身并不能让流量与真实浏览器一致。

也可以从真实握手出发，离线地从抓到的一个 ClientHello 中提取 TLS profile：

```java
byte[] clientHello = ...;   // 一个 ClientHello：握手消息本身或承载它的完整 TLS 记录，不接受 PCAP 文件
TlsProfileExtraction extraction = LkPreset.extractTlsProfile("captured", clientHello);
extraction.requiresReview().forEach(note -> System.out.println(note.field() + ": " + note.reason()));
try (Client client = Client.builder().tlsProfileJson(extraction.profileJson()).build()) {
    // ...
}
```

提取出的 profile 每次连接都按抓到的顺序发送抓到的扩展。`requiresReview()` 列出一次抓包无法确定的内容，比如扩展是否乱序、padding 和 ECH；`observedJson()` 保留抓到时的原始字段。请抓取连向域名的连接：发往 IP 地址的 ClientHello 没有 `server_name` 扩展，从它提取的 profile 也没有。逐字节镜像抓到的 ClientHello 无法通过 C ABI 使用。

### 证书管理

```java
client = Client.builder()
        .addCaCertFile("/path/to/ca.pem")   // 或 addCaCertPem(pemBytes)
        .useNativeCerts(true)               // 使用系统证书
        .verify(false)                      // 关闭校验（仅开发）
        .echConfig(echBytes)                // ECH
        .keylogFile("/tmp/keylog.txt")      // TLS keylog
        .tlsSessionCacheTtl(Duration.ofMinutes(10))   // 会话可恢复 10 分钟；tlsSessionCache(false) 关闭缓存
        .build();

// Trust Anchor Identifiers（TLS 1.3）：保留 preset 的 ID 列表，允许一次恢复连接（需开启证书校验）
client = Client.builder()
        .trustAnchorPolicy(TrustAnchorAdvertisement.PROFILE, TrustAnchorRecovery.ONCE)
        .build();
```

### 日志

两种模式二选一。native 侧只装一个全局 subscriber，所以是进程内**全局一次性**：先装上的生效，之后再调（无论哪个模式）都抛 `IllegalStateException`。

```java
// 转发到 Java 回调
LkLog.initCallback(LogLevel.INFO, (level, target, msg) ->
        System.out.printf("[%s] %s: %s%n", level, target, msg));

// 或者让 native 直接写文件（不存在则创建，存在则追加；父目录需已存在）
LkLog.initFile(LogLevel.INFO, "/tmp/lkrequest.log");
```

### 诊断与指标

```java
try (Response resp = session.get("https://example.com").send()) {
    RequestDiagnostics diag = resp.diagnostics();   // 未发生的阶段为空 Optional
    System.out.println(diag.tls().map(Duration::toMillis).orElse(0L) + " ms TLS，" + diag.protocol().orElse("?"));
}

// 进程级运行时计数（真实值需 telemetry 特性的库，否则恒 0）
LkMetrics.Snapshot snap = LkMetrics.snapshot();
```

### 错误处理

```java
try (Response resp = session.get(url).send()) {
    resp.errorForStatus();                 // 4xx/5xx 抛 LkException
} catch (LkException e) {
    System.out.println(e.errorCode());     // LkErrorCode
    System.out.println(e.phase());         // LkPhase
    System.out.println(e.isRetryable());
}
```

---

## 工作原理

```text
你的代码
   │  Client · Session · Request · Response · 连接池   惯用的 Java API
   ▼
lkrequest-java（本库）
   │  Java FFM 下调与上调（JEP 454）                  
   ▼
lkrequest-ffi（内置 native 库）
   │  稳定的 C ABI                                    
   ▼
lkrequest-rs                                          TLS · HTTP/2 · HTTP/3 与 QUIC
                                                      代理 · DNS · Cookie
```

请求运行在 native 库的异步运行时上：`send()` 阻塞调用线程直到响应就绪，`sendAsync()` 立即返回 `CompletableFuture`。线上发出的字节由 Rust 库决定，所以新的浏览器预设会先在 Rust 库落地，再随下一次 native 库更新进入本库。

## 注意事项

- **预设只决定指纹，不决定请求头的值。** `User-Agent`、`Accept-Language` 等浏览器会发的头要自己设置，并与预设保持一致。
- **只有 Chrome 预设支持 HTTP/3。** Firefox 与 Safari 预设不带 QUIC 参数，始终走 TCP。
- **不允许就不重发、不降级。** 池中连接在收到响应前被关闭时请求直接失败，除非 `retryOnConnectionClose(true)`；HTTP/2 只有在 `fallbackH2ToH1(true)` 时才回退 HTTP/1.1。
- **总超时包含读取响应体。** 默认 120 秒，流式响应体的读取也计算在内；长连接流用 `disableTimeoutTotal()` 关掉。
- **必须开启 native 访问。** 运行时加上 `--enable-native-access=ALL-UNNAMED`；JDK 24 及以后不加会告警。放在模块路径上时改为指定模块名：`--enable-native-access=com.ezxlabs.lkrequest`。
- **沿用你项目里的 Jackson 版本。** 本库内部用 `jackson-databind` 读取 native 返回的 JSON，但 API 中不暴露 Jackson 类型，构建解析到哪个 2.x 版本就用哪个；已测试 2.10 到 2.21。
- **回调运行在 native 线程上。** `DnsResolver`、`ProxyProvider` 与日志处理器在请求等待期间运行于 native 运行时：要尽快返回，不要阻塞，也不要抛异常。
- **内置库以 `quic-h3` 与 `synthetic-fp` 特性构建。** MASQUE 代理、DNS-over-HTTPS 预设与真实的运行时指标需要以 `masque`、`doh` 或 `telemetry` 构建的库，用 `lkrequest.library.path` 指向它即可。

---

## 构建与测试

```bash
mvn compile        # 编译（顺带把 resources/native 拷到 target/classes）
mvn test           # 在模块内跑测试（surefire 已开启 native 访问）
mvn install        # 装到本地仓库供其它项目依赖
```

两个测试开关（`pom.xml` 的 `<properties>`，可 `-D` 覆盖）：

| 属性 | 含义 | 缺省 |
|---|---|---|
| `lkrequest.library.path` | native 库**绝对路径**；留空则走 classpath 内置库。只有任何库都加载不了时，需 native 的测试才被 `Assumptions` **跳过**（纯逻辑测试仍跑） | 空 |
| `lkrequest.it.network` | 是否开启**联网集成测试** | 见 pom |

测试分三档：纯逻辑（恒跑）、native 无网络（库加载失败则跳过而非 fail）、联网（额外要求 `lkrequest.it.network=true`）。

---

## 贡献政策

目前暂不接受外部代码贡献或 Pull Request。

## 安全

请按 [SECURITY.md](SECURITY.md) 私下报告漏洞，该文件也说明了本项目的预期用途。

## License

Apache-2.0，见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。
