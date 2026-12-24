# Java Rust Dubbo Spring Boot

[English](README.md) | [Türkçe](README.tr.md)

[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](#requirements)
[![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3.2%2B-6db33f.svg)](#requirements)
[![Version 0.16.0](https://img.shields.io/badge/release-0.16.0-blue.svg)](RELEASE_NOTES.md)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-green.svg)](LICENSE)

**Reflection-free, Rust-backed Dubbo 2 (`dubbo://`) consumer and provider for Spring Boot 3.**

Write ordinary Spring beans and Java interfaces. At build time, the annotation processor generates typed clients, dispatchers, and Hessian2 codecs—eliminating Netty, runtime proxies, reflection, and ZooKeeper from your JVM while a bounded Rust/Tokio data plane handles TCP connections, framing, timeouts, heartbeats, and backpressure over JNI.

```text
Spring Bean ─► Generated Typed Client & Hessian2 Codec ─► JNI ─► Rust TCP Pool
                                                                       │
Java Service ◄─ Generated Typed Dispatcher ◄─ JNI ◄─ Rust Provider Listener
```

---

## Why Use It

| You keep | Replaced at build/runtime | Intentionally excluded |
|---|---|---|
| Spring Boot 3, `@Service` beans, DTOs, validation, repositories | Official Dubbo runtime, Netty, Java Hessian, runtime proxies & reflection | ZooKeeper, Curator, metadata center, routers, generic invoke |

> Use this library when providers are reached via static addresses or Kubernetes Service DNS. Use official Apache Dubbo if you require ZooKeeper registry governance.

---

## Requirements

- **Java 21** (OpenJ9 / Semeru or HotSpot)
- **Spring Boot 3.2+** (3.2.4 verified) · **Maven 3.9+**
- **OS:** Linux x64 (GLIBC 2.17+), Windows x64, or Apple Silicon macOS 11+ (ARM64 JDK)
- **Shared Contract JAR:** Service interfaces and DTOs shared between consumer and provider

---

## 5-Minute Quick Start

### 1. Configure GitHub Packages

Add a GitHub Personal Access Token (`read:packages`) to `~/.m2/settings.xml`:

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>${env.GITHUB_PACKAGES_TOKEN}</password>
    </server>
  </servers>
</settings>
```

### 2. Add Dependencies & Build Plugins (`pom.xml`)

Include the starter, code generator, **exactly one** native artifact for your target OS, and the build enhancer plugin:

```xml
<properties>
  <java-rust-dubbo.version>0.16.0</java-rust-dubbo.version>
</properties>

<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/esasmer-dou/java-rust-dubbo-spring-boot</url>
  </repository>
</repositories>

<pluginRepositories>
  <pluginRepository>
    <id>github</id>
    <url>https://maven.pkg.github.com/esasmer-dou/java-rust-dubbo-spring-boot</url>
  </pluginRepository>
</pluginRepositories>

<dependencies>
  <dependency>
    <groupId>com.reactor</groupId>
    <artifactId>java-rust-dubbo-spring-boot-starter</artifactId>
    <version>${java-rust-dubbo.version}</version>
  </dependency>

  <!-- Pick ONE native artifact matching your runtime OS/arch -->
  <dependency>
    <groupId>com.reactor</groupId>
    <artifactId>java-rust-dubbo-native-linux-x64</artifactId>
    <version>${java-rust-dubbo.version}</version>
    <scope>runtime</scope>
  </dependency>

  <dependency>
    <groupId>com.reactor</groupId>
    <artifactId>java-rust-dubbo-codegen</artifactId>
    <version>${java-rust-dubbo.version}</version>
    <scope>provided</scope>
    <optional>true</optional>
  </dependency>
</dependencies>

<build>
  <plugins>
    <plugin>
      <groupId>org.apache.maven.plugins</groupId>
      <artifactId>maven-compiler-plugin</artifactId>
      <version>3.13.0</version>
      <configuration>
        <release>21</release>
        <parameters>true</parameters>
        <annotationProcessorPaths>
          <path>
            <groupId>com.reactor</groupId>
            <artifactId>java-rust-dubbo-codegen</artifactId>
            <version>${java-rust-dubbo.version}</version>
          </path>
        </annotationProcessorPaths>
      </configuration>
    </plugin>

    <plugin>
      <groupId>com.reactor</groupId>
      <artifactId>java-rust-dubbo-enhancer-maven-plugin</artifactId>
      <version>${java-rust-dubbo.version}</version>
      <executions>
        <execution>
          <goals><goal>enhance</goal></goals>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

| Target Platform | Native Artifact ID |
|---|---|
| Linux x64 (GLIBC 2.17+) | `java-rust-dubbo-native-linux-x64` |
| Windows x64 | `java-rust-dubbo-native-windows-x64` |
| Apple Silicon macOS 11+ (ARM64 JDK) | `java-rust-dubbo-native-macos-aarch64` |

### 3. Define the Shared Contract

```java
package com.example.store.api;

public record StoreView(long id, String code, String name) {}

public interface StoreQueryService {
    StoreView find(long id);
}
```

### 4. Create the Provider

```java
package com.example.store.provider;

import com.example.store.api.StoreQueryService;
import com.example.store.api.StoreView;
import com.reactor.rust.dubbo.annotation.DubboService;

@DubboService(
    interfaceClass = StoreQueryService.class,
    group = "store",
    version = "1.0",
    executor = "store-query"
)
public final class StoreQueryServiceImpl implements StoreQueryService {
    private final StoreRepository repository;

    public StoreQueryServiceImpl(StoreRepository repository) {
        this.repository = repository;
    }

    @Override
    public StoreView find(long id) {
        return repository.find(id);
    }
}
```

```yaml
# application.yml (provider)
reactor:
  dubbo:
    profile: micro
    provider:
      enabled: true
      port: 20880
      executors:
        store-query:
          max-concurrent: 16
```

> Provider-only apps (`spring.main.web-application-type=none`) stay alive automatically while the native Dubbo listener is running.

### 5. Create the Consumer

```java
package com.example.store.consumer;

import com.example.store.api.StoreQueryService;
import com.example.store.api.StoreView;
import com.reactor.rust.dubbo.annotation.DubboReference;
import com.reactor.rust.dubbo.annotation.EnableDubbo;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Service;

@EnableDubbo
@SpringBootApplication
public class StoreConsumerApplication {
    public static void main(String[] args) {
        SpringApplication.run(StoreConsumerApplication.class, args);
    }
}

@Service
public final class StoreFacade {
    @DubboReference(group = "store", version = "1.0")
    private StoreQueryService storeQueryService; // instance field, not static/final

    public StoreView find(long id) {
        return storeQueryService.find(id);
    }
}
```

```yaml
# application.yml (consumer)
reactor:
  dubbo:
    profile: micro
    consumer:
      providers: 127.0.0.1:20880
      timeout-ms: 3000
```

### 6. Build & Run

```bash
mvn -U clean package
java -jar target/your-application.jar
```

If Spring Boot Actuator is on the classpath, check `/actuator/health` for `rustDubboHealthIndicator` (profile, client/provider readiness, and native metrics).

---

## Key Features

### Multi-Provider Routing & Kubernetes DNS

Route each `interface + group + version` to its own Kubernetes Service without ZooKeeper:

```yaml
reactor:
  dubbo:
    profile: micro
    consumer:
      require-explicit-routes: true
      routes:
        customer:
          interface-name: com.example.customer.CustomerService
          providers: customer-provider.platform.svc.cluster.local:20880
          timeout-ms: 750
          max-in-flight: 32
        order:
          interface-name: com.example.order.OrderService
          group: sales
          version: v2
          providers: order-provider.platform.svc.cluster.local:20880
          timeout-ms: 1500
          max-in-flight: 16
```

Beans disabled via `@ConditionalOnProperty` or Spring profiles open no connections and require no route entry.

### Per-Method & Reference Timeouts

Consumer timeout precedence (first positive value wins):
1. `@DubboMethod(timeoutMs = 250)` on the interface method
2. `@DubboReference(timeout = 1200)` on the injection field
3. `reactor.dubbo.consumer.routes.<name>.timeout-ms`
4. `reactor.dubbo.consumer.timeout-ms`

Provider deadlines follow the same pattern via `@DubboService(timeout = 1500)` and `@DubboMethod(timeoutMs = 300)` on the implementation class.

### Large Results: Streaming & Direct JSON

- **Provider streaming:** Return `DubboStreamingList<T>` inside a `List<T>` method to stream JDBC rows straight into the Hessian2 buffer without materializing a full list.
- **Consumer one-pass streaming:** Annotate a synchronous `List<T>` contract method with `@DubboStreamed` and consume `((DubboStreamingResult<T>) rows).streamingIterator()` inside `try-with-resources`.
- **Direct JSON forwarding (zero consumer row DTOs):** Annotate with `@DubboStreamed(directJson = true)`:
  - **Spring MVC:** `return output -> DubboSpringJsonStreams.write(catalog.listAll(), output);`
  - **Rust-Java REST (`4.17.0`):** Add optional `java-rust-dubbo-rest-adapter:0.16.0` and return `DubboJsonResponses.body(catalog.listAll())`.

### Remote Business Exceptions

Provider exceptions are preserved across both Rust and Apache Dubbo peers:

```java
try {
    storeQueryService.find(id);
} catch (DubboRemoteBusinessException ex) {
    log.warn("Provider error type={}, message={}", ex.remoteType(), ex.remoteMessage());
}
```

### Gradual Migration from Apache Dubbo

Canonical annotations live in `com.reactor.rust.dubbo.annotation.*` so Reactor and official Apache Dubbo can coexist cleanly in one app. For legacy code that cannot update imports immediately, add `java-rust-dubbo-apache-compat-annotations:0.16.0` and set `-Areactor.dubbo.apacheCompatibility=true` + `<apacheCompatibility>true</apacheCompatibility>` on the enhancer plugin.

---

## Profiles & Tuning Guide

Start with `micro`. Every explicit property overrides the chosen profile.

### Profile Defaults

| Property | `micro` (default) | `balanced` | `throughput` |
|---|---:|---:|---:|
| `runtime.io-workers` / `callback-workers` | `1` / `1` | `2` / `2` | `4` / `4` |
| `runtime.callback-queue-capacity` | `256` | `512` | `2048` |
| `consumer.connections-per-endpoint` | `2` | `2` | `4` |
| `consumer.max-in-flight` | `64` | `256` | `1024` |
| `consumer.command-queue-capacity` | `32` | `128` | `256` |
| `consumer.retained-buffers` / max size | `16` / `64 KiB` | `32` / `128 KiB` | `64` / `256 KiB` |
| `provider.io-workers` / `business-workers` | `1` / `4` | `2` / `8` | `4` / `16` |
| `provider.queue-capacity` / `default-max-concurrent` | `64` / `16` | `256` / `128` | `1024` / `512` |

### Recipe 1: Memory-First Microservice Consumer (128 MiB Pod)

```yaml
reactor:
  dubbo:
    profile: micro
    consumer:
      providers: store-provider:20880
      connections-per-endpoint: 1
      max-in-flight: 32
      command-queue-capacity: 16
      retained-buffers: 8
      max-retained-buffer-bytes: 65536
      max-payload-bytes: 1048576       # 1 MiB ceiling (default 8 MiB)
      max-collection-items: 5000
      timeout-ms: 2500                 # keep below inbound HTTP timeout
```

### Recipe 2: Mixed Read/Write Provider with Lane Isolation

Prevent slow write queries from starving fast reads by matching executor lanes to your real database pool capacity:

```yaml
reactor:
  dubbo:
    profile: balanced
    provider:
      enabled: true
      port: 20880
      business-workers: 8
      queue-capacity: 64
      request-timeout-ms: 2000         # keep below consumer timeout-ms
      drain-timeout-ms: 10000          # keep below K8s terminationGracePeriodSeconds
      executors:
        query:
          max-concurrent: 8
        command:
          max-concurrent: 2
```

### Recipe 3: High-Throughput Consumer + Direct JSON Budgets

```yaml
reactor:
  dubbo:
    profile: throughput
    consumer:
      providers: catalog-provider.svc.cluster.local:20880
      connections-per-endpoint: 4      # spreads persistent TCP across more pods
      max-in-flight: 512
      timeout-ms: 1500
    direct-json:
      pool-slots: 8                    # 1..32 concurrent JSON projections
      max-wire-scan-bytes: 2097152
      max-output-bytes: 2097152
```

### Safe Tuning Order

1. **Fix downstream latency first** (SQL/DB pool) before raising Dubbo threads or queues.
2. **Chain timeouts strictly:** `DB timeout < provider.request-timeout-ms < consumer.timeout-ms < HTTP timeout`.
3. **Cap `max-payload-bytes` and `max-collection-items`** close to real business sizes (`active memory ≈ max-payload-bytes × concurrent large calls`).
4. **Match `provider.executors.<lane>.max-concurrent`** to real DB pool size; raise `connections-per-endpoint` only if pod load distribution or socket saturation requires it.

---

## Supported Types & Troubleshooting

- **Types:** Primitives, boxed wrappers, `String`, `BigDecimal`, `Date`, `LocalDate`, `LocalTime`, `LocalDateTime`, enums, arrays, `byte[]`, concrete `List<T>` / `Set<T>` / `Map<K,V>`, Java records, beans (builder or no-arg constructor), `void`, `CompletableFuture<T>`. Raw generics are rejected at compile time.
- **Optional Glowroot Telemetry:** Add `java-rust-glowroot-spring-native-dubbo-adapter:0.11.0` from [java-rust-glowroot-agent](https://github.com/esasmer-dou/java-rust-glowroot-agent).

| Symptom | Fix |
|---|---|
| Maven `401` / `403` | Verify PAT has `read:packages` and `<id>github</id>` matches `pom.xml`. |
| Native library fails to load | Include exactly one native JAR matching your OS/arch (ARM64 JDK required on Apple Silicon, not Rosetta). |
| `@DubboReference` is `null` | Ensure both `maven-compiler-plugin` (`annotationProcessorPaths`) and `java-rust-dubbo-enhancer-maven-plugin` ran in `mvn package`. |
| Startup fails with provider unavailable | Verify `providers` host/port or mark optional references `@DubboReference(check = false)`. |

---

## Links & License

- [Grafana Dashboard](ops/observability/grafana/reactor-dubbo-spring-boot.json) · [Prometheus Alerts](ops/observability/prometheus/reactor-dubbo-alerts.yml)
- [Release Notes (0.16.0)](RELEASE_NOTES.md) · [Changelog](CHANGELOG.md) · [Third-Party Notices](THIRD_PARTY_NOTICES)
- Licensed under the [Apache License 2.0](LICENSE).
