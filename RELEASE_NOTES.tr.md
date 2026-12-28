# java-rust-dubbo-spring-boot 0.17.0

Spring Dubbo ABI 3 uyumluluğunu koruyarak JCA, Stream, codegen lambda ve gereksiz Actuator/Micrometer sınıf yükünü kaldırır.

- **Sıfır-JCA Staging ve Codegen:** Saf Java SHA-256 (-42 JCA sınıfı) ve derleme zamanı Hessian2 tanımları (16'dan 0 lambda).
- **Yalın Starter ve Metrikler:** Gereksiz Jackson bağımlılığı kalktı; autoconfigure metadata eklendi ve 41 lambda silindi.
- **Ölçülü OpenJ9 Kazancı:** Soğuk açılışta 146 sınıf (-%13,9, -2,8 MiB RSS, -%17,5 süre) ve starter RSS'te 2,0 MiB düşüş.
