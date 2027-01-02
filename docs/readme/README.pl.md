<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Czatuj i programuj z otwartą AI bez cenzury na własnym komputerze. I na telefonie.</h3>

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
  <strong>Polski</strong> ·
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Prawdziwe nagranie: Qwen3.5 4B na laptopie z kartą graficzną 8 GB. 22 sekund, w których powstawała strona, jest przyspieszone.">
<p align="center">Prawdziwe nagranie: Qwen3.5 4B na laptopie z kartą graficzną 8 GB. 22 sekund, w których powstawała strona, jest przyspieszone.</p>

**Taude** to darmowa aplikacja open source do modeli AI. Uruchamia otwarte modele, takie jak Qwen i Gemma, na Twoim własnym sprzęcie, bez konta i bez serwera pośrodku. Możesz też dodać klucz API i korzystać z dowolnego dużego modelu. Czat i Kod to jedna aplikacja i jeden działający model, a telefon też bierze w tym udział.

Zaczęło się od prostego problemu: duży model bez cenzury zajmował prawie całą pamięć laptopa, a aplikacje do jego obsługi chciały resztę. Dlatego sam Taude zajmuje mniej niż 1 GB, ma funkcje znane z dużych aplikacji AI i pełną aplikację na telefon. To Ty decydujesz, którego modelu używasz. Taude nie dodaje żadnego własnego filtra.

## Pobierz

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Pobierz-CC4B45?style=for-the-badge" alt="Pobierz" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Procesor Apple lub Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Pobierz-CC4B45?style=for-the-badge" alt="Pobierz" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 lub nowszy<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Pobierz-CC4B45?style=for-the-badge" alt="Pobierz" height="32"></a><br><br></td>
</tr>
</table>

Na komputerze otwórz plik i kliknij **Rozpocznij**. Taude pobierze wszystko, czego potrzebuje, co zajmie kilka minut. Aktualizacje nigdy Ci nie przeszkadzają: mała kropka przy kole zębatym oznacza nową wersję, a zainstalujesz ją w ustawieniach, kiedy zechcesz.

<details>
<summary><strong>Windows, macOS lub Android pokazuje ostrzeżenie?</strong></summary>
<br>

To normalne. Certyfikaty co roku kosztują, a Taude jest darmowa, więc system jeszcze jej nie zna. Wszystko jest budowane [jawnie](../../.github/workflows/release.yml) z kodu na tej stronie.

