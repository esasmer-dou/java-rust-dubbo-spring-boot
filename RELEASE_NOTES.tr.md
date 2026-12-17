# 0.15.0

Yayın tarihi: 17 Aralık 2026.

Tüm açık API sözleşmelerini, iş mantığı sınırlarını ve Native ABI `3` uyumluluğunu
koruyarak `0.10.0`–`0.15.0` arası tüm dahili çalışma zamanı, codec ve Rust aktarım
iyileştirmelerini sunan **java-rust-dubbo-spring-boot** performans sürümüdür.

## Öne Çıkanlar

- **Kanonik Tarih, Ondalık ve Enum Kodlayıcıları:** Önceden kodlanmış sınıf tanımları ve
  yeniden kullanılabilir UTF-8 çözümleme tamponları ile zengin DTO işlem hacmi +%6,58
  arttı; CPU/istek -%6,11, medyan gecikme -%6,02 ve tepe RSS -3,93 MiB azaldı.
- **Tembel Native JSON Akışı:** Native JSON liste projeksiyonlarında kompakt yanıt üst
  verisi sorgulaması eklenerek gereksiz doğrudan tampon ve çözücü tahsisleri kaldırıldı
  (+%3,51 işlem hacmi, -%3,44 CPU/istek, -7,36 MiB tepe RSS).
- **Native Aktarım ve Çalışma Zamanı Verimliliği:** Şeritli bekleyen yanıt tabloları,
  önbellekli DTO çağrı planları, ASCII hızlı metin yolları, tek-JNI senkron çağrı ve
  kapasite rezervasyonu sertleştirilmiş havuzlu aktarım tamponları dahildir.
- **Ekosistem Hizalaması:** Desteklenen on üretim modülünü, parent POM'u, processor,
  enhancer, REST adaptörü (`com.reactor:rust-java-rest:4.16.0`) ve native JAR'ları
  `0.15.0` sürümüne hizalayıp istemcileri yeniden üretin. `java-rust-dubbo` `0.16.0`,
  `java-rust-cache` `0.16.0` ve `java-rust-glowroot-agent` `0.10.0` ile
  uyumludur.

## Provenance ve Doğrulama

Windows x64, Linux x64 (GLIBC 2.17+) ve macOS ARM64 native dosyaları ile SBOM'lar
`25abc562b07d6301aec0cd56423a8d0e2b698c18` kaynak revizyonundan (`49965791122` yayın çalışması) üretildi; platformlar
arası paketleme testleri, canlı Apache Dubbo 3.3.0-beta.4 tel uyumluluk testleri, Docker
Compose RPC burst testi (10.000 istek, 0 hata) ve WSL2 IBM Semeru OpenJ9 21 eşli A/B
doğrulamalarından geçti.

---

# 0.9.2

Yayın tarihi: 29 Kasım 2026. Linux x64 doğruluk kabulü EmaTech üzerinde geçti
(OpenJ9 21, `-XX:-UseJITServer`); Windows x64 ve macOS ARM64 çalışma zamanı davranışları
bu sürümde doğrulanmadı.

Desteklenen on üretim modülünü, parent POM'u, processor, enhancer, REST adaptörü ve
native JAR'ları `0.9.2` sürümüne hizalayın; istemcileri yeniden üretin. İsteğe bağlı
REST adaptörü `com.reactor:rust-java-rest:4.10.1` ile uyumludur. Native ABI `3` ve mevcut
Java/JNI imzaları değişmez; JNI birincil köprü olarak kalır.

## Değişiklikler

- **Yalnız-provider yaşam döngüsü koruması:** Native iş worker'ları JVM'e daemon thread
  olarak bağlandığından `RustDubboLifecycle`, native provider hizmet verirken park edilmiş
  tek bir non-daemon thread tutar ve `stop()` veya başarısız consumer açılış kontrolünde
  serbest bırakır. Böylece `spring.main.web-application-type=none` uygulamaları açılışta
  hemen kapanmaz.
