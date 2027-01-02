<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Chatta e programma con l’IA aperta e senza censure sul tuo computer. E sul tuo telefono.</h3>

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
  <strong>Italiano</strong> ·
  <a href="README.pt-BR.md">Português (Brasil)</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.uk.md">Українська</a> ·
  <a href="README.pl.md">Polski</a> ·
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Registrazione reale: Qwen3.5 4B su un portatile con una scheda grafica da 8 GB. I 22 secondi serviti a scrivere la pagina sono velocizzati.">
<p align="center">Registrazione reale: Qwen3.5 4B su un portatile con una scheda grafica da 8 GB. I 22 secondi serviti a scrivere la pagina sono velocizzati.</p>

**Taude** è un’app gratuita e open source per i modelli di IA. Esegue modelli aperti come Qwen e Gemma sul tuo hardware, senza account e senza server di mezzo. Oppure aggiungi una chiave API e usa qualsiasi modello di grandi dimensioni. Chat e Codice condividono un’unica app e un unico modello in esecuzione, e anche il telefono ne fa parte.

Tutto è nato da un problema semplice: un grande modello senza censure occupava quasi tutta la memoria di un portatile, e le app per usarlo volevano il resto. Per questo Taude resta sotto 1 GB, offre le funzioni che conosci dalle grandi app di IA e ha un’app completa per il telefono. Quale modello usare lo decidi tu. Taude non aggiunge alcun filtro.

## Scarica

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Scarica-CC4B45?style=for-the-badge" alt="Scarica" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Chip Apple o Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Scarica-CC4B45?style=for-the-badge" alt="Scarica" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 o successivo<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Scarica-CC4B45?style=for-the-badge" alt="Scarica" height="32"></a><br><br></td>
</tr>
</table>

Sul computer, apri il file e fai clic su **Inizia**. Taude scarica ciò che gli serve: ci vogliono alcuni minuti. Gli aggiornamenti non ti interrompono mai: un puntino sull’ingranaggio indica che c’è una nuova versione, e la installi nelle impostazioni quando vuoi.

<details>
<summary><strong>Windows, macOS o Android mostra un avviso?</strong></summary>
<br>

È normale. I certificati costano ogni anno e Taude è gratuito, quindi il sistema non lo conosce ancora. Tutto viene compilato [pubblicamente](../../.github/workflows/release.yml) dal codice di questa pagina.

