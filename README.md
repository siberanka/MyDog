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

İlk açılışta `plugins/MyDog/lang.yml` oluşturulur. Komut başlığı dahil oyuncuya gösterilen tüm metinler bu dosyadan düzenlenebilir; renkler `&` kodlarıyla, dinamik alanlar `{alan}` biçimindeki yer tutucularla tanımlanır. Bir yer tutucunun adı değiştirilmemeli veya silinmemelidir.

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
- `/köpek özgür <köpek>`
- `/köpek uyut <köpek>`
- `/köpek istatistik <köpek>`
- `/köpek takas <köpek> <oyuncu> <fiyat>`
- `/köpek kabul`
- `/köpek reddet`
- `/köpek kaydet`
- `/köpek yenile`
- `/köpek güncelleme`

Oyun içindeki `/köpek yardım` çıktısı yalnızca oyuncunun yetkili olduğu komutları gösterir.

`/köpek iyileştir`, oyuncunun ana elindeki normal biftekleri (`COOKED_BEEF`) köpek kimliği sırasıyla kullanır. Her biftek Vanilla kurt beslemesindeki gibi en fazla 2 can yeniler. Seçilen köpeğin canını doldurmaya yetecek sayı kadar biftek tüketilir; biftek yetersizse eldeki bütün biftekler kullanılır. `tümü` hedefinde aynı işlem köpeklere sırayla uygulanır. Özel isim, lore, PDC veya başka özel veri taşıyan biftekler yanlışlıkla tüketilmez. İyileştirme olayı başka bir eklenti tarafından iptal edilirse ilgili köpek ve biftek değiştirilmez. Komut `mydog.heal` yetkisini gerektirir ve yaratıcı modda da biftek tüketir.

## Diğer mob ve model eklentileri

MyDog yalnızca kendi UUID kaydıyla işaretlediği kurtları yönetir. Yeni kayıt sırasında MythicMobs etkin mobları, MCPets'in `AlmPet` işaretli petleri, Citizens/NPC işaretleri ve WildStacker'da birden fazla varlık içeren yığınlar reddedilir. Bu denetimler isteğe bağlı eklentilere sabit bağımlılık eklemeden, çalışma anındaki resmi API/işaretler üzerinden yapılır.

ModelEngine veya BetterModel bir MyDog kurduna model bağladıysa taban varlığın adı korunur ve görünür ad için MyDog'a ait, geçici bir `TextDisplay` kullanılır. Gösterim köpekle birlikte taşınır; köpek ölünce, özgür bırakılınca veya eklenti kapanınca temizlenir. Bilinmeyen bir eklentinin özel varlık işareti kamuya açık değilse otomatik algılama garanti edilemez; böyle bir uyumsuzlukta o eklentinin API/işaret bilgisiyle yeni bir algılayıcı eklenmelidir.

İsim etiketi model tarafından gizlenen taban varlığın yolcusu değildir; bağımsız olarak takip edilir. `OnlyShowNametagOnHover` açık olsa bile ModelEngine/BetterModel taban kurdu gizliyorsa istemcinin etiketi görebilmesi için görünür display yedeğine geçilir. Etiket yüksekliği model boyutuna göre `config.yml` içinden ayarlanabilir:

```yaml
DogSettings:
  NameDisplayHeight: 1.35
```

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
