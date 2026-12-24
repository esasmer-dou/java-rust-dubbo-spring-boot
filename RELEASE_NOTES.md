# 0.16.0

Release date: 2026-12-23

Hardens native Dubbo FFI/Hessian2 safety, adds Micrometer auto-configuration, and automates public mirror sync on ABI 3.

- **FFI & Hessian2 Safety:** Guards 27 JNI exports, caps Hessian2 nesting depth (128), and adds 4 parser fuzz targets.
- **Micrometer & Budgets:** Exposes 41 native metrics via optional Micrometer `MeterBinder` and enforces `bytes/req` + GC gates.
- **Release Sync:** Automates clean public mirror sync; aligns with platform 4.17.0, Dubbo 0.17.0, and agent 0.11.0.

---

# 0.15.0

Release date: 2026-12-17

Optimizes typed Hessian2 codecs, lazy native JSON streaming, and buffer pools while keeping ABI 3 unchanged.

- **Hessian2 Codecs:** Reusable UTF-8 buffers lift DTO throughput +6.58%, cut CPU -6.11%, and save 3.93 MiB peak RSS.
- **Lazy JSON Streaming:** Compact metadata inspection cuts allocs (+3.51% throughput, -3.44% CPU/req, -7.36 MiB peak RSS).
- **Transport & Alignment:** Hardens buffer pool reservations; aligns with platform 4.16.0, Dubbo 0.16.0, and agent 0.10.0.

---

# 0.9.2

Release date: 2026-11-29

Stabilizes provider-only application lifecycles and improves direct JSON and UTF-8 codec handling.

- **Provider Lifecycle:** Keeps web-application-type=none providers alive with a parked thread until clean shutdown.
- **Codec & JSON:** Encodes Hessian CESU-8 surrogate pairs as valid UTF-8 in scalar JSON lists; nativeArguments stays opt-in.
- **Version Alignment:** Aligns modules to 0.9.2 (superseding 0.9.0/0.9.1) with unchanged ABI 3 and JNI bridge.

---

# 0.8.3

Release date: 2026-11-23

Fixes concurrent JNI extraction races when multiple JVMs start simultaneously under the same user home.

- **Concurrent Startup:** Writes JNI libraries to isolated temp files and tolerates atomic races only on byte match.
- **Version Alignment:** Aligns Maven modules to 0.8.3 with unchanged 0.8.2 native binaries and ABI 3 (Linux x64 verified).

---

# 0.8.2

Release date: 2026-11-07

Extends generated codec and typed direct JSON support while adding opt-in native argument encoding.

- **Codec & JSON:** Adds Hessian string and typed direct JSON fields with one-pass ownership and no RPC replay.
- **Native Arguments:** Adds opt-in -Areactor.dubbo.nativeArguments=true (false default) with missing-export checks.
- **Version Alignment:** Aligns modules, processor, enhancer, and natives to 0.8.2 with unchanged ABI 3 and JNI.

---

# 0.8.1

Release date: 2026-10-30

Adds compile-time consumer timeout generation across sync, async, streamed, and direct JSON Dubbo clients.

- **Timeout Precedence:** Generates wait budgets in method > reference > route > global order without interrupting providers.
- **Compile-Time Checks:** Enforces positive method timeouts, inherits on 0/-1, and rejects conflicts on shared clients.
- **Version Alignment:** Aligns modules, processor, and enhancer to 0.8.1 with unchanged natives and ABI 3.

---

# 0.8.0

Release date: 2026-10-29

Adds opt-in typed direct JSON callbacks and REST forwarding to stream results without consumer row DTOs.

- **Direct JSON Streaming:** Streams native results in one pass with bounded ownership while keeping DTO decoding.
- **Architecture Safety:** Preserves Java business logic, reflection-free dispatch, and optional L1 cache support.
- **Ecosystem Alignment:** Aligns 0.8.0 with platform 4.8.0, cache 0.9.0, Dubbo 0.9.0, and agent 0.7.1 (ABI 3 unchanged).

---

# 0.7.0

Release date: 2026-10-16

Adds provider method deadlines, fixes Hessian2 interop edge cases, and introduces a provider telemetry SPI.

- **Method Deadlines:** @DubboMethod bounds queue wait and async completion while holding native buffers until Java finishes.
- **Hessian2 & Streaming:** Fixes fractional double decoding, aligns reference tables, and bounds one-pass memory windows.
- **Telemetry & ABI:** Adds optional SPI for Glowroot 0.7.0 adapter; upgrades all 0.7.0 artifacts on unchanged ABI 3.