- **Codec ve direct JSON güncellemeleri:** Üretilmiş codec, direct JSON sahipliği ve
  native istek güncellemeleri ile native skaler JSON listelerinde Hessian CESU-8 surrogate
  çiftlerinin geçerli UTF-8 olarak yazılması dahildir.
- **İsteğe bağlı native argümanlar:** `-Areactor.dubbo.nativeArguments=true`, henüz eşli
  A/B performans ölçümü bulunmadığı için varsayılan `false` olarak isteğe bağlı kalır.
- **Geçmiş `R-P05-HTTP-001` notu:** 28 Kasım 2026'da eşzamanlı paired EmaTech kapısında
  yeniden ölçülmüş ve geçmiş küçük-HTTP gerilemesi tekrarlanmamıştır.

## Provenance ve Doğrulama

Native ikili dosyalar ve SBOM'lar `adee462ec17a58e9dc7fbbc1b197b8c0d0e2133f` kaynak revizyonundan (`46240113815`
yayın çalışması) üretildi. Linux GLIBC 2.17 tabanı korunur. Linux x64 EmaTech doğrulama
kapısı `2026-11-29T09:39Z` tarihinde Linux native SHA-256 `bf7833697a5bc7beffaa20d9af0d5e2748aae9b20d75068e8835d8869d73c071` ve kanıt arşivi
SHA-256 `5ea62fc7c8692e64e56ecc1ea5e44a7b1f86b358944d16772be6fc27bccfe750` ile tamamlandı: toplam 363 test (runtime 225, codegen 84,
integration 20, interop 15, starter 9, rest-adapter 8, apache-compat 1, packaging 1),
350 başarılı, 13 atlandı, 0 hata/başarısızlık. Bu doğruluk kontrolü tüm platformlar veya
tüm iş yükleri için performans kabulü iddiası değildir.

---

# 0.8.3

Birden çok JVM aynı kullanıcı diziniyle açıldığında oluşabilen JNI kurulum
hatası düzeltildi. Her kurulum ayrı bir geçici dosya kullanır. Diğer JVM dosyayı
önce yerleştirdiyse kurulum, yalnızca içerik eşleştiğinde başarılı sayılır.

Maven bağımlılıklarını `0.8.3` sürümüne hizalayın. Native dosyalar `0.8.2` ile
aynıdır. Spring Dubbo JNI ABI `3` korunur. Bu düzeltmenin çalışma zamanı kontrolü
EmaTech Linux x64 ile sınırlıdır; yeni performans iddiası yoktur.

## 0.8.2

Kararlı sürüm tarihi: 7 Kasım 2026. Linux x64 doğruluk kabulü EmaTech üzerinde geçti;
Windows x64 ve macOS ARM64 runtime davranışları bu sürüm için doğrulanmadı.

Desteklenen on üretim modülünü, processor, enhancer ve native JAR'ları `0.8.2`
sürümüne hizalayın; istemcileri yeniden üretin. Üretilmiş codec standart Hessian
karakter metnini ve tipli direct JSON alanlarını destekler. Direct JSON tek
geçişlidir; kullanılmayan sonucu kapatın. Buffer tekrar yazımı aynı yanıtı kullanır,
RPC'yi tekrarlamaz.

`-Areactor.dubbo.nativeArguments=true` isteğe bağlı annotation-processor seçeneğidir;
runtime ayarı değildir. Varsayılan `false` kalır; seçenek verilmezse üretilmiş Java
Hessian istek kodlaması korunur. Açıldığında eşleşen native zorunludur; eksik export
açık hata verir. Mevcut JNI imzaları ve ABI `3` değişmez. Java iş mantığı ve istek
guard'ları zorunludur; önbellek veya bypass eklenmez.

P05 kabulü yalnız ölçülen Dubbo iş yüklerini kapsar. Tam HTTP **13/15; PASS
değildir**. **R-P05-HTTP-001**, kanıtlanmış ürün kök nedeni olmadan açık kalan küçük
HTTP kontrol rotası RPS/p99 riskidir. Tüm plan, varsayılanlar, endpoint'ler veya
platformlar için performans kabulü iddia edilmez. Native argümanların kapalı olması
tek başına ölçülen yapılandırmayla eşdeğerlik kanıtlamaz.