- **Windows:** kliknij **Więcej informacji**, a potem **Uruchom mimo to**.
- **Android:** zezwól przeglądarce na instalowanie aplikacji. Jeśli telefon akceptuje tylko zweryfikowanych deweloperów, [przewodnik](../GUIDE.md#android) (po angielsku) wyjaśnia, co zrobić.
- **Mac:** zamknij ostrzeżenie. Otwórz **Ustawienia systemowe**, przejdź do **Prywatność i ochrona**, przewiń w dół i kliknij **Otwórz mimo to**. Możesz też zainstalować aplikację tym wierszem w Terminalu:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude to publiczna beta. Najczęściej używano dotąd wersji na Windows, a wersje na Maca i Androida są nowsze. [Daj nam znać](https://github.com/imkindlabs/Taude/issues/new/choose), jeśli coś nie działa.

## Dlaczego Taude

- **Jedna aplikacja do czatu i programowania.** Obie części korzystają z tego samego działającego modelu. Przełączanie niczego nie uruchamia ponownie.
- **Lekka.** Aplikacja potrzebuje od 500 do 600 MB pamięci. [Test](../../scripts/ram_test.py) kończy się błędem, gdy przekroczy 1 GB. Pamięć na model liczy się osobno.
- **Ograniczona do jednego folderu.** W trybie Kod polecenia działają w piaskownicy i nie mogą zmieniać plików poza otwartym folderem. Jest to włączone domyślnie.
- **Prawdziwe pliki.** Poproś o dokument Worda, arkusz, slajdy, PDF, wykres lub stronę internetową, a wynik otworzy się obok czatu.
- **Telefon jest jej częścią.** Zatwierdź polecenie z kanapy, sprawdź zmiany albo uruchom mały model na samym telefonie, offline. Poza domem łączy się z Twoim komputerem przez internet, z szyfrowaniem end-to-end.
- **Dowolny model.** Pobierz go z Hugging Face w aplikacji, połącz llama.cpp, Ollama lub vLLM albo użyj klucza OpenAI, Anthropic, Google, Mistral, DeepSeek lub OpenRouter.
- **Obrazy na własnej karcie graficznej.** Twórz je, zmieniaj fragmenty, rozszerzaj krawędzie lub powiększaj.
- **Czyta na głos.** Naturalny głos, tworzony na Twoim urządzeniu, czyta odpowiedzi, gdy są jeszcze pisane.

To nie wszystko: GitHub, wyszukiwanie w sieci, przeglądarka, terminal i SSH do własnego serwera. Całość opisuje [przewodnik](../GUIDE.md) (po angielsku).

## Jak to wygląda

**Kod.** Model 4B na laptopie znajduje błąd, poprawia go i ponownie uruchamia testy.

<img src="../images/code.webp" width="100%" alt="Code">

**Telefon.** Zatwierdź polecenie, otwórz gotową stronę i wybierz komputer, który wykonuje pracę.

<img src="../images/phone.webp" width="100%" alt="Android">

**Obrazy.** Powstały na karcie graficznej laptopa z 8 GB, każdy w około 10 sekund.

<img src="../images/images.webp" width="100%" alt="Images">

## Pytania

**Czy to naprawdę darmowe?** Tak. Modele na własnym komputerze nic nie kosztują. Przy kluczu API opłaty pobiera firma, która go udostępnia, nie my.

**Co opuszcza mój komputer?** Z własnym modelem wiadomości zostają na Twoim komputerze, chyba że pozwolisz na wyszukiwanie w sieci. Z kluczem API trafiają do firmy, która go udostępnia. Taude nie ma serwera i niczego nie zbiera. Pyta GitHub o nowe wersje, a Hugging Face o modele.

**Który model wybrać?** Przy pierwszym uruchomieniu zobaczysz trzy propozycje dopasowane do komputera. Zacznij od środkowej.

**Czego potrzebuje mój komputer?** 8 GB pamięci, lepiej 16, oraz 5 GB wolnego miejsca i miejsce na modele. Małe modele działają bez karty graficznej. Z kluczem API wystarczy stary laptop.

## Sponsorzy

Taude jest darmowa i nie ma inwestorów. Wsparcie sponsorów opłaciłoby certyfikaty, które usuną powyższe ostrzeżenia, sklepy z aplikacjami i urządzenia do testów.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Twoje logo</td>
<td width="240" align="center" height="90">Twoje logo</td>
<td width="240" align="center" height="90">Twoje logo</td>
<td width="240" align="center" height="90">Twoje logo</td>
</tr>
</table>

Chcesz być pierwszym sponsorem? [Napisz do nas](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Dołącz

**Podoba Ci się Taude? Daj jej gwiazdkę.** Nic to nie kosztuje, a pomaga innym ją znaleźć.

[Zgłoś błąd lub podziel się pomysłem](https://github.com/imkindlabs/Taude/issues/new/choose), [popraw tłumaczenie](../../studio/frontend/src/i18n/locales) albo [zbuduj aplikację samodzielnie](../BUILD.md). Zmiany są mile widziane. W planach: mocniejsze narzędzia do programowania i Linux.

## Licencja i podziękowania

Taude jest oprogramowaniem open source na licencji [GNU AGPL-3.0](../../COPYING). Jeśli udostępniasz zmienioną wersję lub oferujesz ją przez sieć, musisz udostępnić także jej kod źródłowy. Niektóre pliki są na licencji [Apache 2.0](../../LICENSE), co zaznaczono w każdym z nich.

Aplikacja powstała na bazie [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta zespołu Unsloth AI, który nie tworzy, nie wspiera ani nie poleca Taude. Korzysta też z [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) i [Supertonic](https://github.com/supertone-inc/supertonic). Licencje głosów wymienia [przewodnik](../GUIDE.md#licences-of-the-voices).

Ta strona została przetłumaczona z angielskiego i nie sprawdziła jej jeszcze osoba, dla której polski jest językiem ojczystym. [Poprawki](https://github.com/imkindlabs/Taude/issues/new/choose) są mile widziane.
