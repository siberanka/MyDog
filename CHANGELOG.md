# Değişiklik günlüğü

## 1.7.6 - 2026-08-16

- Bulunamayan köpeklerin paylaşılan arka plan taraması sürerken `/köpek çağır` yeniden kullanılabilir. Yüklü ve konumu doğrulanmış köpekler oyuncunun güncel güvenli konumuna tekrar çağrılır; mevcut tarama/abonelik durdurulmaz, yeniden başlatılmaz ve chunk callback'indeki köpekler çift işlenmez.
- Kayıtlı chunk'ta bulunamayan köpekler için kısa süre/bayt/chunk tavanlı tarama kaldırıldı. Kara listedeki dünyalar hariç, dünya sınırlarıyla kesişen bütün mevcut `entities` region dosyaları tek, paylaşılan ve devam eden salt-okunur geçişte aranır.
- Tarama kapsamı sınırsız kalırken kaynak tüketimi `RecoveryIO.MebibytesPerSecond` ve `PauseMillisBetweenRegions` ile oran sınırlanır. Disk/NBT işi düşük öncelikli tek daemon işçide yürür; Bukkit nesneleri asenkron threade taşınmaz ve eşzamanlı komutlar aynı taramaya abone olur.
- Tek geçiş bütün kayıtlı köpek UUID + sahip UUID çiftlerini tazeler. Bulunan chunk merkezleri `dogs.yml` belleğine işlenir, gerçek kurt yüklendiğinde kesin konum kaydedilir; sonraki çağrı önce bu chunk'ı doğrudan dener.
- Bir köpek bulunduğunda tam dünya taramasının bitmesi beklenmeden chunk asenkron yüklenir, UUID/sahiplik/canlılık/bölge kuralları tekrar doğrulanır ve oyuncuya bulundu/çağrıldı mesajı gönderilir.
- Dünya sınırı filtresi, ilerlemeli sonuç, yanlış sahip ve iç içe UUID reddi, eski 512-region eşiğinin üzerinde kesintisiz tarama, kooperatif kapanış ve bozuk NBT senaryoları regression testleriyle kapsandı.

## 1.7.5 - 2026-08-15

- `/köpek çağır`, canlı UUID indekslerinde bulunamayan köpekleri önce son görüldükleri dünyanın, ardından kara listede olmayan yüklü dünyaların salt-okunur `entities` region dosyalarında UUID ile arar.
- Region araması Bukkit dünya API'sine asenkron erişmez: tek düşük öncelikli daemon işçi, bir çalışan ve bir bekleyen iş sınırı, 8 saniye, 32 dünya, dünya başına 128/toplam 512 region, 16.384 chunk, 128 MiB sıkıştırılmış ve 128 MiB açılmış veri bütçeleriyle çalışır.
- NBT okuyucu yalnızca kök entity UUID/type alanlarını kabul eder; iç içe sahip UUID'leri eşleşme saymaz. Bozuk derinlik, koleksiyon uzunluğu, sıkıştırma, dış dosya, yol ve I/O girdileri kapalı kalır ve hiçbir dünya dosyası yazılmaz.
- Bulunan chunk Paper'ın eşzamansız, üretimsiz API'siyle açılır; gerçek kurt UUID'si, sahibi, canlılığı ve ışınlanma politikası ana thread'de yeniden doğrulanır. MyDog ticket'ı başarı, hata, zaman aşımı ve kapanışta bırakılır; önceden kapalı chunk için unload istenir.
- Kurtarma kuyruğu dolarsa veya güvenlik bütçesine ulaşırsa thread bloklamadan mevcut `LastSeen` yoluna dönülür; tek özet tanılama kaydı dosya/chunk/bayt/süre ve hata sayaçlarını içerir.
- Kayıtlı bir köpek `UNLOAD` veya `DEATH` dışında `PLUGIN`, `MERGE`, `DISCARD` gibi bir nedenle kaldırılırsa neden ve son chunk, hata döngüsü oluşturmayan `MANAGED_DOG_ENTITY_REMOVED` kaydına yazılır.

## 1.7.4 - 2026-08-15

