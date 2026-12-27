# Odkan — Telefonunuzu Sizin Yerinizde Yöneten Otonom Android Ajanı (Beta)

[English Documentation (README.md)](README.md)

> **Durum:** Aktif geliştirme aşamasında (Beta). Yeni cihaz testleri, hata bildirimleri ve pull request katkıları açıktır.

Bugüne kadar telefonlardaki sesli asistanlardan tek bir şey gördük: alarm kurmak, hava durumunu okumak ve karmaşık bir iş gelince "bunu yapamıyorum" demek. Bilgisayar tarafında **Cline**, **Google Antigravity** ve **OpenAI Skydive** gibi ajanlar ekranı görüp işi baştan sona kendi hallederken, cebimizdeki telefon hâlâ ilkel komutlara mahkumdu.

**Odkan**, o otonom ajan devrini Android'e taşıyor.

Odkan bir sohbet botu değildir. Hedefi söylersiniz, gerisini o düşünür. Hangi uygulamanın açılacağını, hangi menüye girileceğini, açılış reklamının nasıl kapatılacağını ve işin gerçekten bitip bitmediğini kendi değerlendirir. Ekrana dokunması gerekiyorsa dokunur; uygulama açmadan arka planda halledebiliyorsa tek satır sistem çağrısıyla bitirir.

Üstelik bunun için yüksek API faturaları ödemeniz gerekmez. Beta testlerinin tamamı **Google Gemini** ve **NVIDIA NIM'in ücretsiz (free tier) modelleri** üzerinde gerçekleştirilmiştir. Ücretsiz katmandaki hafif ve hızlı modellerle dahi telefon ayarlarını değiştirmekten uygulama içi görevleri tamamlamaya kadar son derece akıcı ve tatmin edici performans vermektedir.

---

## Odkan Neler Yapabilir?

Bir komutu verdiğinizde Odkan aynı anda hem arayüzü hem sistem servislerini kullanır:

- **Sistem Ayarlarını Kendi Bulur ve Değiştirir:** Ayarlar uygulamasını açar, menü hiyerarşisinde gezinir, Wi-Fi ağına şifre girip bağlanır, telefon adını değiştirir, durum çubuğunda pil yüzdesini açar, bağlantı ve ses tercihlerini istediğiniz şekilde günceller.
- **Ekranı Hem Okur Hem Görür:** Önce düşük maliyetli Accessibility ağacını tarar. Harita, özel çizim ekranları veya kapatma butonu gizlenmiş reklamlar karşısına çıktığında `capture_screen` ile ekran görüntüsü alır ve görsel destekli modele (Vision LLM) göndererek koordinatı nokta atışı bulur.
- **Uygulama Açmadan Arka Planda Çalışır:** Telefon kilitliyken veya ekran kapalıyken bile okunmamış bildirimleri özetler, gereksizleri temizler, rehberden kişi bulur, SMS okur/gönderir, takvime etkinlik işler, alarm kurar, ses kanallarını (medya, bildirim, zil, alarm) ayrı ayrı ayarlar.
- **Ücretsiz Modeller ve Otomatik Yedekleme (Failover):** Google Gemini, NVIDIA NIM, OpenAI ve OpenRouter anahtarlarınızı aynı anda tanımlayabilirsiniz. İsterseniz evinizdeki ya da sunucunuzdaki Ollama / LM Studio modeline bağlarsınız. Üstteki ücretsiz sağlayıcı dakikalık kotaya takıldığında Odkan oturumu kesmeden otomatik olarak sıradaki yedek modele geçer.
- **Arka Planda Gizli Çalışma (Sanal Ekran):** Shizuku yetkisi olan cihazlarda uygulamaları arka planda izole bir sanal ekranda açar. Siz başka bir iş yaparken o arka planda görevi sessizce tamamlar ve sesini de izole eder.
- **İnternetsiz Uyandırma ve Tam Sesli Kontrol:** Vosk motoruyla belirlediğiniz çağrı kelimesini ("odkan" ya da kendi seçtiğiniz isim) çevrimdışı dinler. Komutu alır, adımları kısaca seslendirir. Yanlış bir yöne gittiğini görürseniz "dur" veya "iptal" demeniz yeterlidir.
- **Şişmeyen Öğrenme Havuzu (`recall` / `remember`):** Her komutta geçmişi baştan gönderip token yakmaz. Öğrendiği tercihleri ve uygulama deneyimlerini yerel veritabanında tutar; sadece o an işine yarayan bilgiyi sorgular.