Windows x64, Linux x64 ve macOS ARM64 native dosyaları temiz kaynak
`984c1925f6b6efe17c5324f7802ddf3b95128a45` üzerinden, `42348372720` numaralı
compile-only build ile yeniden üretildi. Linux GLIBC 2.17 sınırı korunur. Bu dağıtım
sürümü için native rebuild gerekmez. Linux x64 EmaTech doğruluk kontrolü 7 Kasım
2026, 07:15 UTC'de tamamlandı. Native SHA-256:
`04e285ea10c3dcd96729b379605df19bc73d67cd8955f70515011178b620fb9f`.
Surefire raporlarında runtime 217, codegen 74, starter 8 ve integration 20 test var:
toplam 319 test, 311 başarılı, 8 allocation kontrolü atlandı; hata/başarısızlık yok.
Bu doğruluk kabulü yeni bir performans kabulü değildir.

Kök provenance içinde `release.ready=true`, `release.ready.scope=linux-x64` ve
`runtime.verified.scope=linux-x64` bulunur. Genel `runtime.verified=false`, tüm
platformların runtime kabulü olmadığı anlamındadır; `linux-x64.runtime.verified=true`
doğrulanan platformu belirtir. Windows/macOS runtime bayrakları false kalır ve bu
platformların provenance dosyaları yayına hazır kabul edilmez. Derleme başarısı
runtime kabulü değildir. Bu alanlar kanıtı belgeler; loader bunları okumaz veya
platform kabulü için zorunlu kontrol uygulamaz. Rust ve iç testler private kalır.

Native SBOM metadata'sı, kilitli bağımlılık grafiğinde yalnız workspace sürümlerinin
değiştiği doğrulandıktan sonra mevcut envanterden güncellenir. Compile-only workflow'da
SBOM üretildiği veya runtime testi çalıştığı iddia edilmez.