- Yüklü MyDog kurtları, yalnızca sunucunun global UUID tablosuna bağlı kalmadan entity yükleme/boşaltma yaşam döngüsüyle izlenir; Leaf/Paper türevlerinde geçici global indeks kaybı çağırmayı bozmaz.
- Hızlı canlı-köpek indeksi kaçırırsa dünya başına sabit maliyetli UUID sorgusu kullanılır. Entity/chunk taraması, periyodik görev veya zorla chunk yükleme eklenmedi.
- Eklenti başlangıcında bulunan kayıtlı kurtların gerçek konumları tek birleştirilmiş kayıt işlemiyle tazelenir; böylece eski `LastSeen` chunk'ına yönelme engellenir.
- Eski entity'nin gecikmiş unload olayı, aynı UUID için daha yeni yüklenmiş entity kaydını silemez; geçersiz kayıtlar ilk erişimde kendiliğinden atılır.

## 1.7.3 - 2026-08-15

- `/köpek çağır` aynı kaynak chunk'ı gösteren köpek kayıtlarını tek yükleme işlemi altında toplar; aynı bayat konum için köpek başına iki saniyelik tekrar ve gereksiz ticket döngüsü kaldırıldı.
- Entity yükleme olayı boş listeyle gelse bile tamamlanmış kabul edilir. Chunk'ta bulunmayan UUID'ler zaman aşımı diye yanlış sınıflandırılmak yerine tek `TELEPORT_STALE_DOG_LOCATION` kaydında, sınırlı entity özetiyle raporlanır.
- Yüklenen MyDog kurtlarının gerçek konumu olay anında ve temiz sunucu kapanışından hemen önce kaydedilir; ertelenmiş `dogs.yml` yazımı kaybolmadan en geç üç dakika içinde birleştirilerek tamamlanır.
- WildStacker'ın iptal edilebilir `EntityStackEvent` olayı çalışma anında bağlanır; kayıtlı MyDog UUID'si kaynak veya hedef olduğunda birleşme engellenir. Entegrasyon WildStacker load/unload ve MyDog reload akışlarında güvenle yeniden kurulur.
- Kurtla doğrudan etkileşimdeki eski konum yardımcısının yalnızca konumu okuması düzeltildi; artık event'in doğrulanmış konumunu gerçekten kaydeder.

## 1.7.2 - 2026-08-15

- `/köpek çağır` sırasında asenkron chunk geleceğinin entity kayıtlarından önce tamamlanması nedeniyle kapalı chunk'lardaki köpeklerin yanlışlıkla yüklenemedi sayılması giderildi.
- Chunk ve entity yükleme sırası artık `EntitiesLoadEvent` ile olay güdümlü olarak eşleştirilir; sürekli veya tick başına tarama yapılmaz.
- Geçici chunk ticket'ı entity hazır olana ya da sınırlı zaman aşımına kadar korunur; başarı, hata, zaman aşımı ve eklenti kapanışında kesin olarak bırakılır.
- Yüklenmiş görünen fakat entity kayıtları henüz tamamlanmamış kaynak chunk'lar da aynı güvenli bekleme akışından geçirilir; gerçek zaman aşımının nedeni ve chunk entity sayısı `error.log` içine yazılır.
- Köpeğin son gerçek konumu doğal entity/chunk unload anında kaydedilir; son etkileşimden sonra başka chunk'a yürüyen köpek için eski kaynak chunk'ın açılması engellenir.
- Eski config'ten kaldırılan isim gösterim girdilerinin onarımı sırasında eksik değer tanılama kaydına eklenirken oluşabilen açılış hatası giderildi.

## 1.7.1 - 2026-08-15

- Sahip UUID metadata filtresi etkinken tek sağ tıklamanın ana ve ikinci el üzerinden iki kez işlenerek köpeği hemen eski oturma durumuna döndürmesi giderildi.
- İkinci el tekrar koruması yalnızca aktif PacketEvents uyumluluğu kapsamındaki evcil hayvanın gerçek sahibine uygulanır; ana el, diğer oyuncular ve filtre kapalıyken Vanilla etkileşimleri değiştirilmez.
- Önceden başka bir eklenti tarafından iptal edilmiş kurt etkileşimleri MyDog tarafından tekrar işlenmez.

