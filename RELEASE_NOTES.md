# 0.15.0

Release date: December 17, 2026.

Performance and memory efficiency release for **java-rust-dubbo-spring-boot**,
delivering all cumulative `0.10.0`–`0.15.0` internal runtime, codec, and Rust transport
optimizations while keeping all public APIs, business logic boundaries, and Native ABI
`3` unchanged.

## Highlights

- **Canonical Temporal, Decimal & Enum Codecs:** Pre-encoded class definitions and
  reusable UTF-8 character decoding buffers improve rich DTO throughput by +6.58% while
  lowering CPU per request by -6.11%, median latency by -6.02%, and peak RSS by
  -3.93 MiB.
- **Lazy Native JSON Streaming:** Compact response metadata inspection for native JSON
  list projections eliminates unnecessary direct buffer and decoder allocations (+3.51%
  throughput, -3.44% CPU/req, -7.36 MiB peak RSS).
- **Native Transport & Runtime Efficiency:** Includes striped pending tables, cached DTO
  invoke plans, ASCII compact-string fast paths, single-JNI sync dispatch, and hardened
  recycled wire/response buffer capacity reservation across client and provider pools.
- **Ecosystem Alignment:** Align all ten production modules, parent POM, processor,
  enhancer, REST adapter (`com.reactor:rust-java-rest:4.16.0`), and native JARs
  to `0.15.0`, then rebuild to regenerate clients. Aligned with `java-rust-dubbo`
  `0.16.0`, `java-rust-cache` `0.16.0`, and `java-rust-glowroot-agent` `0.10.0`.

## Provenance & Verification

Native binaries (Windows x64, Linux x64 GLIBC 2.17+, macOS ARM64) and SBOMs were built
from source revision `25abc562b07d6301aec0cd56423a8d0e2b698c18` (release workflow run `49965791122`), passing
cross-platform native packaging tests, full Maven reactor verification (including live
Apache Dubbo 3.3.0-beta.4 wire interoperability), Docker Compose RPC burst smoke
(10,000 requests, 0 errors), and WSL2 IBM Semeru OpenJ9 21 paired A/B verification.

---

# 0.9.2

Release date: November 29, 2026. Linux x64 correctness passed on EmaTech (OpenJ9 21,
`-XX:-UseJITServer`); Windows x64 and macOS ARM64 runtime behavior was not verified for
this release.

Align all ten supported production modules, parent POM, processor, enhancer, REST adapter
and native JARs to `0.9.2`, then regenerate clients. The optional REST adapter targets
`com.reactor:rust-java-rest:4.10.1`. Native ABI `3` and existing Java/JNI signatures are
unchanged; JNI remains the primary bridge.

## Changes

- **Provider-only application keep-alive:** `RustDubboLifecycle` holds one parked
  non-daemon thread while the native provider serves and releases it on `stop()` or
  failed consumer startup check, preventing `spring.main.web-application-type=none`
  applications from exiting immediately after startup (native business workers attach as
  daemon threads).
- **Codec & direct JSON updates:** Includes the generated codec, direct JSON ownership
  and native request updates, plus valid UTF-8 output for Hessian CESU-8 surrogate pairs
  in native scalar JSON lists.
- **Opt-in native arguments:** `-Areactor.dubbo.nativeArguments=true` stays opt-in
  (`false` by default) because it has no paired A/B performance qualification yet.
- **Historical `R-P05-HTTP-001` note:** Re-measurement under the concurrent paired
  EmaTech gate on November 28, 2026 did not reproduce the historical small-HTTP
  regression.

## Provenance & Verification