---

## Benzer Projelerden Farkı Ne?

- **Cline / Antigravity** kod editörünüzde ve geliştirme ortamınızda yaşar; **Odkan** doğrudan Android işletim sisteminin içinde yaşar.
- **Skydive** masaüstünde ekranı görüp klavye/fare yönetir; **Odkan** aynı "ekranı gör + karar ver + eyleme geç" döngüsünü mobil cihaza, dokunmatik arayüze, bildirimlere ve Android sistem araçlarına taşır.
- Hazır makro veya koordinat ezberi kullanmaz. Farklı telefon markalarında (Samsung One UI, Xiaomi HyperOS, saf Android) ekranı canlı okuyarak uyum sağlar.

---

## Beta Durumu ve Katkı Çağrısı

Odkan şu anda **erken Beta** aşamasındadır ve aktif olarak geliştirilmektedir. Yapılan saha testlerinde özellikle **NVIDIA NIM ve Google Gemini ücretsiz modelleriyle** yüksek doğruluk ve tatmin edici hız yakalanmıştır. Farklı Android sürümleri ve üretici arayüzleri (Samsung, Xiaomi, Pixel, Oppo vb.) farklı erişilebilirlik davranışları gösterebildiği için gerçek cihaz geri bildirimleri projeyi hızla ileri taşır.

Destek verebileceğiniz alanlar:
- Farklı cihaz ve Android sürümlerinde deneyip karşılaştığınız hata veya takılmaları **Issue** olarak açmak,
- Yeni cihaz araçları (`AgentTool` arayüzünü uygulayan modüller) eklemek,
- Çoklu adım planlama, görsel koordinat doğruluğu ve yerel/ücretsiz LLM profilleri için **Pull Request** göndermek.

---

## Teknik Mimari

Odkan, Android `minSdk 28` (Android 9) ile `targetSdk 35` (Android 15) aralığında çalışacak şekilde saf Kotlin ve Jetpack Compose ile geliştirilmiştir.

### Teknoloji Yığını

| Katman | Kullanılan Teknolojiler |
| :--- | :--- |
| **Dil ve Derleme** | Kotlin `2.0.21`, AGP `8.7.2`, JVM Target `17`, KSP `2.0.21-1.0.28` |
| **Arayüz** | Jetpack Compose (BOM `2024.10.01`), Material 3, anlık TR/EN dil değişimi |
| **Kalıcı Hafıza** | Room `2.6.1` (`UserMemoryEntity`, `ScheduledTaskEntity`, `AudioJournalEntity`) |
| **Zamanlama** | WorkManager `2.9.0` (`CoroutineWorker`), Kotlin Coroutines `1.9.0` |
| **Ses Altyapısı** | Vosk Android `0.3.75` (çevrimdışı wake-word), Android `TextToSpeech` ve `SpeechRecognizer` |
| **Sistem ve Konum** | `AccessibilityService`, `NotificationListenerService`, Shizuku API `13.1.5`, Play Services Location `21.3.0` |

### Çekirdek Bileşenler

