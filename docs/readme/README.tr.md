<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Kendi bilgisayarında açık ve sansürsüz yapay zekâyla sohbet et ve kod yaz. Telefonunda da.</h3>

<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="https://img.shields.io/github/v/release/imkindlabs/Taude?style=flat-square&color=CC4B45&label=release" alt="Release"></a>
  <img src="https://img.shields.io/badge/Windows%20%C2%B7%20Mac%20%C2%B7%20Android-2B2730?style=flat-square" alt="Windows, Mac, Android">
  <a href="../../COPYING"><img src="https://img.shields.io/badge/license-AGPL--3.0-2B2730?style=flat-square" alt="AGPL-3.0"></a>
</p>

<p align="center">
  <a href="../../README.md">English</a> ·
  <a href="README.zh-CN.md">简体中文</a> ·
  <a href="README.zh-TW.md">繁體中文</a> ·
  <a href="README.ja.md">日本語</a> ·
  <a href="README.ko.md">한국어</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.it.md">Italiano</a> ·
  <a href="README.pt-BR.md">Português (Brasil)</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.uk.md">Українська</a> ·
  <a href="README.pl.md">Polski</a> ·
  <strong>Türkçe</strong> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Gerçek kayıt: 8 GB ekran kartlı bir dizüstü bilgisayarda Qwen3.5 4B. Sayfanın yazıldığı 22 saniye hızlandırıldı.">
<p align="center">Gerçek kayıt: 8 GB ekran kartlı bir dizüstü bilgisayarda Qwen3.5 4B. Sayfanın yazıldığı 22 saniye hızlandırıldı.</p>

**Taude**, yapay zekâ modelleri için ücretsiz ve açık kaynaklı bir uygulamadır. Qwen ve Gemma gibi açık modelleri kendi donanımında, hesap açmadan ve araya sunucu girmeden çalıştırır. Dilersen bir API anahtarı ekleyip istediğin büyük modeli de kullanabilirsin. Sohbet ve Kod aynı uygulamayı ve çalışan aynı modeli paylaşır; telefonun da buna katılır.

Her şey basit bir sorunla başladı: Büyük, sansürsüz bir model dizüstü bilgisayarın belleğinin neredeyse tamamını dolduruyordu, onu kullanmaya yarayan uygulamalar da kalanını istiyordu. Bu yüzden Taude'nin kendisi 1 GB'ın altında kalır, büyük yapay zekâ uygulamalarından bildiğin özellikleri sunar ve telefonun için tam bir uygulamayla gelir. Hangi modeli çalıştıracağına sen karar verirsin. Taude kendi filtresini eklemez.

## İndir

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%C4%B0ndir-CC4B45?style=for-the-badge" alt="İndir" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple veya Intel çip<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%C4%B0ndir-CC4B45?style=for-the-badge" alt="İndir" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 veya üstü<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%C4%B0ndir-CC4B45?style=for-the-badge" alt="İndir" height="32"></a><br><br></td>
</tr>
</table>

Bilgisayarda dosyayı aç ve **Başlayın** düğmesine tıkla. Taude gerekenleri indirir, bu birkaç dakika sürer. Güncellemeler seni hiç bölmez: dişli simgesindeki küçük nokta yeni bir sürüm olduğunu gösterir, onu ayarlardan istediğin zaman yüklersin.

<details>
<summary><strong>Windows, macOS veya Android uyarı mı gösteriyor?</strong></summary>
<br>

Bu beklenen bir durum. Sertifikalar her yıl para ister, Taude ise ücretsizdir; bu yüzden sistemin onu henüz tanımıyor. Her şey bu sayfadaki koddan [herkese açık biçimde](../../.github/workflows/release.yml) derlenir.