Native binaries and SBOMs were built from source revision
`adee462ec17a58e9dc7fbbc1b197b8c0d0e2133f` (release workflow run `46240113815`). Linux retains the GLIBC 2.17
minimum floor. The Linux x64 EmaTech verification gate completed `2026-11-29T09:39Z` with
Linux native SHA-256 `bf7833697a5bc7beffaa20d9af0d5e2748aae9b20d75068e8835d8869d73c071` and evidence archive SHA-256 `5ea62fc7c8692e64e56ecc1ea5e44a7b1f86b358944d16772be6fc27bccfe750`:
363 tests total (runtime 225, codegen 84, integration 20, interop 15, starter 9,
rest-adapter 8, apache-compat 1, packaging 1), 350 passed, 13 skipped, 0 failures,
0 errors. This correctness gate is not a cross-platform or all-default performance claim.

---

# 0.8.3

Fixes concurrent extraction of the packaged JNI library when multiple JVMs
start with the same user home. Each installer writes its own temporary file;
an atomic publication race is tolerated only if the installed bytes match.

Align Maven dependencies to `0.8.3`. Native binaries are unchanged from
`0.8.2`; Spring Dubbo JNI ABI remains `3`. The runtime gate for this fix is
scoped to EmaTech Linux x64. No new benchmark or other platform claim is made.

## 0.8.2

Stable release date: November 7, 2026. Linux x64 correctness passed on EmaTech;
Windows x64 and macOS ARM64 runtime behavior was not verified for this release.

Align all ten supported production modules, processor, enhancer and native JARs
to `0.8.2`, then regenerate clients. Generated codecs support standard Hessian
character strings and typed direct JSON fields. Direct JSON remains one-pass;
close unused results. Buffer retries reuse the response without replaying the RPC.

`-Areactor.dubbo.nativeArguments=true` is an opt-in annotation-processor option,
not a runtime property. Its default is `false`: unset builds retain generated Java
Hessian request encoding. Matching natives are required when enabled; missing
exports fail explicitly. Existing JNI signatures and native ABI `3` are unchanged.
Java business logic and request guards remain mandatory; no caching or bypass.

P05 acceptance covers only measured Dubbo workloads. Full HTTP remains **13/15,
not PASS**. **R-P05-HTTP-001** remains an open small HTTP control-route RPS/p99 risk
without an established product root cause. No whole-plan, all-default, all-endpoint
or all-platform performance acceptance is claimed. Native-argument default-off
does not itself prove equivalence to the measured configuration.

Windows x64, Linux x64 and macOS ARM64 natives were rebuilt from clean source
`984c1925f6b6efe17c5324f7802ddf3b95128a45`, build `42348372720`, in compile-only
mode. Linux retains the GLIBC 2.17 ceiling. No native rebuild is needed for this
release. The Linux x64 EmaTech correctness gate completed November 7, 2026 at
07:15 UTC with native SHA-256
`04e285ea10c3dcd96729b379605df19bc73d67cd8955f70515011178b620fb9f`.
Surefire reports contain runtime 217, codegen 74, starter 8 and integration 20:
319 tests total, 311 successful, 8 allocation checks skipped, zero failures/errors.
This correctness gate is not a new performance acceptance result.

Root provenance sets `release.ready=true` with `release.ready.scope=linux-x64`
and `runtime.verified.scope=linux-x64`. Global `runtime.verified=false` means that
not all supported platforms are runtime-verified; `linux-x64.runtime.verified=true`
records the verified platform. Windows/macOS runtime flags remain false and their
platform provenance remains release-not-ready. Native compilation alone does not
qualify their runtime behavior. These flags document evidence; the loader does
not read them or enforce a platform qualification gate. Rust sources and internal
tests remain private.

Native SBOM metadata is refreshed from the existing dependency inventory after
verifying the locked dependency graph is unchanged except workspace versions.
This is a metadata refresh, not a claim that SBOM generation or runtime tests ran
in the compile-only workflow.

