# MyDog

[![Derleme ve test](https://github.com/siberanka/MyDog/actions/workflows/maven-test.yml/badge.svg)](https://github.com/siberanka/MyDog/actions/workflows/maven-test.yml)
[![GitHub Release](https://img.shields.io/github/v/release/siberanka/MyDog)](https://github.com/siberanka/MyDog/releases/latest)

![MyDog](images/MyDog_Image.png)

MyDog, evcilleştirilmiş kurtları seviye, durum, ışınlanma ve güvenli takas özellikleriyle yöneten modern bir Paper eklentisidir. Komut arayüzünün tamamı Türkçedir; Türkçe karakterli komutlar doğrudan kullanılır.

## Destek

| Sunucu | Java | Durum |
|---|---:|---|
| Paper 1.21.0–1.21.11 | 21 | Destekleniyor ve CI'da test ediliyor |
| Paper 26.2 | 25 | Destekleniyor ve CI'da test ediliyor |
| Folia | — | Desteklenmiyor |

26.x sunucuların Java 25 ile çalıştırılması gerekir. Eklenti, Paper'ın klasik zamanlayıcısını kullandığı için Folia uyumlu olarak işaretlenmemiştir.

## Kurulum

1. Sunucuyu kapatın ve mevcut `plugins/MyDog` klasörünü yedekleyin.
2. [Son sürümdeki](https://github.com/siberanka/MyDog/releases/latest) `MyDog-*.jar` dosyasını `plugins` klasörüne koyun.
3. Sunucuyu başlatın.

Vault ile uyumlu ekonomi özellikleri isteğe bağlıdır. Vault ya da bir ekonomi sağlayıcısı yoksa ücretli takas kullanılamaz; ücretsiz takas ve diğer özellikler çalışmaya devam eder.

## Mesajlar ve dil dosyası

İlk açılışta `plugins/MyDog/lang.yml` oluşturulur. Komut başlığı dahil oyuncuya gösterilen tüm metinler bu dosyadan düzenlenebilir; renkler `&` kodlarıyla, dinamik alanlar `{alan}` biçimindeki yer tutucularla tanımlanır. Bir yer tutucunun adı değiştirilmemeli veya silinmemelidir. `general.prefix` değeri köşeli parantez, renk, boşluk ve sıfırlama kodu dahil önekin tamamıdır; örneğin `&bMyDog » &r` yazılarak parantezsiz kullanılabilir. Prefix kullanan mesajlar `{prefix}` bileşenini `lang.yml` içinden alır.

Yeni sürüm bir mesaj eklediğinde eksik girdi otomatik tamamlanır. Boş, yanlış türde, beklenen yer tutucuları bozulmuş veya artık tanınmayan girdiler düzeltilmeden önce mevcut dosya aynı klasöre `lang.yml.bak-<zaman>` adıyla yedeklenir. Doğrulanmış dosya sonraki açılışlarda yeniden yazılmaz. Eski `config.yml` içindeki mesajlar da ilk açılışta taşınır; değiştirilmeden önce `config.yml.bak-<zaman>` yedeği alınır.

## Komutlar

Varsayılan ana komut `/köpek` biçimindedir; ASCII karşılığı otomatik eklenmez. Ana komut, takma adları ve bütün alt komutlar `config.yml` içinden değiştirilebilir. Çakışan bir ana komutta eklenti diğer komutun kaydını ezmez ve `/köpek:<ana-komut>` ad alanını kullanılabilir bırakır. Ana komut değiştirildiğinde `/köpek` güvenli geri dönüş takma adı olarak korunur.

```yaml
Commands:
  Main: köpek
  Aliases: []
  Subcommands:
    Help: [yardım]
    Dogs: [liste, köpekler]
    Stats: [durum, istatistik]
    Heal: [iyileştir]
    ComeHere: [çağır]
    Attack: [saldır]
    Defence: [savun]
    Calm: [sakinleştir]
    Sit: [otur]
    Stand: [kalk]
    Rename: [adlandır]
    Free: [özgür]
    PutDown: [uyut]
    SetId: [kimlik]
    SetLevel: [seviye]
    Trade: [takas]
    Accept: [kabul]
    Deny: [reddet]
    Reload: [yenile]
    Save: [kaydet]
    Update: [güncelleme]
```

- `/köpek yardım`
- `/köpek liste`
- `/köpek köpekler`
- `/köpek durum <köpek>`
- `/köpek iyileştir <köpek|tümü>`
- `/köpek saldır <köpek>`
- `/köpek savun <köpek>`
- `/köpek sakinleştir <köpek|tümü>`
- `/köpek otur <köpek|tümü>`
- `/köpek kalk <köpek|tümü>`
- `/köpek çağır <köpek|tümü>`
- `/köpek adlandır <köpek> <yeni ad>`
- `/köpek kimlik <köpek> <yeni-kimlik>`
- `/köpek seviye <köpek> <seviye>`
- `/köpek özgür <köpek|tümü>`
- `/köpek uyut <köpek|tümü>`
- `/köpek istatistik <köpek>`
- `/köpek takas <köpek> <oyuncu> <fiyat>`
- `/köpek kabul`
- `/köpek reddet`
- `/köpek kaydet`
- `/köpek yenile`
- `/köpek güncelleme`

Oyun içindeki `/köpek yardım` çıktısı yalnızca oyuncunun yetkili olduğu komutları gösterir.

`/köpek sakinleştir <kimlik:güncel_ad|tümü>`, seçilen köpeklerin saldırı kipini kapatır ve yüklü
kurtların mevcut hedefini temizler. Toplu kullanım kimlik sırasındaki en fazla 512 köpeği tek bir
veri kayıt batch'iyle işler; kapalı chunk açmaz. Komut varsayılan olarak açık `mydog.calm` yetkisini
kullanır.

`/köpek iyileştir`, oyuncunun depolama envanterindeki malzemeleri `DogSettings.HealingMaterials` sırasına, aynı malzemede de slot sırasına göre kullanır. İzin verilen 18 modern Vanilla kurt yiyeceğinin tamamı oluşturulan `config.yml` yorumlarında yazılıdır; her biri eşya başına en fazla 2 can yeniler. Boş liste iyileştirmeyi kapatır. Özel isim, lore, PDC veya başka özel veri taşıyan eşyalar tüketilmez. Başka bir eklentinin `EntityRegainHealthEvent` iptal/değişiklik kararı uygulanır; başarısız sağlık işleminde yalnızca değişmediği doğrulanan slot geri alınır. Komut yaratıcı modda da malzeme tüketir ve tek çağrıda en çok 512 hedef/öğe işler.

```yaml
DogSettings:
  HealingMaterials:
    - BEEF
    - COOKED_BEEF
    - COD
```

Doğrudan sağ tıklayarak besleme de aynı listeyi kullanır; yaratıcı moddaki Vanilla davranışı korunarak eşya tüketilmez. Config listesinde olmayan Vanilla kurt yiyecekleri MyDog köpeklerini iyileştiremez.

## Köpek sayısı sınırları

Varsayılan `-1` bütün oyuncular için sınırsızdır. Bir grup anahtarı `mydog.limit.<grup>` permission node'una dönüşür; bir oyuncuda birden fazla grup varsa en yüksek limit uygulanır. Grup değeri `-1` veya `mydog.limit.bypass` node'u sınırsız erişim verir. Limit, evcilleştirme, iki MyDog köpeğini çoğaltma, önceden evcil kurdu kaydetme, takas ve merkezî kayıt oluşturma sırasında yeniden kontrol edilir.

```yaml
DogSettings:
  Limits:
    Default: -1
    Groups:
      uye: 5
      vip: 15
      sinirsiz: -1
```

Grup anahtarları permission node uyumluluğu için küçük ASCII harf, sayı, `_` veya `-` kullanmalıdır. `mydog.limit.bypass` varsayılan olarak operatörlere açıktır.

## Işınlanma politikası ve kapalı chunk çağırma

Engelli dünyalar ve eklenti bağımlılığı gerektirmeyen küboid bölgeler `config.yml` üzerinden tanımlanır. Bir köpek engelli kaynak dünya/bölgesinden çıkarılamaz ve engelli hedefe sokulamaz.

```yaml
Settings:
  Teleportation:
    BlockedWorlds: [world_nether]
    RecoveryIO:
      # Daha düşük değer daha hafif, fakat büyük dünyalarda daha yavaştır (0.25-64 MiB/s).
      MebibytesPerSecond: 2.0
      # Yalnızca arka plan tarama işçisi bekler; sunucu thread'i bekletilmez (0-1000 ms).
      PauseMillisBetweenRegions: 25
    BlockedRegions:
      spawn:
        World: world
        Min: [-100, -64, -100]
        Max: [100, 320, 100]
```

`/köpek çağır`, yalnızca çağrı anında ihtiyaç duyulan kapalı kaynak chunk'ları Paper'ın eşzamansız API'siyle, üretim yapmadan ve sırayla yükler. Aynı kaynak chunk'ı gösteren kayıtlar tek yükleme ve tek ticket altında işlenir. Son gerçek köpek konumu entity load/unload olaylarında ve temiz sunucu kapanışından önce kaydedilir. Chunk geleceği ile entity yükleme olayı birbirinden bağımsız tamamlanabildiği için MyDog iki sonucu olay güdümlü olarak eşleştirir; sürekli veya tick başına entity taraması yapmaz. Aynı anda bir oyuncu için yalnızca bir kaynak arama operasyonu çalışır; arama sürerken komut tekrarlandığında yüklü ve hazır köpekler güncel oyuncu konumuna yeniden çağrılır, mevcut arama durmaz veya ikinci kez başlamaz. İşlenmekte olan chunk'taki UUID'ler ikinci callback tarafından atlanır. Çağrı başına en çok 64 kapalı chunk ve 512 köpek işlenir. MyDog kendi plugin chunk ticket'ını köpekler hazır olana veya sınırlı zaman aşımına kadar tutar, ardından başarı/hata/kapanış yollarının tamamında kaldırır ve önceden kapalı chunk için unload ister. Başka oyuncu veya eklentilerin meşru ticket'ları zorla kaldırılmaz.

Canlı UUID indeksinde bulunamayan bir köpek için MyDog önce `dogs.yml` içindeki kaynak chunk'ı açıp gerçek UUID'yi doğrular. Kayıt bayatsa sunucu başına tek paylaşılan tarama başlar: son görülen dünyalar öncelikli olmak üzere `BlockedWorlds` dışındaki dünyaların, dünya sınırıyla kesişen mevcut `entities` region dosyaları salt okunur taranır. Sabit dünya, region, chunk, toplam bayt veya süre sınırı yoktur; bunun yerine tek düşük öncelikli daemon işçi, bir işlik kuyruk, yapılandırılabilir MiB/s oranı ve region arası bekleme kullanılır. Bu nedenle kapsam dünya büyüklüğüyle ölçeklenir, ana sunucu thread'i disk/NBT işi yapmaz ve eşzamanlı oyuncular ikinci bir tarama başlatmaz.

Tek geçişte `dogs.yml` içindeki bütün kayıtlı UUID + sahip UUID çiftleri aranır. Bulunan kayıtlar küçük gruplar hâlinde ana thread'e aktarılıp chunk-merkezli `LastSeen` verisi tazelenir; gerçek entity açıldığında kesin koordinat yazılır. Böylece başka bir oyuncunun sonraki çağrısı doğrudan tazelenmiş chunk'ı dener. Rastgele evcil kurtlar, MythicMobs/MCPets varlıkları veya yalnızca UUID'si benzeyen iç içe NBT alanları içe aktarılmaz. Bulunan köpek tam taramanın bitmesi beklenmeden yüklenir ve çağrılır. Bozuk veya aşırı büyük tekil NBT payloadları fail-closed reddedilir; region dosyaları hiçbir zaman yazılmaz. Kapanışta işçi kesme sinyaliyle durur ve açık dosya tanımlayıcıları `try-with-resources` ile kapanır. Ani güç kaybında dünya dosyasına yazılmadığından bozulma oluşmaz; henüz atomik `dogs.yml` kaydına ulaşmamış tarama ilerlemesi bir sonraki istekte güvenle yeniden aranır.

`/köpek uyut tümü`, kimlik sırasındaki en çok 512 yüklü köpeği uyutur. Kapalı chunk'lar bu geri döndürülemez işlem için açılmaz; yüklü olmayan köpeklerin kayıtları korunur ve oyuncuya sayısı bildirilir.

`/köpek özgür tümü`, kimlik sırasındaki en çok 512 yüklü köpeği sahipsiz bırakır. Kapalı chunk'lar açılmaz; varlığı doğrulanamayan köpeklerin kayıtları, hâlâ evcil ama yönetilemez bir kurt oluşturmamak için korunur ve oyuncuya sayısı bildirilir.

## Diğer mob ve model eklentileri

MyDog yalnızca kendi UUID kaydıyla işaretlediği kurtları yönetir. Yeni kayıt sırasında MythicMobs etkin mobları, MCPets'in `AlmPet` işaretli petleri, Citizens/NPC işaretleri ve WildStacker'da birden fazla varlık içeren yığınlar reddedilir. WildStacker yüklüyse kayıtlı MyDog UUID'sinin kaynak veya hedef olduğu sonraki entity birleşmeleri de resmi, iptal edilebilir stack olayı üzerinden engellenir. Bağlantı WildStacker load/unload ve MyDog reload sırasında yenilenir; periyodik tarama yapılmaz. Bu denetimler isteğe bağlı eklentilere sabit bağımlılık eklemeden, çalışma anındaki resmi API/işaretler üzerinden yapılır.

ModelEngine veya BetterModel bir MyDog kurduna model bağladıysa MyDog yalnızca taban kurdun gerçek Vanilla adını günceller; ayrı hologram veya sahte paket entity'si oluşturmaz. Model eklentisi taban entity adını istemcide gizliyorsa görünürlük o model eklentisinin davranışına bağlıdır. Bilinmeyen bir eklentinin özel varlık işareti kamuya açık değilse otomatik algılama garanti edilemez; böyle bir uyumsuzlukta o eklentinin API/işaret bilgisiyle yeni bir algılayıcı eklenmelidir.

## Takım ve klan dost ateşi

MyDog, köpeğin sahibini saldırının tarafı kabul ederek BetterTeams, SimpleClans ve Towny'nin canlı
takım/klan PvP kararlarını uygular. Aynı takım veya korunan müttefik oyuncular köpeğe hasar veremez;
köpek de onları hedefleyemez ve onlara hasar veremez. İlgili eklentide takım/klan dost ateşi ya da
PvP açıldığında saldırıya izin verilir. Bilinen entegrasyonlar karar vermediğinde aynı Vanilla
scoreboard takımının `friendlyFire` ayarı geri dönüş olarak kullanılır.

```yaml
Compatibility:
  TeamProtection:
    Enabled: true
    BetterTeams: true
    SimpleClans: true
    Towny: true
    ScoreboardFallback: true
```

Entegrasyonlar periyodik oyuncu veya takım taraması yapmaz; yalnızca gerçek hedef/hasar olayı
oluştuğunda bellek içindeki API durumunu okur. Bukkit entity ve takım API'leri thread güvenli
olmadığından bu kısa kararlar olayın sahibi olan sunucu thread'inde çalışır; ağ veya disk I/O'su
yapılmaz. Bir bağımlılık enable/disable edildiğinde ya da MyDog `/köpek yenile` ile yeniden
yüklendiğinde sağlayıcı listesi atomik olarak yeniden kurulur. API uyumsuzluğu hata döngüsü
oluşturmadan reload'a kadar köpek-oyuncu savaşını güvenli biçimde kapatır ve ayrıntıyı `error.log`
içine yazar; yönetici sorunlu sağlayıcıyı config'den kapatabilir.

15 Ağustos 2026 tarihinde BetterTeams 5.1.6, SimpleClans 2.19.2 ve Towny 0.103.2.0 API
sözleşmeleri doğrulanmıştır. Diğer takım eklentileri Vanilla scoreboard takımı yayımlıyorsa geri
dönüş katmanından yararlanır; özel ve belgelenmemiş bir takım modeli ayrıca sağlayıcı gerektirir.

`PlayerInteraction.LevelUpSound`, `minecraft:entity.wolf.ambient` gibi geçerli bir Vanilla registry anahtarı veya resource pack tarafından sağlanan `namespace:path` biçiminde bir ses kabul eder. Kaldırılmış/geçersiz Vanilla değerleri config yedeği alındıktan sonra güvenli varsayılana çevrilir; ses geri bildirimi XP ve seviye kaydını engellemez.

Köpek adı doğrudan kurdun kendi Vanilla isim alanında tutulur. Görünürlük `config.yml` içinden seçilebilir:

```yaml
DogSettings:
  # KALICI veya HOVER
  NameDisplayMode: KALICI
```

`KALICI` (varsayılan) Vanilla etiketi sürekli gösterir; `HOVER` yalnızca oyuncunun nişangâhı
kurdun hitbox'ı üzerindeyken gösterir. Her iki mod da ek entity, hologram takip görevi veya isim
hareket paketi üretmez. Eski `AUTO`, `PACKET_EVENTS`, `DISPLAY_ENTITY`, `NameDisplayHeight` ve
`OnlyShowNametagOnHover` ayarları ilk yüklemede yedeklenerek bu iki moddan uygun olana taşınır.

TAB, UnlimitedNameTags veya benzeri bir eklenti oyuncunun Vanilla isim görünürlüğünü scoreboard
takımıyla gizlediğinde Minecraft bu görünürlüğü evcil hayvana da aktarabilir. MyDog, PacketEvents
sunucuda yüklüyse gerçek sahipliği değiştirmeden yalnızca istemciye giden dolu sahip UUID metadata
alanını ayırabilir:

```yaml
Compatibility:
  OwnerNametagInheritanceFix:
    Enabled: true
    # Varsayılan kapalıdır; açılırsa sahip UUID metadata alanı bulunan tüm evcil Bukkit petlerini kapsar.
    ApplyToAllTamedPets: false
```

`ApplyToAllTamedPets: false` varsayılanında yalnızca MyDog kayıtlı köpekleri izlenir. `true` iken
evcilleştirilmiş Bukkit canlıları da kapsanır; sahipsiz moblar veya sahip metadata alanı sunmayan özel
plugin mobları değiştirilmez. Çözüm ek entity, NMS/Netty enjeksiyonu veya periyodik tarama oluşturmaz;
entity yükleme/boşaltma ve evcilleştirme olaylarıyla çalışır. PacketEvents yoksa MyDog normal biçimde
çalışmaya devam eder ve yalnızca bu uyumluluk katmanı devre dışı kalır. Yaklaşımın çıkış noktası
[PetNameFix](https://github.com/Tanguygab/PetNameFix) projesidir; MyDog içindeki uygulama kendi yaşam
döngüsüne ve PacketEvents API'sine göre bağımsız yazılmış, doğrudan MyDog JAR'ına derlenmiştir.
Filtre aktifken sahibin tek sağ tıklamasının iki el için yinelenmesi güvenli biçimde tek ana-el
etkileşimine düşürülür; böylece Vanilla oturma/kalkma davranışı korunur.

Köpek kimliği alan bütün komutların ikinci argümanında sekmeye basıldığında öneriler
`kimlik:güncel_ad` biçimindedir. Örneğin `12:Kara_Baş` çağırma, iyileştirme, durum, oturma,
kip, adlandırma, kimlik, seviye, takas, uyutma ve özgür bırakma komutlarında doğrudan seçilebilir;
sunucu yalnızca kimliği işler ve sahipliği yeniden doğrular. Toplu işlem destekleyen komutlarda
`tümü` seçeneği ayrıca korunur.

## Hata ve uyumluluk tanılaması

Eklenti `plugins/MyDog/error.log` içinde asenkron ve ayrıntılı tanılama kaydı tutar. Sunucu/Paper/Java sürümü, yüklü eklentiler ve sürümleri, MyDog ile ilişkili yakalanmamış Paper hataları, veri kayıt sorunları, entegrasyon API hataları ve Vanilla isim uygulama sorunları bu dosyaya yazılır.

İsim uygulaması başarısız olursa kurt UUID'si, dünya, beklenen ad ve seçili görünürlük modu kaydedilir. MyDog ayrı hologram üretmediğinden istemcide ad görünmüyorsa model/resource-pack eklentilerinin taban entity görünürlüğü ayrıca incelenmelidir.

Disk kullanımının sınırsız büyümemesi için aktif dosya 4 MiB ile sınırlıdır ve en fazla üç eski arşiv (`error.log.1`–`error.log.3`) saklanır. Disk yazımı ana sunucu thread'inde yapılmaz; kuyruk dolarsa atlanan kayıt sayısı ayrıca raporlanır.

## Güncelleme denetimi

Eklenti, `siberanka/MyDog` deposundaki en son GitHub Release sürümünü başlangıçta ve belirlenen aralıkla HTTPS üzerinden denetler. Yeni sürüm varsa konsola ve sunucuya katılan `mydog.update` yetkili oyunculara bildirim gönderir. Dosya otomatik indirilmez veya çalıştırılmaz.

```yaml
Settings:
  UpdateCheck:
    Enabled: true
    IntervalHours: 6
```

Yöneticiler `/köpek güncelleme` ile elle denetim yapabilir. Bu özellik `mydog.update` yetkisini gerektirir.

## Geçiş notları

- Eski İngilizce komutlar kaldırıldı; yalnızca yukarıdaki Türkçe komutlar kullanılabilir.
- Ölü köpek kayıtları ölüm anında kalıcı listeden silinir. Önceki sürümlerden kalan `Dead` veya `isDead` işaretli kayıtlar ilk açılışta temizlenir; bu işlem geri alınamaz.
- Ölü köpek diriltme özelliği ve ilgili ayarlar/yetkiler kaldırıldı.
- Konumlar dünya UUID'siyle saklanır; eski dünya adı kayıtları geriye dönük okunur.

## Derleme ve test

Java 21 ve Maven 3.9+ gerekir.

```bash
mvn clean verify
mvn -Ppaper-1.21.0 clean verify
```

Paper 26.2 profili Java 25 ile derlenir:

```bash
mvn -Ppaper-26.2 clean verify
```

Her push ve pull request, GitHub Actions üzerinde üç uyumluluk hedefinde de derlenir ve test edilir. `v<proje-sürümü>` etiketi gönderildiğinde testten geçen JAR ve SHA-256 özeti GitHub Releases'a eklenir.

## Yazarlar ve lisans

MyDog, HeroGamers ve siberanka tarafından sürdürülmektedir. Proje [MIT Lisansı](LICENSE) ile yayımlanır.
