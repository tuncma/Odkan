# Odkan — Telefonunuzu Sizin Yerinizde Yöneten Otonom Android Ajanı (Beta)

[English Documentation](#english)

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

---

<a id="english"></a>

# Odkan — Autonomous AI Agent That Operates Your Android Device (Beta)

[Türkçe Dokümantasyon](#odkan--telefonunuzu-sizin-yerinizde-yöneten-otonom-android-ajanı-beta)

> **Status:** Active early Beta. Real-device testing, bug reports, and pull requests are welcome.

For years, mobile voice assistants have been stuck doing the basics: setting timers, reading the weather, and replying "I can't do that" whenever a task spans across apps. Meanwhile, desktop tools like **Cline**, **Google Antigravity**, and **OpenAI Skydive** started seeing screens, reasoning through steps, and finishing complex work end-to-end.

**Odkan** brings that autonomous agent loop natively to Android.

Odkan is not another chat wrapper. You state the goal, and the agent figures out how to get there. It decides which app to open, which menu to dig into, how to dismiss an interstitial ad, and whether the job is actually done. When a screen requires touch input, it taps, scrolls, and types. When a task can be handled silently without opening an app, it calls Android system tools directly in the background.

You do not need an expensive API bill to run it either. All beta testing was conducted on the **free tiers of Google Gemini and NVIDIA NIM**. Even with lightweight free models, Odkan navigates system settings, handles multi-step app flows, and responds fast enough for daily use.

---

## What Odkan Can Do

When you issue a command, Odkan combines UI automation with background system access:

- **Navigates Deep System Settings:** Opens Settings, walks through device menus, connects to a Wi-Fi network with a password, renames your phone, toggles battery percentage in the status bar, and adjusts radios or audio streams.
- **Reads the Screen and Sees It Visually:** Inspects the compact Accessibility tree first to keep token usage low. When custom UI elements, maps, or full-screen splash ads hide their close buttons, it captures the screen and passes the image to a Vision-capable model to locate exact tap coordinates.
- **Runs Background Tasks Even While Locked:** Summarizes unread notifications, clears promotional alerts, looks up contacts, reads and sends SMS messages, manages calendar events, sets alarms or timers, and controls individual volume channels without launching a single app window.
- **Free-Tier Friendly with Automatic Failover:** Configure profiles for Google Gemini, NVIDIA NIM, OpenAI, OpenRouter, or your own local Ollama / LM Studio server. If your primary free endpoint hits a rate limit or stops responding, Odkan switches to the next working backup profile mid-session without dropping your task.
- **Hidden Background Execution (Virtual Display):** On devices with Shizuku enabled, Odkan can launch and drive apps inside an isolated virtual display and mute their audio while you continue using your phone normally.
- **Offline Wake-Word and Hands-Free Control:** Uses Vosk to listen offline for your custom wake phrase (`odkan` or any name you pick). It speaks short progress updates aloud, asks before risky actions if enabled, and stops the moment you say "stop" or "cancel".
- **Zero-Bloat Dynamic Memory (`recall` / `remember`):** Instead of stuffing long memory logs into every prompt, Odkan keeps learned preferences and past app quirks in a local Room database and queries only what matters for the current goal.

---

## How It Compares to Similar Tools

- **Cline / Antigravity** live inside your code editor and developer workspace; **Odkan** lives inside Android itself.
- **Skydive** watches your desktop screen and drives mouse and keyboard input; **Odkan** brings that same observe-reason-act loop to touchscreens, notifications, and Android system APIs.
- There are no brittle coordinate scripts or hardcoded macros. The agent reads live UI trees across Samsung One UI, Xiaomi HyperOS, and stock Android and adapts on the fly.

---

## Beta Status and Contributing

Odkan is currently in **early Beta** under active development. Beta runs on **NVIDIA NIM and Google Gemini free models** already deliver solid speed and accuracy, yet Android vendors vary widely in how they expose Accessibility trees and system menus. Real-world testing across different phones is the fastest way to harden it.

Ways you can help:
- Test Odkan on your device (Samsung, Xiaomi, Pixel, Oppo, OnePlus, etc.) and open an **Issue** when an app flow or OS dialog trips it up.
- Add new modular capabilities by implementing the `AgentTool` interface.
- Submit **Pull Requests** improving multi-step planning, visual coordinate grounding, or local LLM compatibility.

---

## Technical Architecture

Built in pure Kotlin and Jetpack Compose for Android `minSdk 28` (Android 9) through `targetSdk 35` (Android 15).

### Tech Stack

| Layer | Technologies & Versions |
| :--- | :--- |
| **Language & Build** | Kotlin `2.0.21`, AGP `8.7.2`, JVM Target `17`, KSP `2.0.21-1.0.28` |
| **UI** | Jetpack Compose (BOM `2024.10.01`), Material 3, live EN/TR language switching |
| **Persistence** | Room `2.6.1` (`UserMemoryEntity`, `ScheduledTaskEntity`, `AudioJournalEntity`) |
| **Scheduling & Async** | WorkManager `2.9.0` (`CoroutineWorker`), Kotlin Coroutines `1.9.0` |
| **Voice Pipeline** | Vosk Android `0.3.75` (offline wake-word), Android `TextToSpeech` & `SpeechRecognizer` |
| **Device & Privilege Layer** | `AccessibilityService`, `NotificationListenerService`, Shizuku API `13.1.5`, Play Services Location `21.3.0` |

### Core Components

1. **`UniversalAgentOrchestrator`:** Manages the 25-step reasoning-action loop, voice confirmation flow, lock-screen detection, and `LoopGuard` recovery hooks.
2. **`GeminiAgentBrain`:** Unified multi-protocol LLM client supporting Gemini Native (`inlineData` + `functionDeclarations`) and OpenAI-compatible (`/chat/completions` + `image_url` + `tools`) APIs inside a single `AgentSession`. Automatically prunes stale screen observations and preserves valid tool-call boundaries when trimming long histories.
3. **`LoopGuard`:** Tracks screen state hashes (`uiHash`) across turns. When the agent gets stuck repeating actions on the same screen, it attempts automated recovery steps before tripping the circuit breaker and asking the user.
4. **`AgentToolRegistry` (42 Modular Tools):**
   - **UI & Navigation:** `read_screen_dom`, `capture_screen`, `launch_app`, `list_installed_apps`, `click_node`, `tap_coords`, `type_text`, `scroll_screen`, `press_key`, `wait`, `open_system_settings`
   - **Background System & Comms:** `get_device_context`, `read_notifications`, `clear_notifications`, `search_contacts`, `make_phone_call`, `send_sms`, `read_sms`, `read_calendar_events`, `add_calendar_event`, `set_alarm`, `set_timer`, `toggle_flashlight`, `control_volume_media`
   - **Location, Web & Files:** `get_location`, `open_map_with_route`, `open_url`, `list_files`, `read_text_file`, `write_text_file`, `download_file`, `delete_file`, `move_file`, `open_file`, `get_storage_info`
   - **Dynamic Memory & Scheduling:** `recall`, `remember`, `schedule_task`, `list_scheduled_tasks`, `cancel_scheduled_task`, `ask_user`, `finish_task`
5. **Safety & Token Guardrails:** Sensitive tools (`make_phone_call`, `send_sms`, `write_text_file`, `delete_file`, `move_file`, `add_calendar_event`, `set_alarm`, `set_timer`, `toggle_flashlight`, `clear_notifications`) support explicit user confirmation. Daily and monthly token counters trigger voice and log warnings when a configured daily limit is reached.

---

## Setup and User Guide

### 1. Build

Open the project in Android Studio or build the debug APK from the repository root:

```bash
./gradlew :app:assembleDebug
```

The APK will be generated at `app/build/outputs/apk/debug/app-debug.apk`.

### 2. Grant Permissions

After installing, open the **Settings** tab inside Odkan and enable:

1. **Accessibility Service (Required):** Required so the agent can read screen layouts and perform taps, scrolls, and text entry.
2. **Notification Access (Optional):** Enables reading and dismissing notifications in the background.
3. **Display Over Other Apps (Optional):** Needed for the floating microphone bubble and status overlay.
4. **Runtime Permissions:** Approve microphone, location, contacts, phone, SMS, and calendar access on first launch.

### 3. Configure AI Providers

Open **Settings > AI Providers** and add at least one profile:

- **Free Quick Start (Recommended):** Select **Google Gemini** (e.g. Flash or Flash-Lite) or **NVIDIA NIM**, paste your free API key, pick a model from the discovered list, and save. Choose a Vision-capable model if you want screenshot inspection.
- **Other Cloud or Local Servers:** Add **OpenAI**, **OpenRouter**, or select **Local / Custom Server** for Ollama or LM Studio (e.g. `http://192.168.1.50:11434/v1`).
- **Ordered Failover:** Add multiple profiles and arrange their order. The top profile acts as master; if it fails or hits rate limits, Odkan automatically falls back down the list.

### 4. Execution Modes

- **Primary Display:** Runs directly on your active screen on any Android phone without root or extra setup.
- **Virtual Display (Background):** When Shizuku is running (possible without root via Wireless Debugging on Android 11+), runs target apps inside a hidden virtual display.

### 5. Voice Wake-Word and Controls

1. Under **Settings > Voice & Wake-Word**, download the ~40 MB offline Vosk model for your preferred language once.
2. Set your wake phrase (default `odkan`) and custom greeting response.
3. Speak the wake phrase to wake Odkan and give your instruction hands-free.
4. Say **"stop"** or **"cancel"** at any time during execution to abort immediately.
5. Optionally set Odkan as your device's default digital assistant app to launch it from system gestures or buttons.

### 6. Token Limits and Backup

- Track daily and monthly usage under **Token Usage & Limit**, and set a daily cap to receive warnings before exceeding your quota.
- Export all provider profiles, API keys, and voice preferences to `odkan_backup.json` and restore them anytime on a fresh install.

### Multi-Step Prompts to Try

**Network, System & Deep Settings:**
- *"Connect to the 'ofis_54' Wi-Fi network using the password 'a1b2c3d5!'."*
- *"Rename my phone to 'Galaxy Note 8', then return to the home screen."*
- *"Turn on battery percentage next to the battery icon in the status bar."*
- *"Enable Bluetooth, set notification volume to 30%, mute media, and turn on the flashlight."*

**Autonomous In-App Tasks:**
- *"Open my grocery delivery app, dismiss any popup ad, search for whole wheat bread, add it to the cart, and wait for my approval at checkout."*
- *"Open Spotify, start my focus playlist, and set media volume to 50%."*
- *"Open exchange rates in Chrome and read today's USD rate aloud."*

**Location, Messaging & Background Assistance:**
- *"Get my current location, find the nearest open pharmacy, and start walking directions."*
- *"Summarize all my unread notifications and dismiss every promotional alert."*
- *"Find John Doe in my contacts, send an SMS saying 'Meeting pushed back 15 minutes', and add a calendar event for tomorrow at 10:00."*
- *"Set an alarm for 08:00 tomorrow, and schedule a recurring task at 09:00 every day to read my calendar events."*
- *"Summarize today's notes into `meeting_notes.txt` and open the file."*
