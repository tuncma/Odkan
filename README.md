[Read in English](#english)

# Odkan — Telefonunuzu Sizin Yerinizde Yöneten Otonom Android Ajanı (Beta)

> **Durum:** Erken Beta aşamasında aktif geliştirme. Gerçek cihaz testleri, hata bildirimleri ve pull request katkıları açıktır.

Bugüne kadar telefonlardaki sesli asistanlar hep aynı kalıpta kaldı: alarm kur, hava durumunu oku, karmaşık bir iş gelince de "bunu yapamıyorum" de. Masaüstünde **Cline**, **Google Antigravity** ve **OpenAI Skydive** gibi ajanlar ekranı okuyup karar veriyor, araç üretip işi baştan sona tamamlıyor. Mobil taraf ise hâlâ sabit kısayollara mahkumdu.

**Odkan**, o otonom ajan mimarisini doğrudan Android işletim sisteminin içine getirir.

Odkan bir sohbet botu değildir. Hedefi söylersiniz, yolu o çıkarır. Masaüstü bir ajana her görev için binlerce ayrı kalıp fonksiyon verilmez; eline terminal, dosya ve tarayıcı verilir, gerisini o çözer. Odkan da telefonda 50 tane kırılgan ezber araç taşımak yerine işletim sisteminin temel yeteneklerini doğrudan yapay zekanın eline verir: dinamik Android Intent'ler kurar, ContentProvider veritabanlarını sorgular, gerektiğinde arka planda HTTP/web araması yapar, yetmediği yerde insan gibi ekrana dokunup kaydırarak işi bitirir.

Üstelik yüksek API maliyetleri gerektirmez. Saha testlerinin tamamı **Google Gemini ve NVIDIA NIM'in ücretsiz (free tier) modelleri** üzerinde yapılmıştır. Küçük ve hızlı ücretsiz modeller bile sistem ayarlarının derinliklerine inebiliyor, çok adımlı uygulama akışlarını tamamlıyor ve günlük kullanımda akıcı sonuç veriyor.

---

## Canlı Demolar

> Videoları izlemek için GitHub sayfasına yüklenen MP4 oynatıcılarını kullanabilirsiniz (`Odkan_Demo_TR_Synced.mp4` ve `Odkan_Demo_Synced.mp4`).

### 1. Ücretsiz Gemini Hesaplarıyla Kesintisiz Auto-Failover (00:56)
- **Video:** [Odkan_Demo_TR_GitHub.mp4](https://github.com/tuncma/Odkan/blob/main/docs/images/Odkan_Demo_TR_GitHub.mp4)
- **Komut:** *"Pil göstergesinin yanında yüzdesi de yazsın"* (Türkçe cihaz, ücretsiz Gemini profilleri)
- **Öne Çıkanlar:** `00:23` anında birinci ücretsiz Gemini hesabı yanıt vermediğinde oturum bağlamını kaybetmeden otomatik olarak **`Google Gemini 2`** yedek hesabına geçer; tek aramada `Pil yüzdesini göster` anahtarını açar ve `00:56`'da ana ekrana döner.

### 2. Çapraz Dil: İngilizce Sesli Komut ile Türkçe Cihazda Gizli Android Auto Ayarı (01:57)
- **Video:** [Odkan_Demo_EN_GitHub.mp4](https://github.com/tuncma/Odkan/blob/main/docs/images/Odkan_Demo_EN_GitHub.mp4)
- **Komut:** *"Start the head unit server in Android Auto"* (İngilizce sesli komut, **Türkçe** Samsung Galaxy Note 8)
- **Öne Çıkanlar:** Sabit koordinat veya makro olmadan Ayarlar → *Uygulama bilgileri* → *Uygulama içi bildirim ayarları* yolunu kendisi keşfeder, geliştirici menüsünden **`Ana birim sunucusunu başlat`** seçeneğini etkinleştirir ve onay alarak ana ekrana döner.

### Ekran Görüntüleri

| Asistan Paneli (`Beta V0.1.1`) | Ayarlar ve Dil Kontrolü |
| :---: | :---: |
| <img src="docs/images/Screenshot_0.png" width="260" alt="Odkan Ana Ekran" /> | <img src="docs/images/Screenshot_1.png" width="260" alt="Odkan Ayarlar" /> |

---

## Odkan Neler Yapabilir?

Bir istek geldiğinde Odkan bunu üç yoldan hangisinin çözeceğine kendisi karar verir:

1. **Genel Bilgiyse Hiç Ekran Açmaz:** "Benzin nasıl üretilir?" gibi canlı veri veya cihaz müdahalesi gerektirmeyen soruları 1. turda doğrudan yanıtlayıp bitirir.
2. **Canlı Dış Veri Gerekiyorsa Arka Planda Sessizce Çözer:** "Bugün İstanbul'da benzin litre fiyatı ne kadar?" gibi bir soruda kullanıcı *"ekranda göster"* demediyse tarayıcı açıp ekranı kirletmez. `fetch_web` ile arka planda veriyi çekip sesli özetler.
3. **Telefon İşi veya Görsel Akışsa İşletim Sistemini Kullanır:**
   - **Sistem ve Donanım Ayarları:** Wi-Fi ağına şifreyle bağlanır, Bluetooth ve ses kanallarını kontrol eder, pil yüzdesini durum çubuğuna açar, kilit ekranı bilgilerini düzenler, Android Auto geliştirici menüsü gibi gizli ekranlara girip ana birim sunucusunu başlatır.
   - **Uygulamaları Hem Okur Hem Görür:** Önce düşük token maliyetli Accessibility DOM ağacını okur. Düğme metni olmayan kamera, harita veya tam ekran reklam gibi özel arayüzlerde ekran görüntüsü alıp görsel modelle koordinat bulur.
   - **Başlatıcı İkonu Olmayan Sistem Uygulamalarını da Bulur:** Ana ekranda ikonu bulunmayan sistem ve ayar modüllerini (`Android Auto` gibi) filtreleyip doğrudan ayar aktivitelerinden açabilir.
   - **Kullanıcı Adına Varsayım Yapmaz:** Yazılacak metin, mesaj içeriği veya karar noktası eksikse kendi kafasından değer uydurmaz; `ask_user` ile durup size sorar ve yanıtınızı sesle ya da dokunarak alıp devam eder.
   - **Sesli Uyandırma ve Canlı Yüzen Balon:** Çevrimdışı Vosk motoruyla belirlediğiniz isimle uyanır. Siz konuşurken mikrofon simgesi ses şiddetine göre titreşir; sessiz beklerken sabit durur. AI düşünürken veya ekranda çalışırken balonda beyin simgesi belirir; konuşurken ses dalgası gösterir. İstediğiniz anda "dur" veya "iptal" diyerek kesebilirsiniz.
   - **Sağlayıcı Kotasında Yedek Model (Failover):** Google Gemini, NVIDIA NIM, OpenAI, OpenRouter ya da yerel ağınızdaki Ollama / LM Studio sunucusunu aynı anda tanımlayabilirsiniz. Ücretsiz sağlayıcı dakikalık limite takıldığında oturumu koparmadan sıradaki yedeğe geçer.

---

## Benzer Projelerden Farkı

- **Cline / Google Antigravity** geliştirme ortamınızda dosya ve terminal yönetir; **Odkan** doğrudan Android cihazın içinde yaşar ve telefonu yönetir.
- **OpenAI Skydive** masaüstü ekranını görür ve klavye/fare kullanır; **Odkan** aynı gözlem-karar-eylem döngüsünü dokunmatik arayüze, Android Intent sistemine, bildirimlere ve donanım izinlerine taşır.
- Sabit koordinat veya makro ezberi yoktur. Samsung One UI, Xiaomi HyperOS veya saf Android ekranlarını canlı okuyarak uyum sağlar; bir düğme `ACTION_CLICK` erişilebilirlik tıklamasına tepki vermediğinde otomatik olarak gerçek koordinat dokunuşuna düşer.

---

## Teknik Mimari

Odkan, `minSdk 28` (Android 9) ile `targetSdk 35` (Android 15) aralığında saf Kotlin ve Jetpack Compose ile geliştirilmiştir.

### Teknoloji Yığını

| Katman | Kullanılan Teknolojiler |
| :--- | :--- |
| **Dil ve Derleme** | Kotlin `2.0.21`, AGP `8.7.2`, JVM Target `17`, KSP `2.0.21-1.0.28` |
| **Arayüz ve Overlay** | Jetpack Compose (BOM `2024.10.01`), Material 3 (`material-icons-extended`), `WindowManager` |
| **Kalıcı Hafıza** | Room `2.6.1` (`UserMemoryEntity`, `ScheduledTaskEntity`, `AudioJournalEntity`) |
| **Zamanlama ve Asenkron** | WorkManager `2.9.0` (`CoroutineWorker`), Kotlin Coroutines `1.9.0`, Serialization `1.7.3` |
| **Ses ve Uyandırma** | Vosk Android `0.3.75` (çevrimdışı wake-word), Android `TextToSpeech` ve `SpeechRecognizer` |
| **Sistem ve Görüş** | `AccessibilityService`, `MediaProjection`, `NotificationListenerService`, Shizuku `13.1.5`, Play Services Location `21.3.0` |

### Çekirdek Motor ve Tasarım Kararları

1. **`UniversalAgentOrchestrator`:** En fazla 25 adımlık otonom döngüyü, kilit ekranı ve Shizuku durum algılamasını, `Reply Language` / `Device System UI Language` ayrımını (farklı cihaz dilinde doğru arama yapabilme), aktif paket takibini (görev bitince açık uygulamayı kapatıp ana ekrana dönme teklifi dahil), `finish_task(succeeded, evidence)` doğrulama korumasını, `LoopGuard` kurtarmasını ve `AgentLogger` (`odkan_session_logs.json`) kalıcı günlük kaydını yönetir.
2. **`GeminiAgentBrain` ve `AgentSession`:** Gemini Native (`functionDeclarations` + `inlineData`) ile OpenAI uyumlu (`/chat/completions` + `tools` + `image_url`) protokollerini tek oturum nesnesinde birleştirir. Eski ekran DOM çıktılarını ve eski ekran görüntülerini her yeni gözlemde budar, geçmiş 34 mesaj sınırını geçerken yetim `functionResponse` / `tool` bloğu kalmasını önler. Şema JSON önbelleklemesi ve sadeleştirilmiş araç seti sayesinde Tur #1 istek boyutu ~11–12 KB (~3.000 token) seviyesindedir.
3. **`AiAccessibilityService` ve `DualLayerInputEngine`:**
   - Android 9 (API 21–29) ve Android 11+ üzerinde aktif/odaklı pencereyi seçer; kamera gibi uygulamalardaki anlamsız `"NONE"` yer tutucu katmanlarını temizler, checkbox/switch öğelerinde `[on]` / `[off]` ve `stateDescription` durumunu çıkarır.
   - Dinamik `RecyclerView` / `ListView` kapsayıcılarını `refreshContainerIfNeeded` ile tazeleyerek Android 9 önbellek körlüğünü önler; `captureSettledScreenDom` ile arama ve yükleme ekranlarının oturmasını bekler ve `TypeTextTool`'da yalnızca `[edit]` alanlara yazım kilidi (`isElementEditable`) uygular.
   - `clickNode` başarısız olduğunda veya aynı ekranda (`uiHash`) aynı düğme ikinci kez tıklandığında otomatik olarak `dispatchGesture` (varsa Shizuku `cmd input` fallback'i) ile gerçek dokunuş uygular.
   - Ekran görüntüsü gerektiğinde Android 11+ üzerinde `AccessibilityService.takeScreenshot`, Android 9–10 cihazlarda `MediaProjectionCapturer` kullanır.
4. **`VoiceListenDialog` & `WakeWordService`:** Uygulama içi sesli komutlar sistemin harici penceresi yerine Odkan'ın seçili diline (`TR`/`EN`) uyumlu `VoiceListenDialog` üzerinden alınır; arka plan Vosk dinleyicisi ise donanım devir teslim koruması ve TTS hoparlör yankı filtresi (`isSpeaking`) ile çalışır.
5. **`LoopGuard`:** Ekran `uiHash` geçmişini ve A-B-A-B / A-B-C salınımlarını izler. Takılma anında Shizuku gerektirmeyen kademeli kurtarma (`GLOBAL_ACTION_BACK`, dış dokunma, yalnızca 3. denemede Shizuku varsa yeniden başlatma) uygular ve güncel DOM'u hemen modele geri besler.
6. **`AgentToolRegistry` (23 Evrensel Primitive):**
   - **Ekran ve Başlatma (4):** `read_screen_dom`, `capture_screen`, `list_installed_apps` (çoklu virgüllü filtre + Launcher dışı sistem/ayar paketleri), `launch_app` (Launcher + Settings Activity fallback)
   - **Dokunma ve Girdi (7):** `click_node`, `tap_coords`, `type_text`, `scroll_screen`, `press_key` (`BACK`, `HOME`, `ENTER`, `RECENTS`, `NOTIFICATIONS`, `QUICK_SETTINGS`, `POWER_DIALOG`), `wait_ms`, `touch_gesture` (`long_press`, `swipe`, `draw_path`, `pinch_zoom`)
   - **Dinamik OS, Web ve Cihaz (6):** `send_intent` (herhangi bir Android Intent oluşturma), `query_content` (SMS, Rehber, Takvim gibi ContentProvider URI sorgulama), `exec_shell` (Shizuku kabuk komutları), `fetch_web` (arka plan HTTP/API ve arama), `get_device_context`, `get_location`
   - **Bildirim, Hafıza ve Etkileşim (6):** `read_notifications`, `clear_notifications`, `recall`, `remember`, `ask_user`, `finish_task`
7. **Güvenlik ve Kotadan Koruma:** Riskli araçlar (`exec_shell`, `clear_notifications`, `make_phone_call`, `send_sms`, `delete_file` ve `CALL` aksiyonlu `send_intent`) Ayarlar'daki onay politikasıyla korunabilir. Günlük token sayacı belirlenen limite ulaşınca sesli ve yazılı uyarı verir.

---

## Kurulum ve Kullanım Kılavuzu

### 1. Derleme

Projeyi Android Studio ile açın veya proje kök dizininde debug APK oluşturun:

```bash
./gradlew :app:assembleDebug
```

Çıktı dosyası `app/build/outputs/apk/debug/app-debug.apk` yolunda üretilir.

### 2. İzinlerin Verilmesi

Kurulum sonrası **Ayarlar** sekmesinden gerekli izinleri açın:

1. **Erişilebilirlik Servisi (Zorunlu):** Ekran DOM'unu okumak ve dokunma/kaydırma/yazma yapabilmek için etkinleştirin.
2. **Bildirim Erişimi (İsteğe Bağlı):** Arka planda bildirimleri okuyup yönetmek için gereklidir.
3. **Diğer Uygulamaların Üzerinde Gösterme (İsteğe Bağlı):** Yüzen mikrofon/beyin balonunu gösterir.
4. **Çalışma Zamanı İzinleri:** Mikrofon, konum, rehber, arama, SMS ve takvim izinlerini onaylayın.

### 3. Yapay Zeka Sağlayıcısı Tanımlama

**Ayarlar > Yapay Zeka Sağlayıcıları** altından profil ekleyin:

- **Ücretsiz Başlangıç:** **Google Gemini** (ör. `gemini-flash-lite-latest` veya `gemini-2.5-flash`) ya da **NVIDIA NIM** API anahtarınızı ekleyin. Anahtara bağlı model listesi otomatik çekilir.
- **Diğer Sağlayıcılar ve Yerel Sunucu:** OpenAI, OpenRouter veya yerel ağınızdaki Ollama / LM Studio sunucusunu (`http://192.168.1.50:11434/v1` gibi) tanımlayın.
- **Failover Sıralaması:** Profilleri yukarı-aşağı sıralayabilirsiniz. Üstteki profil 429 kotasına takıldığında oturum kesilmeden sıradaki profile devreder.

### 4. Çalışma Modları, Ses ve Kişiselleştirme

- **Canlı Ekran (Primary Display):** Root veya Shizuku olmadan tüm Android 9+ cihazlarda doğrudan aktif ekranda çalışır.
- **Arka Planda Gizli (Virtual Display):** Shizuku aktifse (Android 11+ cihazlarda Wireless Debugging ile rootsuz açılır) hedef uygulamayı izole bir sanal ekranda çalıştırır.
- **Ses ve Uyandırma:** Ayarlar'dan ilgili dilin (~40 MB) çevrimdışı Vosk modelini bir kez indirin, çağrı ismini belirleyin.
- **Adımları Seslendir / İsteği Onaylat:**
  - *Adımları Seslendir* kapalıysa ara adımlar yerine yalnızca sorular ve görev sonucu seslendirilir.
  - *İsteği Onaylat* kapalıysa söylediğiniz komut tekrar sorulmadan doğrudan çalıştırılır.
- **Etkinlikler ve Yedekleme:** Etkinlikler sekmesinden her turdaki token tüketimini, gönderilen DOM ağaçlarını ve hataları kopyalayıp dosya olarak paylaşabilir; Ayarlar'dan tüm profilleri `odkan_backup.json` ile dışa/içe aktarabilirsiniz.

---

## Beta Durumu ve Katkı Çağrısı

Odkan şu anda **erken Beta** (`v0.1.0`) aşamasındadır. Android üreticilerinin arayüz ve erişilebilirlik davranışları cihazdan cihaza farklılık gösterdiği için farklı telefonlarda yapılan testler projenin sağlamlaşmasını doğrudan hızlandırır.

Katkı sağlayabileceğiniz alanlar:
- Farklı marka ve Android sürümlerinde karşılaşılan hataları **Etkinlikler** ekranından alınan loglarla birlikte **Issue** olarak paylaşmak,
- Görsel ekran analizi, çoklu adım planlama veya erişilebilirlik iyileştirmeleri için **Pull Request** göndermek,
- Yeni yerel/açık LLM profilleri üzerinde hız ve token testleri yapmak.

### Deneyebileceğiniz Örnek Komutlar

- *"Pil göstergesinin yanında yüzdesi de yazsın."*
- *"ofis_54 Wi-Fi ağına a1b2c3d5! şifresi ile bağlan."*
- *"Android Auto'dan ana birim sunucusunu başlat."*
- *"İstanbul Avrupa Yakası'nda bugünkü ortalama benzin litre fiyatı ne kadar?"*
- *"Telefonumun ekran parlaklığını biraz kıs, Bluetooth'u aç ve bildirim sesini yüzde 50'ye getir."*
- *"Okunmamış tüm bildirimleri özetle, reklam olanları temizle."*
- *"Rehberden Ahmet'i bul, yolda olduğumu yazan bir SMS gönder ve yarın saat 10:00'a alarm kur."*

---

<a id="english"></a>

# Odkan — Autonomous AI Agent That Operates Your Android Device (Beta)

> **Status:** Early Beta under active development. Real-device testing, issue reports, and pull requests are welcome.

Mobile voice assistants have stayed in the same narrow lane for years: set a timer, read the weather, and say "I can't do that" as soon as a task crosses app boundaries. Meanwhile, desktop agents like **Cline**, **Google Antigravity**, and **OpenAI Skydive** read live screens, decide what tools to invoke, and finish multi-step jobs on their own.

**Odkan** brings that autonomous agent loop directly into Android.

Odkan is not a chat wrapper. You state a goal and the agent works out the path. A desktop agent does not ship with 1,000 hardcoded macros for every website or terminal task — it gets shell, network, and UI primitives and reasons from there. Odkan follows the same design: instead of bloating prompts with 50 brittle single-purpose wrappers, it exposes core Android OS primitives to the LLM. It constructs dynamic Intents, queries system ContentProviders, fetches live web/API data silently in the background, or drives the live touchscreen when UI interaction is needed.

You do not need an expensive API budget to run it. Beta testing runs on the **free tiers of Google Gemini and NVIDIA NIM**. Lightweight free models handle deep system settings, live browser lookups, and multi-app UI flows quickly enough for everyday use.

---

## Live Demos

> Watch the synced screen recordings attached to this repository (`Odkan_Demo_TR_Synced.mp4` and `Odkan_Demo_Synced.mp4`).

### 1. Seamless Auto-Failover Across Free-Tier Gemini Accounts (00:56)
- **Video:** [Odkan_Demo_TR_GitHub.mp4](https://github.com/tuncma/Odkan/blob/main/docs/images/Odkan_Demo_TR_GitHub.mp4)
- **Voice Goal:** *"Show the battery percentage next to the battery icon"* (free-tier Gemini profiles)
- **Highlight:** At `00:23`, when the primary free Gemini account stops responding, Odkan preserves session context, automatically fails over to **`Google Gemini 2`**, flips the target switch on the first search attempt, and returns home hands-free.

### 2. Cross-Language Control: English Voice Command on a Turkish Android Device (01:57)
- **Video:** [Odkan_Demo_EN_GitHub.mp4](https://github.com/tuncma/Odkan/blob/main/docs/images/Odkan_Demo_EN_GitHub.mp4)
- **Voice Goal:** *"Start the head unit server in Android Auto"* (English voice command on a **Turkish-locale** Samsung Galaxy Note 8)
- **Highlight:** With zero hardcoded coordinates or scripts, Odkan navigates Settings → *App Info* → *In-app notification settings*, opens the developer menu, enables **Start head unit server**, and confirms returning home.

### Screenshots

| Assistant Panel (`Beta V0.1.1`) | Settings & Language Control |
| :---: | :---: |
| <img src="docs/images/Screenshot_0.png" width="260" alt="Odkan Assistant Panel" /> | <img src="docs/images/Screenshot_1.png" width="260" alt="Odkan Settings" /> |

---

## What Odkan Can Do

For every request, Odkan chooses the cleanest execution path:

1. **Direct Knowledge Without Launching Anything:** General questions that require no live external data or device changes ("How is gasoline refined?") finish on Turn 1 via `finish_task` without opening a single app.
2. **Silent Background Web & API Queries:** When you ask for live facts ("What is today's fuel price in Istanbul?") without asking to view a page on screen, Odkan calls `fetch_web` in the background and reads out the answer without opening Chrome.
3. **Full OS & Touch Automation When Needed:**
   - **Deep System Settings:** Connects to Wi-Fi with a password, toggles Bluetooth or individual audio streams, enables status-bar battery percentage, updates lock-screen owner text, or navigates developer menus inside Android Auto to start the head unit server.
   - **Dual Screen Perception (DOM + Vision):** Reads the pruned Accessibility UI tree first to save tokens. For custom views, camera controls, or splash ads with unlabeled buttons, it captures the screen and lets a Vision model pinpoint exact coordinates.
   - **Finds Non-Launcher System Apps:** Discovers hidden settings-only system packages (such as `com.google.android.projection.gearhead` for Android Auto) even when they have no home-screen launcher icon.
   - **Never Invents Missing User Intent:** If required text, targets, or choices are unspecified, Odkan stops and asks via `ask_user` instead of guessing placeholder values.
   - **Offline Wake-Word & Live Status Bubble:** Listens offline via Vosk for your custom wake phrase. The floating microphone icon shakes with voice amplitude only while you are actually speaking, switches to a pulsing brain icon while the AI is reasoning or acting, renders a live waveform during TTS playback, and aborts immediately when you say "stop" or "cancel".
   - **Automatic Provider Failover:** Configure Google Gemini, NVIDIA NIM, OpenAI, OpenRouter, or a self-hosted Ollama / LM Studio endpoint in priority order. When a free-tier profile hits a 429 rate limit, Odkan switches seamlessly to the next active backup mid-session.

---

## How It Differs from Similar Tools

- **Cline / Google Antigravity** operate inside your developer workspace; **Odkan** operates natively inside Android.
- **OpenAI Skydive** observes desktop windows and sends mouse/keyboard events; **Odkan** brings that same observe-reason-act loop to mobile touchscreens, Android Intents, notifications, and system providers.
- No fragile coordinate macros. It reads live UI trees across Samsung One UI, Xiaomi HyperOS, and stock Android, and automatically falls back from Accessibility `ACTION_CLICK` to hardware-level `dispatchGesture` coordinate taps whenever a custom view ignores accessibility clicks.

---

## Technical Architecture

Written in pure Kotlin and Jetpack Compose for `minSdk 28` (Android 9) through `targetSdk 35` (Android 15).

### Tech Stack

| Layer | Technologies & Versions |
| :--- | :--- |
| **Language & Build** | Kotlin `2.0.21`, AGP `8.7.2`, JVM Target `17`, KSP `2.0.21-1.0.28` |
| **UI & Overlay** | Jetpack Compose (BOM `2024.10.01`), Material 3 (`material-icons-extended`), `WindowManager` |
| **Persistence** | Room `2.6.1` (`UserMemoryEntity`, `ScheduledTaskEntity`, `AudioJournalEntity`) |
| **Scheduling & Async** | WorkManager `2.9.0` (`CoroutineWorker`), Kotlin Coroutines `1.9.0`, Serialization `1.7.3` |
| **Voice Pipeline** | Vosk Android `0.3.75` (offline wake-word), Android `TextToSpeech` & `SpeechRecognizer` |
| **OS & Vision Layer** | `AccessibilityService`, `MediaProjection`, `NotificationListenerService`, Shizuku `13.1.5`, Play Services Location `21.3.0` |

### Core Engine Design

1. **`UniversalAgentOrchestrator`:** Runs the 25-step agent loop, lock-screen and Shizuku capability detection, `Reply Language` vs. `Device System UI Language` separation (cross-language menu search), active foreground package tracking (prompting to close the opened app and return home after completion), `finish_task(succeeded, evidence)` verification guard, `LoopGuard` recovery, and persistent session logging (`odkan_session_logs.json`).
2. **`GeminiAgentBrain` & `AgentSession`:** Unified multi-protocol client handling Gemini Native (`functionDeclarations` + `inlineData`) and OpenAI-compatible (`/chat/completions` + `tools` + `image_url`) sessions. Prunes stale DOM trees and screenshots on every new observation while enforcing a 34-message history cap without leaving orphaned tool responses. Cached tool schemas and the 23-primitive design bring Turn 1 payloads down to ~11–12 KB (~3,000 tokens).
3. **`AiAccessibilityService` & `DualLayerInputEngine`:**
   - Selects focused/active windows reliably on Android 9 through Android 15, strips placeholder `"NONE"` nodes in camera/system layouts, exposes `[on]`/`[off]` toggle states and `stateDescription`.
   - Refreshes dynamic `RecyclerView` / `ListView` containers (`refreshContainerIfNeeded`) to prevent Android 9 `AccessibilityCache` blind spots, waits via `captureSettledScreenDom` for async search results and loading bars to settle, and enforces `[edit]` validation (`isElementEditable`) in `TypeTextTool`.
   - Tracks unchanged `(elementId, uiHash)` pairs so a repeated click automatically upgrades to a real coordinate gesture tap (`dispatchGesture` / Shizuku `cmd input` fallback).
   - Uses `AccessibilityService.takeScreenshot` on Android 11+ and `MediaProjectionCapturer` on Android 9–10.
4. **`VoiceListenDialog` & `WakeWordService`:** In-app voice commands use Odkan's own localized `VoiceListenDialog` instead of external system popups, while `WakeWordService` includes hardware mic handoff cooldowns and a TTS speaker echo guard (`isSpeaking`).
5. **`LoopGuard`:** Detects static stalls and A-B-A-B / A-B-C UI oscillations. Runs non-Shizuku staged recovery (`GLOBAL_ACTION_BACK`, outside tap, optional Shizuku force-restart on attempt 3) and immediately refreshes the post-recovery `screen_dom` sent to the LLM.
6. **`AgentToolRegistry` (23 Universal Primitives):**
   - **Screen & Launch (4):** `read_screen_dom`, `capture_screen`, `list_installed_apps` (comma-separated multi-keyword filter + non-launcher system/settings package discovery), `launch_app`
   - **Touch & Input (7):** `click_node`, `tap_coords`, `type_text`, `scroll_screen`, `press_key` (`BACK`, `HOME`, `ENTER`, `RECENTS`, `NOTIFICATIONS`, `QUICK_SETTINGS`, `POWER_DIALOG`), `wait_ms`, `touch_gesture` (`long_press`, `swipe`, `draw_path`, `pinch_zoom`)
   - **Dynamic OS, Web & Device (6):** `send_intent`, `query_content`, `exec_shell`, `fetch_web`, `get_device_context`, `get_location`
   - **Notifications, Memory & Interaction (6):** `read_notifications`, `clear_notifications`, `recall`, `remember`, `ask_user`, `finish_task`
7. **Guardrails & Token Tracking:** High-impact actions (`exec_shell`, `clear_notifications`, `make_phone_call`, `send_sms`, `delete_file`, and `CALL` intents) support explicit user confirmation. Daily/monthly counters warn before hitting configured limits.

---

## Setup and User Guide

### 1. Build

Open in Android Studio or build a debug APK from the repository root:

```bash
./gradlew :app:assembleDebug
```

Output path: `app/build/outputs/apk/debug/app-debug.apk`.

### 2. Permissions

Open **Settings** inside Odkan after install and enable:

1. **Accessibility Service (Required):** Enables screen reading and UI/gesture execution.
2. **Notification Access (Optional):** Allows reading and dismissing notifications in the background.
3. **Display Over Other Apps (Optional):** Enables the floating voice/status bubble.
4. **Runtime Permissions:** Grant microphone, location, contacts, phone, SMS, and calendar access.

### 3. AI Provider Setup

Under **Settings > AI Providers**, add one or more profiles:

- **Free Quick Start:** Choose **Google Gemini** (e.g. `gemini-flash-lite-latest` or `gemini-2.5-flash`) or **NVIDIA NIM**, enter your key, and pick a discovered model.
- **Other Cloud or Local Servers:** Configure OpenAI, OpenRouter, or a local Ollama / LM Studio server (`http://192.168.1.50:11434/v1`).
- **Ordered Failover:** Reorder enabled profiles anytime; rate-limit errors trigger seamless failover down the list.

### 4. Execution Modes, Voice & Customization

- **Primary Display:** Runs on your active screen across Android 9+ devices without root or Shizuku.
- **Virtual Display:** Runs target apps inside an isolated virtual display when Shizuku is active (rootless via Wireless Debugging on Android 11+).
- **Offline Wake-Word:** Download the ~40 MB Vosk model for your language once in Settings and customize the wake phrase.
- **Speak Step Updates / Confirm Request:** Toggle step-by-step narration or pre-execution confirmation anytime.
- **Activity Logs & Backup:** Copy or share full session logs (including DOM snapshots and token counts) from the Activities tab, and export/import all profiles and voice preferences via `odkan_backup.json`.

---

## Beta Status and Contributing

Odkan is in **early Beta** (`v0.1.0`). Vendor skins vary widely in how they expose Accessibility trees, so real-device reports are the fastest way to harden it across phones.

Contributions welcome:
- Test on your device and open an **Issue** with exported logs from the Activities tab when something behaves unexpectedly.
- Submit **Pull Requests** improving multi-step planning, gesture/DOM edge cases, or local LLM support.

### Example Prompts to Try

- *"Show battery percentage next to the battery icon in the status bar."*
- *"Connect to the 'ofis_54' Wi-Fi network using password 'a1b2c3d5!'."*
- *"Start the Android Auto head unit server."*
- *"What is today's fuel price in Istanbul European side?"*
- *"Lower screen brightness slightly, turn on Bluetooth, and set notification volume to 50%."*
- *"Summarize all unread notifications and clear the promotional ones."*
- *"Find John in my contacts, send an SMS saying I am on my way, and set an alarm for 10:00 tomorrow."*
