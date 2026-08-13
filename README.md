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
    BlockedRegions:
      spawn:
        World: world
        Min: [-100, -64, -100]
        Max: [100, 320, 100]
```

`/köpek çağır`, yalnızca çağrı anında ihtiyaç duyulan kapalı kaynak chunk'ları Paper'ın eşzamansız API'siyle, üretim yapmadan ve sırayla yükler. Aynı anda bir oyuncu için yalnızca bir çağrı çalışır; çağrı başına en çok 64 kapalı chunk ve 512 köpek işlenir. MyDog yükleme tamamlandığında kendi plugin chunk ticket'ını `finally`/watchdog korumasıyla kaldırır ve önceden kapalı chunk için unload ister. Başka oyuncu veya eklentilerin meşru ticket'ları zorla kaldırılmaz.

`/köpek uyut tümü`, kimlik sırasındaki en çok 512 yüklü köpeği uyutur. Kapalı chunk'lar bu geri döndürülemez işlem için açılmaz; yüklü olmayan köpeklerin kayıtları korunur ve oyuncuya sayısı bildirilir.

`/köpek özgür tümü`, kimlik sırasındaki en çok 512 yüklü köpeği sahipsiz bırakır. Kapalı chunk'lar açılmaz; varlığı doğrulanamayan köpeklerin kayıtları, hâlâ evcil ama yönetilemez bir kurt oluşturmamak için korunur ve oyuncuya sayısı bildirilir.

## Diğer mob ve model eklentileri

MyDog yalnızca kendi UUID kaydıyla işaretlediği kurtları yönetir. Yeni kayıt sırasında MythicMobs etkin mobları, MCPets'in `AlmPet` işaretli petleri, Citizens/NPC işaretleri ve WildStacker'da birden fazla varlık içeren yığınlar reddedilir. Bu denetimler isteğe bağlı eklentilere sabit bağımlılık eklemeden, çalışma anındaki resmi API/işaretler üzerinden yapılır.

ModelEngine veya BetterModel bir MyDog kurduna model bağladıysa taban varlığın adı korunur ve görünür ad için MyDog'a ait bağımsız isim etiketi kullanılır. PacketEvents varsa etiket yalnızca istemcide sahtedir; yoksa geçici bir `TextDisplay` olur. Gösterim köpekle birlikte taşınır; köpek ölünce, özgür bırakılınca veya eklenti kapanınca temizlenir. Bilinmeyen bir eklentinin özel varlık işareti kamuya açık değilse otomatik algılama garanti edilemez; böyle bir uyumsuzlukta o eklentinin API/işaret bilgisiyle yeni bir algılayıcı eklenmelidir.

`PlayerInteraction.LevelUpSound`, `minecraft:entity.wolf.ambient` gibi geçerli bir Vanilla registry anahtarı veya resource pack tarafından sağlanan `namespace:path` biçiminde bir ses kabul eder. Kaldırılmış/geçersiz Vanilla değerleri config yedeği alındıktan sonra güvenli varsayılana çevrilir; ses geri bildirimi XP ve seviye kaydını engellemez.

İsim etiketi model tarafından gizlenen taban varlığın yolcusu değildir; bağımsız olarak takip edilir. `OnlyShowNametagOnHover` açık olsa bile ModelEngine/BetterModel taban kurdu gizliyorsa istemcinin etiketi görebilmesi için görünür display yedeğine geçilir. Etiket yüksekliği model boyutuna göre `config.yml` içinden ayarlanabilir:

```yaml
DogSettings:
  # AUTO, PACKET_EVENTS veya DISPLAY_ENTITY
  NameDisplayMode: AUTO
  NameDisplayHeight: 1.35
```

`AUTO` (varsayılan), sunucuda PacketEvents yüklüyse köpek isimlerini istemci taraflı sahte
etiket paketleriyle gösterir. Bu kip Bukkit dünyasına ek varlık eklemez; entity tick'i, çarpışma,
kayıt veya sunucu entity-tracker maliyeti üretmez ve yalnızca kurdu zaten takip eden oyunculara
hareket/değişiklik paketi yollar. PacketEvents yoksa, başlatılmamışsa ya da API uyumsuzsa mevcut
kendini onaran `TextDisplay` sistemi otomatik olarak kullanılır. `DISPLAY_ENTITY` bu yedeği zorlar;
`PACKET_EVENTS` paket kipini tercih eder fakat arızada isimleri kaybetmemek için yine güvenli yedeğe düşer.

## Hata ve uyumluluk tanılaması

Eklenti `plugins/MyDog/error.log` içinde asenkron ve ayrıntılı tanılama kaydı tutar. Sunucu/Paper/Java sürümü, yüklü eklentiler ve sürümleri, MyDog ile ilişkili yakalanmamış Paper hataları, veri kayıt sorunları, entegrasyon API hataları ve isim etiketi sağlık durumu bu dosyaya yazılır.

İsim kayıtları; kurt ve display UUID'sini, dünya/konum bilgisini, görünürlük durumunu, model algılama sonucunu, PDC/metadata işaretlerini ve takip eden oyuncu sayılarını içerir. Sunucu durumu sağlıklı görünmesine rağmen istemcide isim yoksa bu kayıt, paket veya model katmanında etkili olabilecek eklentileri karşılaştırmak için kullanılabilir.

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
