# Changelog

## 0.17.0 - 2026-12-28

Eliminates JCA, Stream, codegen lambda, and eager Actuator/Micrometer class loading while keeping Spring Dubbo ABI 3.

- **Zero-JCA Staging & Codegen:** Pure-Java SHA-256 staging (-42 JCA classes) and compile-time Hessian2 defs (16 to 0 lambdas).
- **Lean Starter & Metrics:** Removes unused Jackson dep, adds autoconfigure metadata, and replaces 41 Micrometer lambdas.
- **Measured OpenJ9 Gains:** Cuts cold load by 146 classes (-13.9%, -2.8 MiB RSS, -17.5% startup) and starter RSS by 2.0 MiB.

## 0.16.0 - 2026-12-23

Hardens native Dubbo FFI/Hessian2 safety, adds Micrometer auto-configuration, and automates public mirror sync on ABI 3.

- **FFI & Hessian2 Safety:** Guards 27 JNI exports, caps Hessian2 nesting depth (128), and adds 4 parser fuzz targets.
- **Micrometer & Budgets:** Exposes 41 native metrics via optional Micrometer `MeterBinder` and enforces `bytes/req` + GC gates.
- **Release Sync:** Automates clean public mirror sync; aligns with platform 4.17.0, Dubbo 0.17.0, and agent 0.11.0.

## 0.15.0 - 2026-12-17

Optimizes typed Hessian2 codecs, lazy native JSON streaming, and buffer pools while keeping ABI 3 unchanged.

- **Hessian2 Codecs:** Reusable UTF-8 buffers lift DTO throughput +6.58%, cut CPU -6.11%, and save 3.93 MiB peak RSS.
- **Lazy JSON Streaming:** Compact metadata inspection cuts allocs (+3.51% throughput, -3.44% CPU/req, -7.36 MiB peak RSS).
- **Transport & Alignment:** Hardens buffer pool reservations; aligns with platform 4.16.0, Dubbo 0.16.0, and agent 0.10.0.

## 0.14.0 - 2026-12-16

Accelerates sync and async Dubbo RPC with positional Hessian2 decoding and lower-overhead native transport.

- **Positional Codec:** Pre-encoded class defs and scratch buffers remove per-call field lookups and temporary allocations.
- **Transport & Gains:** Sync gains +8.8% RPS (-12.2% p50, -4.4 MiB RSS); async gains +6.8% RPS and -15.2 MiB peak RSS.
- **Ecosystem Alignment:** Aligns with platform 4.15.0, Dubbo 0.15.0, cache 0.15.0, and agent 0.9.0 while preserving ABI 3.

## 0.13.0 - 2026-12-13

Eliminates per-RPC task spawning and extra buffer allocations in the native transport and generated runtime.

- **Native Transport:** Adds connection-owned vectored writes, wait-free caches, and a pooled async JNI path.
- **Runtime & Performance:** Outlined dispatch and pooled writers deliver +10.4% RPS, -5.4% p99, -9.6% CPU, and -13.1% JIT.
- **Platform Alignment:** Upgrades all modules to 0.13.0 with REST 4.14.0 and Dubbo 0.14.0; ABI 3 remains unchanged.

## 0.12.0 - 2026-12-12

Streamlines the native JNI transport and generated Java RPC runtime without changing existing contracts.

- **Hot-Path Gains:** Delivers +11.47% RPS (1,579 to 1,760), -57.69% p99 (5.21 ms), and -10.22% CPU/req on OpenJ9 21.
- **Memory & JIT:** Cuts peak memory by 18.86 MiB and OpenJ9 JIT compiled code size by 8.8% (-77.7 KB).
- **Version Alignment:** Aligns modules to 0.12.0 with REST 4.13.0 and Dubbo 0.13.0 while keeping ABI 3 unchanged.

## 0.11.1 - 2026-12-12

Adds worker-local pinned buffer slabs to cut per-RPC JNI overhead and fixes handle accounting from 0.11.0.

- **Worker Buffer Slabs:** Lazy 16 KiB pinned direct slabs with overflow growth eliminate per-RPC DirectByteBuffer allocs.
- **Metrics & Gains:** Fixes providerOutputHandles tracking; delivers +2.07% RPS, -2.04% CPU, and -39.93 MiB peak RSS.
- **Version Alignment:** Aligns modules to 0.11.1 with REST 4.12.0 and Dubbo 0.12.0 while preserving ABI 3.

## 0.10.0 - 2026-11-30

Accelerates Hessian2 deserialization with a zero-copy ASCII fast path and bounded decoder pooling.

- **Zero-Copy Decoding:** Adds an ASCII compact-string fast path and reusable decoder pool in Hessian2Codec.
- **Measured Gains:** Delivers +14.75% RPS, -12.37% p99 latency, and -2.23 MiB steady RSS on OpenJ9 21.
- **Version Alignment:** Aligns all modules to 0.10.0 with REST 4.11.0 and Dubbo 0.11.0; ABI 3 is unchanged.

## 0.9.2 - 2026-11-29

Stabilizes provider-only application lifecycles and improves direct JSON and UTF-8 codec handling.

- **Provider Lifecycle:** Keeps web-application-type=none providers alive with a parked thread until clean shutdown.
- **Codec & JSON:** Encodes Hessian CESU-8 surrogate pairs as valid UTF-8 in scalar JSON lists; nativeArguments stays opt-in.
- **Version Alignment:** Aligns modules to 0.9.2 (superseding 0.9.0/0.9.1) with unchanged ABI 3 and JNI bridge.

## 0.8.1 - 2026-10-30