Public push and stable `0.8.2` publication completed on November 7, 2026.
[Verified-distribution publication run `42352258715`](https://github.com/esasmer-dou/java-rust-dubbo-spring-boot/actions/runs/42352258715)
succeeded from `refs/heads/master` at `d9b9a1ff696432cccb2cb3ae0dcc9222c45f512a`;
`refs/tags/v0.8.2` identifies that published source. All 31 Maven POM/JAR files
passed fresh authenticated download and SHA-256 verification. The release asset
[publication-verification.json](https://github.com/esasmer-dou/java-rust-dubbo-spring-boot/releases/download/v0.8.2/publication-verification.json)
records those file hashes and the source commit. Publication does not extend the
Linux-only correctness scope, qualify the skipped allocation checks or close
**R-P05-HTTP-001**.

---

# 0.8.1

Release date: 2026-10-30.

## Generated Consumer Timeouts

The annotation processor now generates consumer wait budgets for interface
`@DubboMethod(timeoutMs = ...)` and field `@DubboReference(timeout = ...)`.
The first configured value wins: method > reference > route > global.
Synchronous, asynchronous, streamed and direct JSON consumers follow the same rule.

Method values must be positive. Canonical reference `0` inherits route/global
configuration; negative canonical values fail compilation. Apache-compatible
reference `-1` also means inheritance. References sharing interface/group/version
share a client and must use the same normalized reference timeout, including zero.
Conflicts fail compilation with both field names and values; different
groups or versions remain independent.

## Upgrade And Compatibility

Align all Spring Dubbo Maven modules, the annotation processor and enhancer plugin
to `0.8.1`, then rebuild the application to regenerate clients. Existing generated
clients keep working: old protected runtime overloads remain and delegate with a
zero method override, preserving their inherited timeout behavior.

Native ABI stays `3`. Packaged Windows DLL, Linux SO and macOS dylib bytes are
unchanged; their Maven coordinates advance to `0.8.1`. No native source or binary
change is part of this patch. Provider service/implementation deadlines are unchanged.

## Failure And Qualification Boundaries

Consumer timeout limits client waiting, not provider execution. It does not interrupt
or roll back running Java/DB work. Keep downstream deadlines, idempotency and explicit
failure handling; do not blindly retry a timed-out write. No automatic RPC replay is added.

For streamed/direct JSON results the budget covers full response-frame arrival,
not subsequent iterator consumption, projection or HTTP output. Resource ownership
remains bounded and must still be closed on failure or disconnect.
No new full-load, all-platform performance or zero-rejection guarantee is claimed.
Historical performance limitations and qualification evidence remain unchanged.

---

# 0.8.0

Release date: October 29, 2026.

## What Changed?

Typed direct JSON callbacks and the optional REST adapter can forward supported native results without building consumer row DTOs. One-pass streaming and bounded response ownership are explicit. Keep ordinary DTO decoding when Java must inspect or transform rows.

## How To Use It

1. Align your dependency versions with the release set below.
2. Rebuild the application. Use the native file packaged with the selected JAR; do not mix older DLL/SO files.
3. Choose the feature you need in the [usage guide](README.md). Optional features are not enabled automatically.
4. Validate under your own CPU, memory and traffic budgets. Do not blindly retry a timed-out write.

## Aligned Versions

REST/platform: 4.8.0; cache: 0.9.0; Dubbo: 0.9.0; Spring Dubbo: 0.8.0; agent: 0.7.1.
Sample applications: 0.8.0; shared model/interfaces: 0.5.0.
Native contracts are unchanged: REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6.

## Qualification Scope

Java business logic, reflection-free dispatch and bounded resources are preserved.
L1 is optional; a net memory reduction is not guaranteed for every workload.
Consumer warmup rejections remain a separate improvement item.
A fixed 2.695 ms writer p99 and zero consumer warmup rejections are not general product guarantees.
Measured correctness and error checks remain applicable. No new all-platform performance guarantee is claimed.

For GitHub Packages, match the Maven settings.xml server ID to the repository ID.
Use a token with read:packages and, when required, private repository access. SSH authenticates Git only.