## 1.7.0 - 2026-08-15

- PetNameFix yaklaşımından esinlenen sahip-takımı isim görünürlüğü düzeltmesi MyDog JAR'ına, NMS/Netty enjeksiyonu olmadan PacketEvents tabanlı olarak eklendi; sunucu tarafındaki gerçek pet sahipliği değiştirilmez.
- Düzeltme varsayılan olarak yalnızca MyDog köpeklerini kapsar. `Compatibility.OwnerNametagInheritanceFix.ApplyToAllTamedPets: true` ile sahip UUID metadatası bulunan bütün evcil Bukkit petlerine genişletilebilir; geniş kapsam varsayılan kapalıdır.
- PacketEvents veya entity yaşam döngüsü değiştiğinde dinleyici güvenli biçimde yeniden kurulur; periyodik tarama yapılmaz ve ayrıntılı uyumluluk sorunları `error.log` içine hız sınırlı kaydedilir.

## 1.6.0 - 2026-08-15

- BetterTeams, SimpleClans ve Towny için yaşam döngüsüne dayanıklı, isteğe bağlı takım/klan dost ateşi sağlayıcıları eklendi; bilinen sağlayıcı yoksa Vanilla scoreboard `friendlyFire` politikası uygulanır.
- Köpeklerin korunan takım/klan üyelerini hedeflemesi ve onlara hasar vermesi, takım arkadaşlarının da köpeğe yakın dövüş veya projectile hasarı vermesi engellendi; sağlayıcının canlı PvP/dost ateşi ayarı saldırıya izin veriyorsa bu karar korunur.
- Harici bir koruma eklentisinin iptal ettiği oyuncu saldırılarında köpeğin hedefi temizlenerek sürekli pathfinding ve iptal edilen vuruş denemeleri önlendi.
- `/köpek sakinleştir <kimlik:güncel_ad|tümü>` eklendi; saldırı kipini ve yüklü hedefi temizler, toplu işlem 512 köpekle sınırlıdır ve kayıt taleplerini tek batch'te birleştirir.
- Entegrasyonlar bağımlılık enable/disable ve MyDog reload sırasında atomik yenilenir; kırık API sağlayıcısı hata döngüsü oluşturmadan reload'a kadar köpek-oyuncu savaşını güvenli biçimde kapatıp ayrıntıyı `error.log` içine kaydeder.

## 1.5.0 - 2026-08-14

- Köpek kimliği alan bütün komutların sekme önerileri `kimlik:güncel_ad` biçiminde birleştirildi.
- Önerideki ad yalnızca okunabilirlik içindir; komut çalışırken sayısal kimlik ayrıştırılır ve köpeğin güncel sahipliği sunucu tarafında yeniden doğrulanır.
- `tümü` destekleyen komutlarda toplu seçici korunur ve PacketEvents mevcutsa kimlik/ad önerilerinin üstünde gösterilir.

## 1.4.0 - 2026-08-14

- `/köpek adlandır` kimlik tamamlamaları `kimlik:güncel_ad` biçiminde gösterilir; seçilen öneri doğrudan geçerli bir komut argümanı olarak kullanılabilir.
- Köpek adının tek kaynağı `dogs.yml` kaydı ve kurtun kendi Vanilla `customName` alanı yapıldı; yeniden adlandırmadan veya ölümden sonra eski bağımsız etiket kalması engellendi.
- PacketEvents sahte isim entity'leri, `TextDisplay` hologramları ve bunların hareket/sağlık takip scheduler'ı tamamen kaldırıldı.
- `DogSettings.NameDisplayMode`, yalnızca Vanilla `KALICI` ve `HOVER` seçeneklerini kabul eder. Eski modlar ve yükseklik/hover girdileri yedek alınarak yeni ayara taşınır.
- Önceki sürümlerden yüklü dünyalarda kalmış MyDog `TextDisplay` varlıkları açılışta tek seferlik temizlenir; normal çalışmada isimler için ek entity, hareket paketi veya periyodik tarama üretilmez.

## 1.3.0 - 2026-08-13

