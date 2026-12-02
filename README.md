<p align="center">
  <img src="media/logo.jpg" alt="PC Panel Logo" width="140" />
</p>

<h1 align="center">PC Panel</h1>

<p align="center">
  Eski veya yedek bir Android tableti (Android 4.2.2 / API 17+) bilgisayarınız için tam ekran donanım monitörü, Hi-Fi ses/medya kumandası ve tek dokunuşlu başlatıcıya dönüştüren açık kaynaklı kontrol paneli.
</p>

---

## Tanıtım Videosu & Ekran Görüntüleri

- **Tanıtım Videosu:** [PC_Panel_Tanitim.mp4](PC_Panel_Tanitim.mp4)

| Ana Ekran (Donanım & Hi-Fi Medya) | 2. Sayfa (Oyun & Uygulama Başlatıcı) |
| :---: | :---: |
| ![Ana Ekran](media/ekran_ana.png) | ![Uygulamalar](media/ekran_uygulamalar.png) |

---

## Özellikler
- **Sayfa 1 — Canlı Donanım & Hi-Fi Medya:**
  - CPU kullanımı, frekans ve sıcaklık (DeepCool Helper Service desteği), GPU kullanımı/sıcaklığı (`nvidia-smi`), RAM ve Disk doluluğu.
  - Windows ses çıkış cihazları arasında tek dokunuşla geçiş (`pycaw`), kaydırmalı ses seviyesi, sessize alma.
  - Oynatılan medya başlığı, kaynak uygulama (`CHROME`, `SPOTIFY`, `VLC` vb.), kanal/sanatçı adı, medya kapağı küçük resmi ve süre/ilerleme çubuğu.
  - Tek dokunuşla **PC / TV ekran çıkışı** değiştirme (`DisplaySwitch.exe`).
- **Sayfa 2 — Oyun & Uygulama Başlatıcı:**
  - `pc/apps.json` içindeki oyun ve uygulamalar için ikonlu 4 sütunlu büyük kartlar.
- **Sayfa 3 — Hızlı PC Kısayolları:**
  - Terminal, Dosyalar, VS Code, PC'yi Kapat, Tarayıcı, Spotify, Hesap Makinesi, Ayarlar, Ekran Alıntısı, Görev Yöneticisi, Sesi Kapat, Ekranı Kapat, Kilitle.
- **Otomatik Bağlantı & Güç Yönetimi:**
  - **Sıfır Ayarlı Wi-Fi Modu:** UDP keşif (`18766`) + yerel HTTP (`18765`) üzerinden IP girmeden PC'yi otomatik bulur.
  - **USB ADB Yedeği:** Wi-Fi kapalıysa USB kablosu üzerinden de sorunsuz çalışır.
  - **Otomatik Uyanma / Uyuma:** PC açıldığında tablet otomatik uyanır; PC kapandığında veya veri kesildiğinde ekranı otomatik kilitler.

---

## Kurulum

### 1. PC Tarafı (Windows 10/11)
1. Python 3.10+ kurun.
2. `pc/kurulum.bat` dosyasını çalıştırın (veya `pip install -r pc/requirements.txt`).
3. `pc/baslat.bat` ile başlatın. İlk çalıştırmada PC'deki kurulu uygulamalar otomatik taranarak 2. sayfa doldurulur; istediğiniz uygulama/oyunu eklemek veya silmek için **`pc/uygulama_ekle.bat`** arayüzünü açabilirsiniz (`pc/apps.json` otomatik güncellenir).
4. İlk Wi-Fi bağlantısında Windows Güvenlik Duvarı uyarısı çıkarsa **İzin Ver**'i seçin.

### 2. Android Tablet Tarafı (API 17+)
1. `android/` projesini Android Studio veya Gradle (`gradle assembleDebug`) ile derleyip APK'yı tablete kurun.
2. Otomatik ekran kapatma için tablette **Ayarlar > Güvenlik > Cihaz Yöneticileri** altından **PC Panel** yetkisini etkinleştirin.
3. Tableti PC ile aynı yerel ağa (Wi-Fi) bağlayın — IP girmenize gerek kalmadan PC'yi otomatik bulacaktır.