---

# 0.6.0

Release date: 2026-09-30

Completes incremental consumer-side streaming for large read-only List<T> responses via @DubboStreamed.

- **One-Pass Decoding:** DubboStreamingResult<T> decodes one DTO at a time behind standard List<T> service contracts.
- **Deterministic Cleanup:** Releases native response ownership on completion, close, decode error, or disconnect.
- **Version Alignment:** Upgrades all artifacts to 0.6.0 with unchanged ABI 3 on Win x64, Linux x64, and macOS ARM64.

---

# 0.5.0

Release date: 2026-09-29

Adds opt-in provider streaming for large read-only results and zero-copy request argument slicing.

- **Direct Encoding:** DubboStreamingList<T> streams rows directly into responses while avoiding duplicate request copies.
- **Resource Safety:** Closes cursors and native handles deterministically and preserves business exception details.
- **Version Alignment:** Upgrades artifacts to 0.5.0 with unchanged List<T> contracts and ABI 3 across Win, Linux, and macOS.

---

# 0.4.1

Release date: 2026-09-07

Preserves structured provider business-exception details across Dubbo calls instead of generic errors.

- **Structured Exceptions:** Propagates DubboRemoteBusinessException with message, type, and bounded cause chain.
- **Runtime Parity:** Works consistently across sync and CompletableFuture paths for Rust and Apache Dubbo.
- **Version Alignment:** Upgrades all artifacts to 0.4.1 with unchanged Java contracts, properties, and ABI 3.

---

# 0.4.0

Release date: 2026-09-03

Adds native Apple Silicon macOS support for ARM64 Java 21 applications on M-series Macs.

- **Apple Silicon Artifact:** Introduces java-rust-dubbo-native-macos-aarch64 targeting macOS 11+ ARM64 JDKs.
- **Verified Packaging:** Validates ARM64 Mach-O layout, system-only dynamic links, code signing, and JNI loading.
- **Version Alignment:** Upgrades to 0.4.0 with one native artifact per OS; contracts and ABI 3 remain unchanged.

---

# 0.3.1

Release date: 2026-08-30

Aligns annotation processor source-level reporting with the active compiler model to fix false IDE errors.

- **IDE Compatibility:** Resolves false NetBeans 17 Error parsing file warnings on @DubboReference with Java 21.
- **Version Alignment:** Upgrade to 0.3.1 and reload Maven; reflection-free codegen, natives, and ABI 3 stay unchanged.

---

# 0.3.0

Release date: 2026-08-30

Moves annotations to com.reactor.rust.dubbo.annotation for clean coexistence with official Apache Dubbo.

- **Isolated Package:** Removes org.apache.dubbo.* classes from the starter to prevent duplicate annotation conflicts.
- **Migration Path:** Update three annotation imports or use optional java-rust-dubbo-apache-compat-annotations.
- **Version Alignment:** Contracts, reflection-free codegen, wire format, and ABI 3 remain unchanged.

---

# 0.2.1

Release date: 2026-08-30

Ensures conditional Dubbo consumers stay completely inactive when Spring disables their owning bean.

- **Conditional Lifecycle:** Disabled @ConditionalOnProperty or profile references open no connections or route checks.
- **Lazy Native Init:** Creates native clients once on first active injection while keeping ABI 3 and contracts intact.

---

# 0.2.0

Release date: 2026-08-29

Adds per-contract routing so one Spring Boot consumer can target multiple distinct Dubbo provider apps.

- **Per-Route Config:** Maps interface + group + version to isolated connections, queues, and timeouts on one runtime.
- **Resilient Dispatch:** Skips disconnected sockets without RPC replay and adds require-explicit-routes=true safety.
- **Observability & ABI:** Adds unreadyClients health and wait metrics while keeping ABI 3 and codegen unchanged.

---

# 0.1.1

Release date: 2026-08-28

Provides the 0.1.1 public Java production distribution with verified Windows and Linux native runtimes.

- **Production Packaging:** Ships compiled Java framework artifacts without bundling the Rust implementation source.
- **Platform Support:** Includes verified native runtime libraries for Windows x64 and Linux x64 (GLIBC 2.17).

---

# 0.1.0

Release date: 2026-08-28

Delivers the initial 0.1.0 public Java production distribution with verified Windows and Linux native runtimes.

- **Initial Distribution:** Ships compiled Java framework artifacts without bundling the Rust implementation source.
- **Platform Support:** Includes verified native runtime libraries for Windows x64 and Linux x64 (GLIBC 2.17).
