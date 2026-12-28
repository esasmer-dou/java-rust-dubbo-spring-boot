# java-rust-dubbo-spring-boot 0.17.0

## English

Eliminates JCA, Stream, codegen lambda, and eager Actuator/Micrometer class loading while keeping Spring Dubbo ABI 3.

- **Zero-JCA Staging & Codegen:** Pure-Java SHA-256 staging (-42 JCA classes) and compile-time Hessian2 defs (16 to 0 lambdas).
- **Lean Starter & Metrics:** Removes unused Jackson dep, adds autoconfigure metadata, and replaces 41 Micrometer lambdas.
- **Measured OpenJ9 Gains:** Cuts cold load by 146 classes (-13.9%, -2.8 MiB RSS, -17.5% startup) and starter RSS by 2.0 MiB.

---

## Türkçe

Spring Dubbo ABI 3 uyumluluğunu koruyarak JCA, Stream, codegen lambda ve gereksiz Actuator/Micrometer sınıf yükünü kaldırır.

- **Sıfır-JCA Staging ve Codegen:** Saf Java SHA-256 (-42 JCA sınıfı) ve derleme zamanı Hessian2 tanımları (16'dan 0 lambda).
- **Yalın Starter ve Metrikler:** Gereksiz Jackson bağımlılığı kalktı; autoconfigure metadata eklendi ve 41 lambda silindi.
- **Ölçülü OpenJ9 Kazancı:** Soğuk açılışta 146 sınıf (-%13,9, -2,8 MiB RSS, -%17,5 süre) ve starter RSS'te 2,0 MiB düşüş.