- `DogSettings.NameDisplayMode` için `AUTO`, `PACKET_EVENTS` ve `DISPLAY_ENTITY` seçenekleri eklendi.
- PacketEvents 2.13 sunucuda yüklüyse isimler gerçek sunucu varlığı oluşturmayan, yalnızca kurdu takip eden oyunculara gönderilen istemci taraflı sahte etiketlerle gösterilir.
- PacketEvents eksik, hazır değil veya API uyumsuz olduğunda isim kaybı ve hata döngüsü oluşturmadan mevcut kendini onaran `TextDisplay` sistemine geçilir.
- İsim takip işi TPS'ye göre 5/10/20 tick'e ölçeklenir; tur başına 128 etiket ve yaklaşık 1 ms yumuşak bütçeyle sınırlandırılır.
- Paper Brigadier'ın eski Bukkit tamamlama listesini yeniden alfabetik sıralaması nedeniyle aşağı düşen `tümü`, PacketEvents yanıt katmanında yalnızca MyDog işlem kimliği doğrulandıktan sonra köpek kimliklerinin üstüne taşınır.

## 1.2.2 - 2026-08-13

- Minecraft'ta bulunmayan eski `ENTITY_WOLF_HOWL` varsayılanının Leaf/Paper event zincirini kesmesi giderildi; ayar yedeklenerek `minecraft:entity.wolf.ambient` değerine taşınır.
- Vanilla sesleri registry üzerinden doğrulanır, eski enum biçimleri doğru anahtara çevrilir ve namespaced resource-pack sesleri korunur.
- Seviye atlama mesajı, sesi, partikülü veya kurt güncellemesi hata verse bile XP/seviye kaydı ve hasar event'i yarıda bırakılmaz; beklenmeyen XP hataları WildStacker dâhil çağıran event zincirinden izole edilip `error.log` dosyasına yazılır.
- Periyodik isim etiketi taramasının sağlıklı durumda her 30 saniyede bir tanılama kaydı üretmesi engellendi; özet en fazla 10 dakikada bir yazılır.

## 1.2.1 - 2026-08-13

- `/köpek özgür tümü` eklendi; en çok 512 yüklü köpeği sahiplik doğrulamasıyla özgür bırakır.
- Yüklü olmayan köpekler, evcil fakat yönetilemez varlıklar oluşturmamak için değiştirilmez ve kayıtları korunur.

## 1.2.0 - 2026-08-13

- Modern Vanilla `wolf_food` etiketindeki 18 malzeme sıralı `DogSettings.HealingMaterials` listesiyle yapılandırılabilir hale getirildi; komut ve doğrudan besleme aynı doğrulanmış listeyi kullanır.
- İyileştirme, depolama envanterini malzeme ve slot önceliğiyle işler; özel verili eşyaları reddeder, slot değişiminde kapalı kalır ve dupe üretmeyen doğrulamalı rollback uygular.
- Mesaj prefix'inin köşeli parantezler dahil tamamı `lang.yml/general.prefix` içine taşındı; eski `{chatPrefix}` mesajları yedekli ve tek seferlik olarak `{prefix}` biçimine geçirilir.
- Engelli dünyalar ve bağımsız küboid bölgeler için ışınlanma politikası eklendi.
- `/köpek çağır`, kapalı kaynak chunk'ları yalnızca gerektiğinde eşzamansız ve sırayla yükler; MyDog ticket'ları işlem, hata, zaman aşımı ve kapanış yollarında kaldırılır.
- `DogSettings.Limits` altında varsayılan ve permission grup limitleri ile `mydog.limit.bypass` eklendi; evcilleştirme, üreme, eski evcil kayıt ve takas yolları merkezî kontrole bağlandı.
- `/köpek uyut tümü` eklendi; en çok 512 yüklü köpeği işler, yüklü olmayan köpek kayıtlarını güvenlik için korur.
- Geçersiz iyileştirme, bölge ve limit girdileri tek `config.yml` yedeğinden sonra düzeltilir; sınırlar tüm kullanıcı kontrollü listelerde uygulanır.

## 1.1.0 - 2026-08-13