Adds compile-time consumer timeout generation across sync, async, streamed, and direct JSON Dubbo clients.

- **Timeout Precedence:** Generates wait budgets in method > reference > route > global order without interrupting providers.
- **Compile-Time Checks:** Enforces positive method timeouts, inherits on 0/-1, and rejects conflicts on shared clients.
- **Version Alignment:** Aligns modules, processor, and enhancer to 0.8.1 with unchanged natives and ABI 3.

## 0.8.0 - 2026-10-29

Adds opt-in typed direct JSON callbacks and REST forwarding to stream results without consumer row DTOs.

- **Direct JSON Streaming:** Streams native results in one pass with bounded ownership while keeping DTO decoding.
- **Architecture Safety:** Preserves Java business logic, reflection-free dispatch, and optional L1 cache support.
- **Ecosystem Alignment:** Aligns 0.8.0 with platform 4.8.0, cache 0.9.0, Dubbo 0.9.0, and agent 0.7.1 (ABI 3 unchanged).

## 0.7.0 - 2026-10-16

Adds provider method deadlines, fixes Hessian2 interop edge cases, and introduces a provider telemetry SPI.

- **Method Deadlines:** @DubboMethod bounds queue wait and async completion while holding native buffers until Java finishes.
- **Hessian2 & Streaming:** Fixes fractional double decoding, aligns reference tables, and bounds one-pass memory windows.
- **Telemetry & ABI:** Adds optional SPI for Glowroot 0.7.0 adapter; upgrades all 0.7.0 artifacts on unchanged ABI 3.

## 0.6.0 - 2026-09-30

Completes incremental consumer-side streaming for large read-only List<T> responses via @DubboStreamed.

- **One-Pass Decoding:** DubboStreamingResult<T> decodes one DTO at a time behind standard List<T> service contracts.
- **Deterministic Cleanup:** Releases native response ownership on completion, close, decode error, or disconnect.
- **Version Alignment:** Upgrades all artifacts to 0.6.0 with unchanged ABI 3 on Win x64, Linux x64, and macOS ARM64.

## 0.5.0 - 2026-09-29

Adds opt-in provider streaming for large read-only results and zero-copy request argument slicing.

- **Direct Encoding:** DubboStreamingList<T> streams rows directly into responses while avoiding duplicate request copies.
- **Resource Safety:** Closes cursors and native handles deterministically and preserves business exception details.
- **Version Alignment:** Upgrades artifacts to 0.5.0 with unchanged List<T> contracts and ABI 3 across Win, Linux, and macOS.

## 0.4.1 - 2026-09-07

Preserves structured provider business-exception details across Dubbo calls instead of generic errors.

- **Structured Exceptions:** Propagates DubboRemoteBusinessException with message, type, and bounded cause chain.
- **Runtime Parity:** Works consistently across sync and CompletableFuture paths for Rust and Apache Dubbo.
- **Version Alignment:** Upgrades all artifacts to 0.4.1 with unchanged Java contracts, properties, and ABI 3.

## 0.4.0 - 2026-09-03

Adds native Apple Silicon macOS support for ARM64 Java 21 applications on M-series Macs.

- **Apple Silicon Artifact:** Introduces java-rust-dubbo-native-macos-aarch64 targeting macOS 11+ ARM64 JDKs.
- **Verified Packaging:** Validates ARM64 Mach-O layout, system-only dynamic links, code signing, and JNI loading.
- **Version Alignment:** Upgrades to 0.4.0 with one native artifact per OS; contracts and ABI 3 remain unchanged.

## 0.3.1 - 2026-08-30

Aligns annotation processor source-level reporting with the active compiler model to fix false IDE errors.

- **IDE Compatibility:** Resolves false NetBeans 17 Error parsing file warnings on @DubboReference with Java 21.
- **Version Alignment:** Upgrade to 0.3.1 and reload Maven; reflection-free codegen, natives, and ABI 3 stay unchanged.

## 0.3.0 - 2026-08-30

Moves annotations to com.reactor.rust.dubbo.annotation for clean coexistence with official Apache Dubbo.

- **Isolated Package:** Removes org.apache.dubbo.* classes from the starter to prevent duplicate annotation conflicts.
- **Migration Path:** Update three annotation imports or use optional java-rust-dubbo-apache-compat-annotations.
- **Version Alignment:** Contracts, reflection-free codegen, wire format, and ABI 3 remain unchanged.

## 0.2.1 - 2026-08-30

Ensures conditional Dubbo consumers stay completely inactive when Spring disables their owning bean.

- **Conditional Lifecycle:** Disabled @ConditionalOnProperty or profile references open no connections or route checks.
- **Lazy Native Init:** Creates native clients once on first active injection while keeping ABI 3 and contracts intact.

## 0.2.0 - 2026-08-29

Adds per-contract routing so one Spring Boot consumer can target multiple distinct Dubbo provider apps.

- **Per-Route Config:** Maps interface + group + version to isolated connections, queues, and timeouts on one runtime.
- **Resilient Dispatch:** Skips disconnected sockets without RPC replay and adds require-explicit-routes=true safety.
- **Observability & ABI:** Adds unreadyClients health and wait metrics while keeping ABI 3 and codegen unchanged.

## 0.1.0 - 2026-08-28

Delivers the initial 0.1.0 release with reflection-free Dubbo codecs and a bounded Rust Tokio data plane.

- **Core Data Plane:** Supports @EnableDubbo, @DubboReference, and @DubboService with bounded runtime profiles.
- **Platform Support:** Requires Java 21, Spring Boot 3, and ABI 3 on Windows x64 and Linux x64 (GLIBC 2.17).