Public push ve kararlı `0.8.2` yayını 7 Kasım 2026'da tamamlandı.
[Doğrulanmış dağıtım yayın çalışması `42352258715`](https://github.com/esasmer-dou/java-rust-dubbo-spring-boot/actions/runs/42352258715),
`refs/heads/master` üzerindeki `d9b9a1ff696432cccb2cb3ae0dcc9222c45f512a`
commit'iyle başarılı oldu; `refs/tags/v0.8.2` yayımlanan kaynağı gösterir. Toplam
31 Maven POM/JAR dosyası yeniden, kimlik doğrulamalı indirilip SHA-256 ile doğrulandı.
Release dosyası
[publication-verification.json](https://github.com/esasmer-dou/java-rust-dubbo-spring-boot/releases/download/v0.8.2/publication-verification.json),
dosya hash'lerini ve kaynak commit'ini kaydeder. Yayın, yalnız Linux için olan
doğruluk kabulünü genişletmez, atlanan allocation kontrollerini doğrulamaz veya
**R-P05-HTTP-001** riskini kapatmaz.

---

# 0.8.1

Yayın tarihi: 2026-10-30.

## Üretilmiş Consumer Zaman Aşımı

Annotation processor artık interface üzerindeki `@DubboMethod(timeoutMs = ...)`
ve field üzerindeki `@DubboReference(timeout = ...)` için consumer bekleme bütçesi
üretir. İlk tanımlanan değer geçerlidir: metot > reference > route > genel ayar.
Senkron, asenkron, streamed ve direct JSON istemcileri aynı kurala uyar.

Metot değeri pozitif olmalıdır. Canonical reference için `0` route/genel ayarı
kullanır; negatif değer derleme hatasıdır. Apache uyumlu reference için `-1` de
miras alma anlamına gelir. Interface/group/version aynıysa reference'lar tek
istemciyi paylaşır; sıfır dahil normalize edilmiş reference süreleri aynı olmalıdır.
Çakışmada derleme durur; mesaj iki alanı ve değerlerini gösterir.
Group veya version farklıysa istemciler bağımsızdır.

## Yükseltme Ve Uyumluluk

Tüm Spring Dubbo Maven modüllerini, annotation processor ve enhancer plugin'i
`0.8.1` sürümüne hizalayın. İstemcileri yeniden üretmek için uygulamayı derleyin.
Eski üretilmiş istemciler çalışmaya devam eder: protected runtime overload'ları
korunur ve sıfır metot override'ı ile delege ederek miras alınan süreyi kullanır.

Native ABI `3` kalır. Paketlenmiş Windows DLL, Linux SO ve macOS dylib baytları
değişmez; Maven koordinatları `0.8.1` olur. Bu yama native kaynak veya binary
değişikliği içermez. Provider servis/implementasyon deadline'ları değişmez.

## Hata Ve Kabul Sınırları

Consumer timeout'u provider çalışmasını değil client beklemesini sınırlar.
Çalışan Java/DB işini kesmez veya geri almaz. Alt bağımlılık sürelerini, idempotency
ve açık hata yönetimini koruyun; timeout alan yazmayı kontrolsüz tekrarlamayın.
Otomatik RPC tekrarı eklenmez.

Streamed/direct JSON sonuçlarda bütçe yanıt paketinin tamamı gelene kadardır;
sonraki iterator tüketimi, projection veya HTTP çıktısını kapsamaz. Kaynak sahipliği
sınırlı kalır; hata veya bağlantı kopmasında kaynaklar yine kapatılmalıdır.
Yeni bir tam-yük, tüm-platform performans veya sıfır-ret garantisi verilmez.
Tarihsel performans sınırlamaları ve kabul kanıtları değişmez.

---

# 0.8.0

Yayın tarihi: 29 Ekim 2026.

## Ne Değişti?

Tipli direct JSON callback ve isteğe bağlı REST adaptörü, desteklenen sonuçları consumer tarafında satır DTO'ları oluşturmadan aktarabilir. Tek geçişli okuma ve sınırlı yanıt sahipliği açıkça tanımlıdır. Java satırları inceleyecek veya dönüştürecekse normal DTO çözümlemesini kullanın.

## Nasıl Kullanırım?

1. Proje sürümünü ve bağımlılıklarını aşağıdaki hizalı sürümlere güncelleyin.
2. Uygulamayı yeniden derleyin. JAR içindeki native dosyayı kullanın; eski DLL/SO dosyasını karıştırmayın.
3. İhtiyacınız olan özelliği [kullanım rehberinden](README.md) seçin. İsteğe bağlı özellikler kendiliğinden açılmaz.
4. Kendi CPU, bellek ve trafik sınırlarınızda doğrulayın. Timeout alan yazma çağrısını körlemesine tekrar göndermeyin.

## Sürüm Eşleşmesi

REST/platform: 4.8.0; cache: 0.9.0; Dubbo: 0.9.0; Spring Dubbo: 0.8.0; agent: 0.7.1.
Örnek uygulamalar: 0.8.0; ortak model/arayüzler: 0.5.0.
Native sözleşmeler değişmedi: REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6.

## Kabul Kapsamı

Java iş mantığı, sıfır-reflection yaklaşımı ve sınırlı kaynak kullanımı korunur.
L1 isteğe bağlıdır; her iş yükünde net bellek düşüşü garanti edilmez.
Isınma sırasında consumer retleri ayrıca izlenecek bir iyileştirme alanıdır.
Writer için 2,695 ms mutlak p99 ve consumer için sıfır ısınma reti genel bir ürün garantisi değildir.
Ölçüm aşamasındaki doğruluk ve hata kontrolleri korunur. Yeni bir tüm-platform performans garantisi verilmez.

GitHub Packages indirmek için Maven settings.xml içindeki repository kimliği ile server kimliğini eşleştirin.
Token, read:packages yetkisine ve gerekiyorsa private repository erişimine sahip olmalıdır. SSH yalnız Git erişimini sağlar.
