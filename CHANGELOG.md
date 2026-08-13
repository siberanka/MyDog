# Değişiklik günlüğü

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