- Ana eldeki normal biftekleri köpek kimliği sırasıyla, her biftekte en fazla 2 can olacak şekilde tüketen `/köpek iyileştir <kimlik|tümü>` komutu eklendi.
- İyileştirme işlemi özel verili biftekleri reddeder, başka eklentilerin `EntityRegainHealthEvent` kararını uygular, geçersiz sağlık değerlerinde kapalı kalır ve başarısız sağlık uygulamasında biftek tüketimini geri alır.
- Model eklentilerinin taban kurdu paket düzeyinde gizlemesinden etkilenmemesi için isim etiketleri bağımsız ve kendini onaran `TextDisplay` takibine geçirildi.
- Model boyutları için yapılandırılabilir `DogSettings.NameDisplayHeight` ayarı eklendi.
- Sunucu ortamını, eklenti sürümlerini, Paper hatalarını, entegrasyon arızalarını ve ayrıntılı isim etiketi durumunu sınırlı/rotasyonlu `error.log` dosyasına yazan geri bildirim sistemi eklendi.
- Paper 26.x'in Brigadier tabanlı komut haritasında `/evcil yenile` sırasında oluşan kayıt kaldırma hatası giderildi; komut ve sekme tamamlama arızaları ayrıntılarıyla `error.log` içine alınmaya başlandı.

## 1.0.1 - 2026-08-13

- Tüm oyuncu mesajları düzenlenebilir `lang.yml` dosyasına taşındı; `/köpek` özetindeki yazar satırı kaldırıldı ve başlık yapılandırılabilir yapıldı.
- Eski `config.yml` mesajları ilk açılışta `lang.yml` dosyasına güvenli biçimde taşınıp zaman damgalı yedek oluşturulduktan sonra kaldırılır.
- Eksik, bozuk türde, boş, yer tutucuları hatalı ve tanınmayan dil girdileri yedek alınarak varsayılan şemaya göre onarılır.
- Dil dosyası eşitlemesi atomik ve idempotent hale getirildi; bozuk paket varsayılanlarının kullanıcı dosyasında onarım döngüsü oluşturması engellendi.
- Dinamik mesaj değerleri renk kodu veya yer tutucu olarak yeniden yorumlanmadan Adventure bileşenleriyle güvenli biçimde işlenir.
- Aynı evcilleştirme akışının etkileşim olayıyla ikinci kez kaydolup farklı liste kimliği üretmesi engellendi; kayıt işlemi kurt UUID'sine göre idempotent hale getirildi.
- Önceden verilmiş özel kurt adları korunur; ModelEngine ve BetterModel modellerinde görünür ad için temizlenen geçici `TextDisplay` desteği eklendi.
- MythicMobs, MCPets ve WildStacker varlıklarının yanlışlıkla MyDog kaydına alınmasını önleyen isteğe bağlı uyumluluk denetimleri eklendi.
- Ana komut, takma adlar ve tüm alt komutlar `config.yml` üzerinden değiştirilebilir hale getirildi; varsayılan `buraya` alt komutu `çağır` olarak değiştirildi.

## 1.0.0 - 2026-08-13

- Paper 1.21.0–1.21.11 ve Paper 26.2 uyumluluğu eklendi.
- Derleme tabanı Java 21'e, Paper 26.2 doğrulaması Java 25'e yükseltildi.
- Tüm oyuncu komutları gerçek Türkçe karakterlerle yeniden adlandırıldı.
- Ölen köpeklerin listeden ve kalıcı depodan anında silinmesi sağlandı; eski ölü kayıtları için açılış temizliği eklendi.
- GitHub Releases tabanlı güvenli, zaman aşımlı ve eşzamansız güncelleme denetimi eklendi.
- Yönetici katılım bildirimi ve `/köpek güncelleme` komutu eklendi.
- Köpek takası, kayıt yazma, konum saklama, ışınlanma ve olay işleme akışları sağlamlaştırıldı.
- Adventure bileşenleri ve modern Paper kayıt API'leri kullanılmaya başlandı.
- JUnit testleri ve üç hedefli GitHub Actions uyumluluk matrisi eklendi.
- Eski Travis CI, geçersiz GitHub yayın akışı, kullanılmayan sürüm uyarlama sınıfları ve eski konu şablonları kaldırıldı.