- **Windows:** Önce **Ek bilgi**, sonra **Yine de çalıştır** seçeneğine tıkla.
- **Android:** Tarayıcının uygulama yüklemesine izin ver. Telefonun yalnızca doğrulanmış geliştiricileri kabul ediyorsa [kılavuz](../GUIDE.md#android) (İngilizce) ne yapacağını anlatır.
- **Mac:** Uyarıyı kapat. **Sistem Ayarları** içinde **Gizlilik ve Güvenlik** bölümüne gir, aşağı kaydır ve **Yine de Aç** düğmesine tıkla. Ya da Terminal’de şu satırla kur:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude herkese açık bir beta sürümüdür. Şimdiye kadar en çok Windows sürümü kullanıldı; Mac ve Android sürümleri daha yeni. Bir şey çalışmazsa lütfen [bize bildir](https://github.com/imkindlabs/Taude/issues/new/choose).

## Neden Taude

- **Sohbet ve kod için tek uygulama.** İki taraf da çalışan aynı modeli kullanır. Geçiş yaparken hiçbir şey yeniden başlamaz.
- **Hafif.** Uygulama 500–600 MB bellek kullanır. 1 GB’ı aşarsa [bir test](../../scripts/ram_test.py) başarısız olur. Modelin belleği buna dahil değildir.
- **Tek klasörle sınırlı.** Kod bölümünde komutlar, açtığın klasörün dışındaki dosyaları değiştiremeyen bir korumalı alanda çalışır. Varsayılan olarak açıktır.
- **Gerçek dosyalar.** Word belgesi, tablo, sunum, PDF, grafik veya web sayfası iste; sonuç sohbetin yanında açılır.
- **Telefonun da işin içinde.** Kanepeden bir komutu onayla, değişikliklere bak ya da küçük bir modeli doğrudan telefonda, çevrimdışı çalıştır. Ev dışındayken bilgisayarına internet üzerinden, uçtan uca şifreli olarak bağlanır.
- **Dilediğin model.** Uygulamanın içinden Hugging Face’ten indir, llama.cpp, Ollama veya vLLM bağla ya da OpenAI, Anthropic, Google, Mistral, DeepSeek veya OpenRouter anahtarı kullan.
- **Kendi ekran kartında görseller.** Oluştur, bir bölümünü değiştir, kenarlarını genişlet ya da büyüt.
- **Sana okur.** Cihazında üretilen doğal bir ses, yanıtları daha yazılırken sesli okur.

Dahası da var: GitHub, web araması, tarayıcı, terminal ve kendi sunucuna SSH. Hepsi [kılavuzda](../GUIDE.md) (İngilizce).

## Görünüm

**Kod.** Dizüstü bilgisayardaki 4B model bir hatayı bulur, düzeltir ve testleri yeniden çalıştırır.

<img src="../images/code.webp" width="100%" alt="Code">

**Telefon.** Bir komutu onayla, hazırlanan siteyi aç ve işi yapacak bilgisayarı seç.

<img src="../images/phone.webp" width="100%" alt="Android">

**Görseller.** 8 GB’lık dizüstü ekran kartında, her biri yaklaşık 10 saniyede oluşturuldu.

<img src="../images/images.webp" width="100%" alt="Images">

## Sorular

**Gerçekten ücretsiz mi?** Evet. Kendi bilgisayarındaki modeller için ücret ödemezsin. API anahtarı kullanırsan ücreti biz değil, anahtarı veren şirket alır.

**Bilgisayarımdan ne çıkıyor?** Kendi modelinle, web’de aramasına izin vermedikçe mesajların bilgisayarında kalır. API anahtarıyla mesajlar anahtarı veren şirkete gider. Taude’nin sunucusu yoktur ve hiçbir şey toplamaz. Yeni sürümleri GitHub’a, modelleri Hugging Face’e sorar.

**Hangi modeli seçmeliyim?** İlk açılışta bilgisayarına uygun üç model önerilir. Ortadakiyle başla.

**Bilgisayarımda ne olmalı?** 8 GB bellek, tercihen 16 GB, ve modellerinin dışında 5 GB boş alan. Küçük modeller ekran kartı olmadan çalışır. API anahtarıyla eski bir dizüstü bilgisayar yeter.

## Sponsorlar

Taude ücretsizdir ve yatırımcısı yoktur. Sponsorluk, yukarıdaki uyarıları kaldıracak sertifikaları, uygulama mağazalarını ve test cihazlarını karşılar.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Logonuz</td>
<td width="240" align="center" height="90">Logonuz</td>
<td width="240" align="center" height="90">Logonuz</td>
<td width="240" align="center" height="90">Logonuz</td>
</tr>
</table>

İlk sponsor olmak ister misin? [Bize yaz](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Katıl

**Taude’yi sevdin mi? Bir yıldız ver.** Ücretsizdir ve başkalarının onu bulmasına yardımcı olur.

[Hata bildir veya fikrini paylaş](https://github.com/imkindlabs/Taude/issues/new/choose), [bir çeviriyi düzelt](../../studio/frontend/src/i18n/locales) ya da [kendin derle](../BUILD.md). Değişikliklere açığız. Sırada daha güçlü kod araçları ve Linux var.

## Lisans ve teşekkür

Taude, [GNU AGPL-3.0](../../COPYING) lisanslı açık kaynaklı bir yazılımdır. Değiştirilmiş bir sürümü paylaşır veya ağ üzerinden sunarsan onun kaynak kodunu da paylaşman gerekir. Bazı dosyalar [Apache 2.0](../../LICENSE) lisanslıdır; bu her dosyada belirtilir.

Unsloth AI ekibinin [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta sürümü üzerine kuruludur. Bu ekip Taude’yi geliştirmez, desteklemez veya önermez. Ayrıca [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) ve [Supertonic](https://github.com/supertone-inc/supertonic) kullanır. Seslerin lisansları [kılavuzda](../GUIDE.md#licences-of-the-voices) yer alır.

Bu sayfa İngilizceden çevrildi ve henüz ana dili Türkçe olan biri tarafından gözden geçirilmedi. [Düzeltmeler](https://github.com/imkindlabs/Taude/issues/new/choose) memnuniyetle karşılanır.
