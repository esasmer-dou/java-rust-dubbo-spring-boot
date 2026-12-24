# Java Rust Dubbo Spring Boot

[English](README.md) | [Türkçe](README.tr.md)

[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](#gereksinimler)
[![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3.2%2B-6db33f.svg)](#gereksinimler)
[![Sürüm 0.16.0](https://img.shields.io/badge/release-0.16.0-blue.svg)](RELEASE_NOTES.tr.md)
[![Lisans: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-green.svg)](LICENSE)

**Spring Boot 3 için reflection kullanmayan, Rust tabanlı Dubbo 2 (`dubbo://`) consumer ve provider kütüphanesi.**

İş mantığınızı standart Spring bean'leri ve Java arayüzleriyle yazın. Derleme sırasında annotation processor tipli client, dispatcher ve Hessian2 codec kodlarını üretir—JVM'den Netty, runtime proxy, reflection ve ZooKeeper yükünü kaldırırken TCP bağlantıları, çerçeveleme, timeout, heartbeat ve backpressure sınırlı bir Rust/Tokio veri düzleminde JNI üzerinden çalışır.

```text
Spring Bean ─► Derleme Zamanı Client & Hessian2 Codec ─► JNI ─► Rust TCP Havuzu
                                                                       │
Java Servisi ◄─ Derleme Zamanı Dispatcher ◄─ JNI ◄─ Rust Provider Dinleyicisi
```

---

## Neden Kullanmalı?

| Sizde kalanlar | Derleme/çalışma zamanında değişenler | Bilerek dışarıda bırakılanlar |
|---|---|---|
| Spring Boot 3, `@Service` bean'leri, DTO'lar, doğrulama, repository'ler | Resmi Dubbo runtime, Netty, Java Hessian, runtime proxy ve reflection | ZooKeeper, Curator, metadata center, router'lar, generic invoke |

> Provider adresleri statik veya Kubernetes Service DNS üzerinden erişilebiliyorsa bu kütüphaneyi kullanın. ZooKeeper tabanlı registry yönetişimi gerekiyorsa resmi Apache Dubbo kullanın.

---

## Gereksinimler

- **Java 21** (OpenJ9 / Semeru veya HotSpot)
- **Spring Boot 3.2+** (3.2.4 doğrulandı) · **Maven 3.9+**
- **İşletim Sistemi:** Linux x64 (GLIBC 2.17+), Windows x64 veya Apple Silicon macOS 11+ (ARM64 JDK)
- **Ortak Kontrat JAR'ı:** Consumer ve provider arasında paylaşılan Java arayüzleri ve DTO'lar

---

## 5 Dakikada Hızlı Başlangıç

### 1. GitHub Packages Erişimini Ayarlayın

`~/.m2/settings.xml` dosyasına `read:packages` yetkili GitHub token'ınızı ekleyin:

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>GITHUB_KULLANICI_ADINIZ</username>
      <password>${env.GITHUB_PACKAGES_TOKEN}</password>
    </server>
  </servers>
</settings>
```

### 2. Bağımlılıkları ve Eklentileri Ekleyin (`pom.xml`)

Starter, codegen, hedef işletim sisteminiz için **yalnızca bir** native paket ve enhancer eklentisini ekleyin:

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

  <!-- Çalışma ortamınıza uygun TEK bir native paket seçin -->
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

| Hedef Platform | Native Artifact ID |
|---|---|
| Linux x64 (GLIBC 2.17+) | `java-rust-dubbo-native-linux-x64` |
| Windows x64 | `java-rust-dubbo-native-windows-x64` |
| Apple Silicon macOS 11+ (ARM64 JDK) | `java-rust-dubbo-native-macos-aarch64` |

### 3. Ortak Kontratı Tanımlayın

```java
package com.example.store.api;

public record StoreView(long id, String code, String name) {}

public interface StoreQueryService {
    StoreView find(long id);
}
```

### 4. Provider Oluşturun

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

> Yalnızca provider olarak çalışan uygulamalar (`spring.main.web-application-type=none`) native Dubbo dinleyicisi aktifken kendiliğinden ayakta kalır.

### 5. Consumer Oluşturun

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
    private StoreQueryService storeQueryService; // instance alan olmalı, static/final olmamalı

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

### 6. Derleyin ve Çalıştırın

```bash
mvn -U clean package
java -jar target/uygulamaniz.jar
```

Spring Boot Actuator ekliyse `/actuator/health` altında `rustDubboHealthIndicator` profil, bağlantı hazırlığı ve native metrikleri raporlar.

---

## Temel Özellikler

### Çoklu Provider Yönlendirme ve Kubernetes DNS

ZooKeeper olmadan her `interface + group + version` üçlüsünü kendi Kubernetes servisine yönlendirin:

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

`@ConditionalOnProperty` veya Spring profiliyle kapatılan bean'ler için bağlantı açılmaz ve rota zorunluluğu aranmaz.

### Metot ve Referans Bazlı Timeout

Consumer öncelik sırası (ilk pozitif değer geçerlidir):
1. Arayüz metodunda `@DubboMethod(timeoutMs = 250)`
2. Alan üzerinde `@DubboReference(timeout = 1200)`
3. `reactor.dubbo.consumer.routes.<ad>.timeout-ms`
4. `reactor.dubbo.consumer.timeout-ms`

Provider tarafında ise implementasyon sınıfında `@DubboService(timeout = 1500)` ve `@DubboMethod(timeoutMs = 300)` kullanılır.

### Büyük Sonuçlar: Streaming ve Direct JSON

- **Provider streaming:** `List<T>` dönen metotta `DubboStreamingList<T>` döndürerek JDBC satırlarını ara liste oluşturmadan doğrudan Hessian2 tamponuna yazın.
- **Consumer tek geçişli streaming:** Senkron `List<T>` metodunu `@DubboStreamed` ile işaretleyip `try-with-resources` içinde `((DubboStreamingResult<T>) rows).streamingIterator()` ile tüketin.
- **Direct JSON aktarımı (consumer DTO tahsisi olmadan):** `@DubboStreamed(directJson = true)` ekleyin:
  - **Spring MVC:** `return output -> DubboSpringJsonStreams.write(catalog.listAll(), output);`
  - **Rust-Java REST (`4.17.0`):** İsteğe bağlı `java-rust-dubbo-rest-adapter:0.16.0` ekleyip `DubboJsonResponses.body(catalog.listAll())` döndürün.

### Uzak İş Hataları

Provider iş istisnaları hem Rust hem Apache Dubbo eşleriyle korunur:

```java
try {
    storeQueryService.find(id);
} catch (DubboRemoteBusinessException ex) {
    log.warn("Provider hatası type={}, message={}", ex.remoteType(), ex.remoteMessage());
}
```

### Apache Dubbo'dan Kademeli Geçiş

Resmi anotasyonlar `com.reactor.rust.dubbo.annotation.*` paketindedir; böylece Apache Dubbo ile aynı uygulamada çakışmadan yan yana çalışır. Eski import'ları hemen değiştiremiyorsanız geçici olarak `java-rust-dubbo-apache-compat-annotations:0.16.0` ekleyip `-Areactor.dubbo.apacheCompatibility=true` ve enhancer eklentisinde `<apacheCompatibility>true</apacheCompatibility>` açabilirsiniz.

---

## Profiller ve Tuning Rehberi

`micro` profiliyle başlayın. Açıkça verilen her ayar, seçili profilin varsayılanını ezer.

### Profil Varsayılanları

| Ayar | `micro` (varsayılan) | `balanced` | `throughput` |
|---|---:|---:|---:|
| `runtime.io-workers` / `callback-workers` | `1` / `1` | `2` / `2` | `4` / `4` |
| `runtime.callback-queue-capacity` | `256` | `512` | `2048` |
| `consumer.connections-per-endpoint` | `2` | `2` | `4` |
| `consumer.max-in-flight` | `64` | `256` | `1024` |
| `consumer.command-queue-capacity` | `32` | `128` | `256` |
| `consumer.retained-buffers` / maks. boyut | `16` / `64 KiB` | `32` / `128 KiB` | `64` / `256 KiB` |
| `provider.io-workers` / `business-workers` | `1` / `4` | `2` / `8` | `4` / `16` |
| `provider.queue-capacity` / `default-max-concurrent` | `64` / `16` | `256` / `128` | `1024` / `512` |

### Reçete 1: Düşük Bellekli Mikroservis Consumer (128 MiB Pod)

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
      max-payload-bytes: 1048576       # 1 MiB üst sınır (varsayılan 8 MiB)
      max-collection-items: 5000
      timeout-ms: 2500                 # gelen HTTP timeout değerinden kısa tutun
```

### Reçete 2: Okuma / Yazma İzolasyonlu Provider

Yavaş yazma sorgularının hızlı okumaları kilitlememesi için executor şeritlerini gerçek DB havuzu kapasitenize göre ayırın:

```yaml
reactor:
  dubbo:
    profile: balanced
    provider:
      enabled: true
      port: 20880
      business-workers: 8
      queue-capacity: 64
      request-timeout-ms: 2000         # consumer timeout-ms değerinden kısa olmalı
      drain-timeout-ms: 10000          # K8s terminationGracePeriodSeconds altında kalmalı
      executors:
        query:
          max-concurrent: 8
        command:
          max-concurrent: 2
```

### Reçete 3: Yüksek Trafikli Consumer + Direct JSON Bütçeleri

```yaml
reactor:
  dubbo:
    profile: throughput
    consumer:
      providers: catalog-provider.svc.cluster.local:20880
      connections-per-endpoint: 4      # kalıcı TCP bağlantılarını daha çok pod'a yayar
      max-in-flight: 512
      timeout-ms: 1500
    direct-json:
      pool-slots: 8                    # 1..32 eşzamanlı JSON projeksiyonu
      max-wire-scan-bytes: 2097152
      max-output-bytes: 2097152
```

### Güvenli Tuning Sırası

1. **Önce alt katmanı (SQL/DB havuzu) iyileştirin;** kuyruk büyütmek kapasite üretmez.
2. **Timeout zincirini sıkı tutun:** `DB timeout < provider.request-timeout-ms < consumer.timeout-ms < HTTP timeout`.
3. **`max-payload-bytes` ve `max-collection-items` sınırlarını küçültün** (`aktif bellek ≈ max-payload-bytes × eşzamanlı büyük çağrı`).
4. **`provider.executors.<şerit>.max-concurrent`** değerini gerçek DB havuzuna eşitleyin; `connections-per-endpoint` değerini yalnızca pod dağılımı veya soket doygunluğu ölçülünce artırın.

---

## Desteklenen Tipler ve Sorun Giderme

- **Tipler:** İlkel tipler, sarmalayıcılar, `String`, `BigDecimal`, `Date`, `LocalDate`, `LocalTime`, `LocalDateTime`, enum, dizi, `byte[]`, somut `List<T>` / `Set<T>` / `Map<K,V>`, Java record, bean (builder veya parametresiz kurucu), `void`, `CompletableFuture<T>`. Ham (raw) generic tipler derleme zamanında reddedilir.
- **İsteğe Bağlı Glowroot Telemetri:** [java-rust-glowroot-agent](https://github.com/esasmer-dou/java-rust-glowroot-agent) reposundan `java-rust-glowroot-spring-native-dubbo-adapter:0.11.0` ekleyebilirsiniz.

| Belirti | Çözüm |
|---|---|
| Maven `401` / `403` | Token'ın `read:packages` yetkisini ve `settings.xml` içindeki `<id>github</id>` eşleşmesini kontrol edin. |
| Native kütüphane yüklenmiyor | İşletim sistemi/mimariniz için yalnızca bir native JAR ekli olsun (Apple Silicon'da Rosetta değil ARM64 JDK kullanın). |
| `@DubboReference` alanı `null` | `mvn package` sırasında hem `annotationProcessorPaths` hem de `java-rust-dubbo-enhancer-maven-plugin` çalışmalı. |
| Başlangıçta provider erişilemiyor hatası | `providers` adres/portunu doğrulayın veya isteğe bağlı referanslarda `@DubboReference(check = false)` kullanın. |

---

## Bağlantılar ve Lisans

- [Grafana Panosu](ops/observability/grafana/reactor-dubbo-spring-boot.json) · [Prometheus Alarmları](ops/observability/prometheus/reactor-dubbo-alerts.yml)
- [Sürüm Notları (0.16.0)](RELEASE_NOTES.tr.md) · [Değişiklik Günlüğü](CHANGELOG.tr.md) · [Üçüncü Parti Bildirimleri](THIRD_PARTY_NOTICES)
- [Apache License 2.0](LICENSE) ile lisanslanmıştır.
