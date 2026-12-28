# Değişiklik Kaydı

## 0.17.0 - 2026-12-28

Spring Dubbo ABI 3 uyumluluğunu koruyarak JCA, Stream, codegen lambda ve gereksiz Actuator/Micrometer sınıf yükünü kaldırır.

- **Sıfır-JCA Staging ve Codegen:** Saf Java SHA-256 (-42 JCA sınıfı) ve derleme zamanı Hessian2 tanımları (16'dan 0 lambda).
- **Yalın Starter ve Metrikler:** Gereksiz Jackson bağımlılığı kalktı; autoconfigure metadata eklendi ve 41 lambda silindi.
- **Ölçülü OpenJ9 Kazancı:** Soğuk açılışta 146 sınıf (-%13,9, -2,8 MiB RSS, -%17,5 süre) ve starter RSS'te 2,0 MiB düşüş.

## 0.16.0 - 2026-12-23

ABI 3 üzerinde native Dubbo FFI/Hessian2 güvenliğini sertleştirir, Micrometer entegrasyonu ve otomatik public mirror eşitlemesi ekler.

- **FFI ve Hessian2 Güvenliği:** 27 JNI export'u sarıldı, Hessian2 derinlik sınırı (128) kondu ve 4 fuzz hedefi eklendi.
- **Micrometer ve Bütçeler:** Micrometer `MeterBinder` ile 41 native metrik açıldı; `bytes/req` ve GC kapıları eklendi.
- **Release Eşitleme:** Temiz public mirror senkronizasyonu eklendi; platform 4.17.0, Dubbo 0.17.0 ve agent 0.11.0 ile uyumludur.

## 0.15.0 - 2026-12-17

ABI 3 uyumluluğunu koruyarak Hessian2 codec'lerini, lazy native JSON akışını ve tampon havuzlarını optimize eder.

- **Hessian2 Codec'leri:** Yeniden kullanılabilir UTF-8 tamponlarıyla DTO hızı +%6,58 arttı; CPU -%6,11, tepe RSS -3,93 MiB düştü.
- **Lazy JSON Akışı:** Kompakt üst veri okuma gereksiz tahsisleri kaldırdı (+%3,51 hız, -%3,44 CPU/istek, -7,36 MiB tepe RSS).
- **Aktarım ve Hizalama:** Havuz tampon rezervasyonu sertleştirildi; platform 4.16.0, Dubbo 0.16.0 ve agent 0.10.0 ile uyumludur.

## 0.14.0 - 2026-12-16

Konumsal Hessian2 çözümleme ve hafif native aktarım ile hem senkron hem asenkron Dubbo RPC yollarını hızlandırır.

- **Konumsal Codec:** Önceden kodlanmış sınıf tanımları ve geçici tamponlar çağrı başı alan adı aramalarını kaldırır.
- **Aktarım ve Kazanımlar:** Senkronda +%8,8 RPS (-%12,2 p50, -4,4 MiB RSS), asenkronda +%6,8 RPS ve -15,2 MiB tepe RSS sağlar.
- **Ekosistem Hizalaması:** ABI 3'ü koruyarak platform 4.15.0, Dubbo 0.15.0, cache 0.15.0 ve agent 0.9.0 ile uyumludur.

## 0.13.0 - 2026-12-13

Native aktarım ve üretilen çalışma zamanında RPC başı görev oluşturmayı ve gereksiz tampon tahsislerini kaldırır.

- **Native Aktarım:** Bağlantı bazlı vektörel yazma, beklemesiz cache'ler ve havuzlu asenkron JNI yolu ekler.
- **Performans ve JIT:** Ayrıştırılan yönlendirme ve havuzlu yazıcılar +%10,4 RPS, -%5,4 p99, -%9,6 CPU ve -%13,1 JIT sunar.
- **Sürüm Hizalaması:** Tüm modülleri REST 4.14.0 ve Dubbo 0.14.0 ile 0.13.0'a yükseltir; ABI 3 değişmez.

## 0.12.0 - 2026-12-12

Mevcut sözleşmeleri değiştirmeden native JNI aktarımını ve üretilen Java RPC çalışma zamanını hızlandırır.

- **Kritik Yol:** OpenJ9 21'de +%11,47 RPS (1.579 -> 1.760), -%57,69 p99 (5,21 ms) ve istek başı -%10,22 CPU sağlar.
- **Bellek ve JIT:** Tepe belleği 18,86 MiB, OpenJ9 JIT derlenmiş kod boyutunu ise %8,8 (-77,7 KB) azaltır.
- **Sürüm Uyumu:** Modülleri REST 4.13.0 ve Dubbo 0.13.0 ile 0.12.0'a hizalar; native ABI 3 korunur.

## 0.11.1 - 2026-12-12

RPC başı JNI yükünü azaltmak için thread bazlı sabit tampon dilimleri ekler ve 0.11.0 metrik eksiğini giderir.

- **Thread Tamponları:** Taşma büyümeli 16 KiB sabit doğrudan dilimler RPC başı DirectByteBuffer tahsislerini kaldırır.
- **Metrik ve Kazanım:** providerOutputHandles sayımını düzeltir; +%2,07 RPS, -%2,04 CPU ve -39,93 MiB tepe RSS sunar.
- **Sürüm Uyumu:** Modülleri REST 4.12.0 ve Dubbo 0.12.0 ile 0.11.1'e hizalar; native ABI 3 değişmez.

## 0.10.0 - 2026-11-30

Sıfır kopyalı ASCII hızlı yolu ve sınırlı çözücü havuzu ile Hessian2 çözümleme performansını artırır.

- **Sıfır Kopya Çözümleme:** Hessian2Codec'e ASCII metin hızlı yolu ve yeniden kullanılabilir çözücü havuzu ekler.
- **Ölçülen Kazanımlar:** OpenJ9 21 üzerinde +%14,75 RPS, -%12,37 p99 gecikme ve -2,23 MiB kararlı RSS sağlar.
- **Sürüm Uyumu:** Modülleri REST 4.11.0 ve Dubbo 0.11.0 ile 0.10.0'a hizalar; native ABI 3 korunur.

## 0.9.2 - 2026-11-29

Yalnızca provider çalıştıran uygulamaların yaşam döngüsünü kararlı kılar ve JSON/UTF-8 codec işlemesini iyileştirir.

- **Provider Yaşam Döngüsü:** web-application-type=none uygulamaları kapanışa kadar keep-alive thread ile ayakta tutar.
- **Codec ve JSON:** Skaler JSON listelerindeki CESU-8 surrogate çiftlerini geçerli UTF-8 yazar; nativeArguments opsiyoneldir.
- **Sürüm Uyumu:** Modülleri 0.9.2'ye hizalar (0.9.0/0.9.1 yerine geçer); ABI 3 ve JNI köprüsü değişmez.

## 0.8.1 - 2026-10-30

Senkron, asenkron, akışlı ve doğrudan JSON Dubbo istemcileri için derleme zamanında consumer zaman aşımı ekler.

- **Zaman Aşımı Önceliği:** Provider işini kesmeden method > reference > route > global sırasıyla bekleme bütçesi üretir.
- **Derleme Doğrulaması:** Pozitif metot süresi zorlar, 0/-1 ile kalıtım alır ve paylaşılan istemci çakışmalarını reddeder.
- **Sürüm Uyumu:** Modülleri, processor ve enhancer'ı değişmeyen native kütüphaneler ve ABI 3 ile 0.8.1'e hizalar.

## 0.8.0 - 2026-10-29

Consumer satır DTO'su oluşturmadan akış sağlamak için opsiyonel tipli doğrudan JSON geri çağrıları ve REST iletimi ekler.

- **Doğrudan JSON Akışı:** Sınırlı sahiplikle sonuçları tek geçişte iletir; dönüşüm gerektiğinde standart DTO çözümlemeyi korur.
- **Mimari Güvence:** Java iş mantığını, reflection'sız yönlendirmeyi ve isteğe bağlı L1 cache desteğini korur.
- **Ekosistem Hizalaması:** 0.8.0'ı platform 4.8.0, cache 0.9.0, Dubbo 0.9.0 ve agent 0.7.1 ile hizalar (ABI 3 korunur).

## 0.7.0 - 2026-10-16

Provider metot süre sınırları ekler, Hessian2 uyumluluk sorunlarını çözer ve provider telemetri SPI'ını sunar.

- **Metot Süre Sınırları:** @DubboMethod kuyruk ve asenkron tamamlamayı sınırlar; Java bitene dek native tamponları korur.
- **Hessian2 ve Akış:** Kesirli double çözümlemeyi ve referans tablosunu düzeltir; tek geçişli bellek penceresini sınırlar.
- **Telemetri ve Uyum:** Glowroot 0.7.0 adapter'ı için SPI ekler; tüm modülleri ABI 3 korunarak 0.7.0'a yükseltir.

## 0.6.0 - 2026-09-30

Büyük ve salt okunur List<T> yanıtları için @DubboStreamed ile consumer tarafında artımlı akış yolunu tamamlar.

- **Artımlı Çözümleme:** DubboStreamingResult<T>, List<T> sözleşmesini bozmadan DTO'ları tek geçişte sırayla çözer.
- **Kesin Temizlik:** Tamamlanma, kapatma, hata veya bağlantı kopmasında native yanıt sahipliğini serbest bırakır.
- **Sürüm Uyumu:** Tüm paketleri ABI 3 korunarak Windows x64, Linux x64 ve macOS ARM64 için 0.6.0 sürümüne yükseltir.

## 0.5.0 - 2026-09-29

Büyük salt okunur sonuçlar için opsiyonel provider akışı ve sıfır kopyalı istek argümanı dilimleme sunar.

- **Doğrudan Kodlama:** DubboStreamingList<T> satırları doğrudan yanıta yazar; istek argümanında mükerrer kopyayı kaldırır.
- **Kaynak ve Güvenlik:** İmleç ve native tutamaçları kesin kapatır; iş istisnası ayrıntılarını korur.
- **Sürüm Uyumu:** Tüm modülleri Win, Linux ve macOS'ta değişmeyen List<T> sözleşmesi ve ABI 3 ile 0.5.0'a yükseltir.

## 0.4.1 - 2026-09-07

Dubbo çağrılarında genel framework hatası yerine yapılandırılmış provider iş istisnası ayrıntılarını korur.

- **Yapılandırılmış Hatalar:** Mesaj, tür ve sınırlı neden zincirini stack trace olmadan DubboRemoteBusinessException ile taşır.
- **Çalışma Uyumu:** Senkron ve CompletableFuture yollarında Rust ile Apache Dubbo arasında tutarlı çalışır.
- **Sürüm Uyumu:** Tüm paketleri değişmeyen Java sözleşmeleri, ayarlar ve ABI 3 ile 0.4.1 sürümüne yükseltir.

## 0.4.0 - 2026-09-03

M serisi Mac'lerde ARM64 Java 21 uygulamaları için native Apple Silicon macOS desteği ekler.

- **Apple Silicon Paketi:** macOS 11+ ARM64 JDK'lar için java-rust-dubbo-native-macos-aarch64 paketini sunar.
- **Doğrulanmış Paketleme:** ARM64 Mach-O yapısını, sistem bağımlılıklarını, kod imzalamayı ve JNI yüklemesini onaylar.
- **Sürüm Uyumu:** İşletim sistemi başına tek native paketle 0.4.0'a yükseltin; sözleşmeler ve ABI 3 değişmez.

## 0.3.1 - 2026-08-30

Derleme zamanı annotation processor kaynak düzeyi bildirimini aktif derleyiciye uyarlayarak IDE hatalarını giderir.

- **IDE Uyumluluğu:** Java 21 derlemelerinde NetBeans 17'deki @DubboReference hatalı ayrıştırma uyarılarını kaldırır.
- **Sürüm Uyumu:** Sürümü 0.3.1 yapıp Maven'i yenileyin; reflection'sız kod üretimi ve ABI 3 değişmez.

## 0.3.0 - 2026-08-30

Resmî Apache Dubbo ile sorunsuz birlikte çalışmak için annotation'ları com.reactor.rust.dubbo.annotation paketine taşır.

- **Ayrıştırılmış Paket:** Geçişlerde çakışmayı önlemek için starter içindeki org.apache.dubbo.* sınıflarını kaldırır.
- **Geçiş Desteği:** Üç annotation import'unu güncelleyin veya opsiyonel apache-compat-annotations paketini kullanın.
- **Sürüm Uyumu:** Sözleşmeler, reflection'sız kod üretimi, ağ formatı ve ABI 3 değişmeden kalır.

## 0.2.1 - 2026-08-30

Bağlı oldukları Spring bean'i devre dışı kaldığında koşullu Dubbo consumer'ların tamamen pasif kalmasını sağlar.

- **Koşullu Yaşam Döngüsü:** Devre dışı @ConditionalOnProperty veya profil referansları bağlantı ve rota tanımı açmaz.
- **Lazy Başlatma:** Native istemciyi yalnızca ilk aktif enjeksiyonda oluşturur; ABI 3 ve sözleşmeler korunur.

## 0.2.0 - 2026-08-29

Tek bir Spring Boot consumer'ının farklı Dubbo provider uygulamalarına bağlanabilmesi için sözleşme bazlı yönlendirme ekler.

- **Rota Yapılandırması:** Her interface + group + version için ortak runtime üzerinde ayrı bağlantı ve zaman aşımı tanımlar.
- **Dayanıklı İletim:** Kopuk soketleri RPC tekrarı olmadan atlar ve require-explicit-routes=true denetimini destekler.
- **Sağlık ve Metrikler:** unreadyClients sağlık detayı ve bekleme metrikleri ekler; ABI 3 ve kod üretimi değişmez.

## 0.1.0 - 2026-08-28

Reflection'sız Dubbo codec'leri ve sınırlı Rust Tokio veri katmanıyla ilk 0.1.0 kararlı sürümünü sunar.

- **Çekirdek Veri Katmanı:** @EnableDubbo, @DubboReference ve @DubboService ile micro, balanced ve throughput profilleri sunar.
- **Platform Desteği:** Windows x64 ve Linux x64 (GLIBC 2.17) üzerinde Java 21, Spring Boot 3 ve ABI 3 gerektirir.
