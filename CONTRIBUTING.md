# Contributing to Odkan / Odkan'a Katkıda Bulunma

Katkıların tümü memnuniyetle karşılanır! Odkan, gereksiz makro ezberleri olmadan işletim sisteminin temel yeteneklerini kullanan modüler bir Android ajanıdır.

---

## Kurulum ve Derleme / Local Setup

1. Android Studio (Ladybug+ veya güncel sürüm) ve **JDK 17** kurulu olduğundan emin olun.
2. Depoyu klonlayın:
   ```bash
   git clone https://github.com/tuncma/Odkan.git
   cd Odkan
   ```
3. Derleyin ve bağlı cihaza kurun:
   ```bash
   ./gradlew :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

## Mimari Kurallar / Architecture Guidelines

- **Yeni Araçlar (`runtime/tools/`):** Yeni bir cihaz yeteneği eklerken `AgentTool` arayüzünü implemente edip `AgentToolRegistry` içine kaydedin. Tek dosyaya yüzlerce satır eklemek yerine modüler kalın.
- **Sıfır Hardcoded Metin:** Kullanıcıya görünen tüm arayüz metinlerini `values/strings.xml`, `values-en/strings.xml` ve `values-tr/strings.xml` dosyalarına eşit anahtarlarla ekleyin.
- **Güvenlik:** Riskli işlemleri (`AgentToolRegistry` içindeki `riskyTools`) onay kilidine tabi tutun; API anahtarlarını veya kişisel verileri asla loglara/repoya yazmayın.
- **Pull Request:** Değişikliği gerçek bir Android cihazda veya emülatörde test edip kısa bir açıklama ile PR açın.