1. **`UniversalAgentOrchestrator`:** Oturum yaşam döngüsünü, en fazla 25 adımlık ajan döngüsünü, sesli onay mekanizmasını, `LoopGuard` korumasını ve kilit ekranı kontrolünü yürütür.
2. **`GeminiAgentBrain`:** Gemini Native (`inlineData` + `functionDeclarations`) ve OpenAI uyumlu (`/chat/completions` + `image_url` + `tools`) protokollerini tek sınıfta yönetir. Eski ekran verilerini otomatik budar ve geçmiş sınırı aşıldığında yetim araç yanıtı oluşmasını engeller.
3. **`LoopGuard`:** Ekran özetlerini (`uiHash`) izler. Ajan aynı ekranda sıkıştığında önce alternatif kurtarma hamleleri dener, devam ederse devre kesiciyi tetikleyip kullanıcıya devreder.
4. **`AgentToolRegistry` (42 Modüler Araç):**
   - **Arayüz ve Navigasyon:** `read_screen_dom`, `capture_screen`, `launch_app`, `list_installed_apps`, `click_node`, `tap_coords`, `type_text`, `scroll_screen`, `press_key`, `wait`, `open_system_settings`
   - **Arka Plan Sistem ve İletişim:** `get_device_context`, `read_notifications`, `clear_notifications`, `search_contacts`, `make_phone_call`, `send_sms`, `read_sms`, `read_calendar_events`, `add_calendar_event`, `set_alarm`, `set_timer`, `toggle_flashlight`, `control_volume_media`
   - **Konum, Web ve Dosya İşlemleri:** `get_location`, `open_map_with_route`, `open_url`, `list_files`, `read_text_file`, `write_text_file`, `download_file`, `delete_file`, `move_file`, `open_file`, `get_storage_info`
   - **Dinamik Hafıza ve Zamanlama:** `recall`, `remember`, `schedule_task`, `list_scheduled_tasks`, `cancel_scheduled_task`, `ask_user`, `finish_task`
5. **Güvenlik ve Token Kontrolü:** Riskli işlemler (`make_phone_call`, `send_sms`, `write_text_file`, `delete_file`, `move_file`, `add_calendar_event`, `set_alarm`, `set_timer`, `toggle_flashlight`, `clear_notifications`) için kullanıcı onayı zorunlu tutulabilir. Günlük token limiti aşıldığında sistem yazılı ve sesli uyarı üretir.

---

## Kurulum ve Kullanım Kılavuzu

### 1. Derleme

Projeyi Android Studio ile açabilir veya proje kök dizininde aşağıdaki komutla debug APK üretebilirsiniz:

```bash
./gradlew :app:assembleDebug
```

Çıktı dosyası `app/build/outputs/apk/debug/app-debug.apk` konumunda oluşur.

### 2. İzinlerin Verilmesi

İlk kurulumdan sonra **Ayarlar** sekmesinden gerekli izinleri açın:

1. **Erişilebilirlik Servisi (Zorunlu):** Ajanın ekranı okuyabilmesi ve dokunma/yazma yapabilmesi için Android Erişilebilirlik ayarlarından Odkan'ı etkinleştirin.
2. **Bildirim Erişimi (İsteğe Bağlı):** Bildirimleri okuyup temizleyebilmesi için gereklidir.
3. **Diğer Uygulamaların Üzerinde Gösterme (İsteğe Bağlı):** Yüzen mikrofon balonunu ve canlı durum göstergesini kullanmak için açın.
4. **Çalışma Zamanı İzinleri:** Mikrofon, konum, rehber, arama, SMS ve takvim izinlerini başlangıçta onaylayın.

### 3. Yapay Zeka Sağlayıcısı Tanımlama

**Ayarlar > Yapay Zeka Sağlayıcıları** bölümünden en az bir profil ekleyin:

- **Ücretsiz Başlangıç (Önerilen):** Google Gemini (ör. Flash / Flash-Lite) veya NVIDIA NIM ücretsiz API anahtarlarınızı ekleyin. Listeden modelinizi seçip kaydedin. Ekran görüntüsü analizi için görsel destekli (vision) modeller tercih edilmelidir.
- **Diğer Sağlayıcılar ve Yerel Sunucu:** OpenAI, OpenRouter ya da yerel ağınızdaki Ollama / LM Studio (`Kendi Sunucum / Local`, ör. `http://192.168.1.50:11434/v1`) profillerini tanımlayın.
- **Yedekli Sıralama (Failover):** Birden fazla ücretsiz veya ücretli profil ekleyip sıralayabilirsiniz. İlk sıradaki profil kotaya takıldığında ajan alt sıradaki çalışan profile otomatik geçer.