- **Windows:** fai clic su **Ulteriori informazioni**, poi su **Esegui comunque**.
- **Android:** consenti al browser di installare app. Se il telefono accetta solo sviluppatori verificati, [la guida](../GUIDE.md#android) (in inglese) spiega cosa fare.
- **Mac:** chiudi l’avviso. Apri **Impostazioni di Sistema**, vai su **Privacy e sicurezza**, scorri verso il basso e fai clic su **Apri comunque**. Oppure installalo con questa riga nel Terminale:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude è una beta pubblica. La versione per Windows è la più usata finora; quelle per Mac e Android sono più recenti. [Faccelo sapere](https://github.com/imkindlabs/Taude/issues/new/choose) se qualcosa non funziona.

## Perché Taude

- **Un’unica app per chattare e programmare.** Entrambe le parti usano lo stesso modello in esecuzione. Passando dall’una all’altra non si riavvia nulla.
- **Leggera.** L’app usa da 500 a 600 MB di memoria. [Un test](../../scripts/ram_test.py) fallisce se supera 1 GB. Il modello si aggiunge a parte.
- **Limitata a una cartella.** In Codice i comandi vengono eseguiti in una sandbox che non può modificare file fuori dalla cartella aperta. È attiva fin dall’inizio.
- **File veri.** Chiedi un documento Word, un foglio di calcolo, diapositive, un PDF, un grafico o una pagina web e si apre accanto alla chat.
- **Il telefono ne fa parte.** Approva un comando dal divano, controlla le modifiche o esegui un piccolo modello sul telefono stesso, offline. Fuori casa si collega al tuo computer via internet, con crittografia end-to-end.
- **Qualsiasi modello.** Scaricane uno da Hugging Face nell’app, collega llama.cpp, Ollama o vLLM, oppure usa una chiave di OpenAI, Anthropic, Google, Mistral, DeepSeek o OpenRouter.
- **Immagini con la tua scheda grafica.** Creale, cambiane una parte, estendi i bordi o ingrandiscile.
- **Legge per te.** Una voce naturale, generata sul tuo dispositivo, legge le risposte mentre vengono ancora scritte.

E c’è altro: GitHub, ricerca web, un browser, un terminale e SSH verso il tuo server. Trovi tutto nella [guida](../GUIDE.md) (in inglese).

## Come appare

**Codice.** Un modello 4B su un portatile trova un bug, lo corregge ed esegue di nuovo i test.

<img src="../images/code.webp" width="100%" alt="Code">

**Telefono.** Approva un comando, apri il sito creato e scegli il computer che fa il lavoro.

<img src="../images/phone.webp" width="100%" alt="Android">

**Immagini.** Create con la scheda grafica da 8 GB di un portatile, in circa 10 secondi ciascuna.

<img src="../images/images.webp" width="100%" alt="Images">

## Domande

**È davvero gratis?** Sì. I modelli sul tuo computer non costano nulla. Con una chiave API paghi l’azienda che la fornisce, non noi.

**Che cosa esce dal mio computer?** Con un tuo modello i messaggi restano sul tuo computer, a meno che tu non gli permetta di cercare sul web. Con una chiave API vanno all’azienda che la fornisce. Taude non ha server e non raccoglie nulla. Chiede a GitHub le nuove versioni e a Hugging Face i modelli.

**Quale modello scelgo?** Al primo avvio ne vengono suggeriti tre adatti al tuo computer. Inizia da quello in mezzo.

**Di cosa ha bisogno il mio computer?** 8 GB di memoria, meglio 16, e 5 GB di spazio libero oltre ai modelli. I modelli piccoli funzionano senza scheda grafica. Con una chiave API basta un vecchio portatile.

## Sponsor

Taude è gratuito e non ha investitori. Le sponsorizzazioni pagherebbero i certificati che eliminano gli avvisi qui sopra, gli app store e i dispositivi per i test.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Il tuo logo</td>
<td width="240" align="center" height="90">Il tuo logo</td>
<td width="240" align="center" height="90">Il tuo logo</td>
<td width="240" align="center" height="90">Il tuo logo</td>
</tr>
</table>

Vuoi essere il primo? [Scrivici](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Partecipa

**Ti piace Taude? Metti una stella.** Non costa nulla e aiuta altri a trovarlo.

[Segnala un bug o condividi un’idea](https://github.com/imkindlabs/Taude/issues/new/choose), [correggi una traduzione](../../studio/frontend/src/i18n/locales) o [compilalo da te](../BUILD.md). Le modifiche sono benvenute. In arrivo: strumenti di programmazione più potenti e Linux.

## Licenza e riconoscimenti

Taude è open source con licenza [GNU AGPL-3.0](../../COPYING). Se condividi una versione modificata o la offri tramite una rete, devi condividerne anche il codice sorgente. Alcuni file sono sotto [Apache 2.0](../../LICENSE): è indicato in ciascuno.

È basato su [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta del team Unsloth AI, che non sviluppa, non supporta e non promuove Taude. Usa anche [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) e [Supertonic](https://github.com/supertone-inc/supertonic). [La guida](../GUIDE.md#licences-of-the-voices) elenca le licenze delle voci.

Questa pagina è tradotta dall’inglese e non è ancora stata rivista da una persona madrelingua. [Le correzioni](https://github.com/imkindlabs/Taude/issues/new/choose) sono benvenute.