### 4. Çalışma Modları

- **Canlı Ekran (Primary Display):** Ekstra yetki veya root gerektirmeden tüm Android cihazlarda doğrudan aktif ekran üzerinde çalışır.
- **Arka Planda Gizli (Virtual Display):** Shizuku yetkisi aktif olduğunda (Android 11+ cihazlarda Wireless Debugging ile rootsuz çalışır) hedef uygulamaları gizli bir sanal ekranda çalıştırır.

### 5. Sesli Uyandırma ve Kontrol

1. **Ayarlar > Ses ve Uyandırma** altından kullanmak istediğiniz dilin (~40 MB) çevrimdışı Vosk modelini bir kez indirin.
2. Çağrı kelimesini (varsayılan `odkan`) ve karşılama yanıtını düzenleyin.
3. Çağrı kelimesini söylediğinizde Odkan sizi karşılar ve komutu dinlemeye geçer.
4. İşlem devam ederken **"dur"**, **"iptal"** veya **"stop"** diyerek akışı hemen kesebilirsiniz.
5. Cihazın varsayılan asistan uygulaması olarak Odkan'ı seçerseniz sistem asistanı kısayolundan da doğrudan başlatabilirsiniz.

### 6. Token Limiti ve Ayar Yedekleme

- Ayarlar ekranındaki **Token Kullanımı ve Limit** kartından günlük/aylık harcanan token miktarını görebilir, günlük üst sınır koyabilirsiniz.
- **Ayarları Yedekle** ile tüm profillerinizi, API anahtarlarınızı ve ses tercihlerinizi `odkan_backup.json` olarak dışa aktarabilir, yeni kurulumda tek tuşla geri yükleyebilirsiniz.

### Deneyebileceğiniz Çok Adımlı Örnek Komutlar

**Ağ, Sistem ve Derin Ayar Operasyonları:**
- *"ofis_54 Wi-Fi ağına a1b2c3d5! şifresi ile bağlan."*
- *"Telefonumun adını 'Galaxy Note 8' olarak değiştir, sonra ana ekrana dön."*
- *"Durum çubuğundaki pil simgesinin yanında pil yüzdesini göster."*
- *"Bluetooth'u aç, bildirim sesini yüzde 30'a indir, medyayı tamamen sustur ve el fenerini yak."*

**Uygulama İçi Otonom Görevler:**
- *"Getir'i aç, karşına reklam çıkarsa kapat, tam buğday ekmek ara ve sepete at; ödeme aşamasında benden onay bekle."*
- *"Spotify'ı aç, çalışma listemi başlat ve sesi yarıya ayarla."*
- *"Chrome'da döviz kurlarını açıp güncel dolar kurunu bana sesli oku."*

**Konum, İletişim ve Arka Plan Asistanlığı:**
- *"Şu anki konumumu al, en yakın nöbetçi eczaneyi bul ve yürüyüş rotası başlat."*
- *"Okunmamış tüm bildirimleri özetle, kampanya ve reklam olanları tek tek temizle."*
- *"Rehberimden Ahmet Yılmaz'ı bul, 'Toplantıyı 15 dakika erteledim' diye SMS at ve yarına saat 10:00 için takvime toplantı ekle."*
- *"Yarın sabah 08:00 için alarm kur; ayrıca her sabah saat 09:00'da bugünkü takvim etkinliklerimi okumak için zamanlanmış görev oluştur."*
- *"Bugün konuşulanları özetleyip `toplanti_notu.txt` dosyasına kaydet ve dosyayı aç."*
