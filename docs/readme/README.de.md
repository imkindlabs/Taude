<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Chatten und Programmieren mit offener, unzensierter KI auf dem eigenen Rechner. Und auf dem Handy.</h3>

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
  <strong>Deutsch</strong> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.it.md">Italiano</a> ·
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

<img src="../images/demo.webp" width="100%" alt="Echte Aufnahme: Qwen3.5 4B auf einem Laptop mit 8-GB-Grafikkarte. Die 22 Sekunden, in denen die Seite entstand, laufen im Zeitraffer.">
<p align="center">Echte Aufnahme: Qwen3.5 4B auf einem Laptop mit 8-GB-Grafikkarte. Die 22 Sekunden, in denen die Seite entstand, laufen im Zeitraffer.</p>

**Taude** ist eine kostenlose Open-Source-App für KI-Modelle. Offene Modelle wie Qwen und Gemma laufen auf deiner eigenen Hardware, ohne Konto und ohne Server dazwischen. Oder du hinterlegst einen API-Schlüssel und nutzt ein beliebiges großes Modell. Chat und Code teilen sich eine App und ein laufendes Modell, und dein Handy ist mit dabei.

Am Anfang stand ein einfaches Problem: Ein großes unzensiertes Modell füllte fast den ganzen Arbeitsspeicher eines Laptops, und die Apps dafür wollten den Rest. Deshalb bleibt Taude selbst unter 1 GB, bringt die Funktionen mit, die du aus den großen KI-Apps kennst, und hat eine vollwertige App fürs Handy. Welches Modell läuft, entscheidest du. Taude fügt keinen eigenen Filter hinzu.

## Herunterladen

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Herunterladen-CC4B45?style=for-the-badge" alt="Herunterladen" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple- oder Intel-Chip<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Herunterladen-CC4B45?style=for-the-badge" alt="Herunterladen" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Ab Android 9<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Herunterladen-CC4B45?style=for-the-badge" alt="Herunterladen" height="32"></a><br><br></td>
</tr>
</table>

Öffne die Datei auf dem Computer und klicke auf **Los geht’s**. Taude lädt dann alles Nötige herunter, das dauert ein paar Minuten. Updates unterbrechen dich nie: Ein kleiner Punkt am Zahnrad zeigt eine neue Version an, und du installierst sie in den Einstellungen, wann du willst.

<details>
<summary><strong>Windows, macOS oder Android zeigt eine Warnung?</strong></summary>
<br>

Das ist normal. Zertifikate kosten jedes Jahr Geld und Taude ist kostenlos, deshalb kennt dein System die App noch nicht. Alles wird [öffentlich nachvollziehbar](../../.github/workflows/release.yml) aus dem Code auf dieser Seite gebaut.

- **Windows:** Klicke auf **Weitere Informationen** und dann auf **Trotzdem ausführen**.
- **Android:** Erlaube deinem Browser, Apps zu installieren. Falls dein Handy nur verifizierte Entwickler akzeptiert, hilft [die Anleitung](../GUIDE.md#android) (Englisch).
- **Mac:** Schließe den Hinweis. Öffne die **Systemeinstellungen**, gehe zu **Datenschutz & Sicherheit**, scrolle nach unten und klicke auf **Dennoch öffnen**. Oder installiere Taude mit dieser Zeile im Terminal:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude ist eine öffentliche Beta. Am meisten genutzt wurde bisher die Windows-Version, die Versionen für Mac und Android sind neuer. Bitte [melde dich](https://github.com/imkindlabs/Taude/issues/new/choose), wenn etwas nicht funktioniert.

## Warum Taude

- **Eine App zum Chatten und Programmieren.** Beide Seiten nutzen dasselbe laufende Modell. Beim Wechseln startet nichts neu.
- **Schlank.** Die App braucht 500 bis 600 MB Arbeitsspeicher. [Ein Test](../../scripts/ram_test.py) schlägt fehl, sobald es mehr als 1 GB wird. Dein Modell kommt dazu.
- **Auf einen Ordner beschränkt.** Unter Code laufen Befehle in einer Sandbox und können keine Dateien außerhalb des geöffneten Ordners ändern. Das ist von Anfang an eingeschaltet.
- **Echte Dateien.** Lass dir ein Word-Dokument, eine Tabelle, Folien, ein PDF, ein Diagramm oder eine Webseite erstellen. Das Ergebnis öffnet sich neben dem Chat.
- **Dein Handy gehört dazu.** Gib Befehle vom Sofa aus frei, sieh dir die Änderungen an oder nutze ein kleines Modell direkt auf dem Handy, auch offline. Unterwegs verbindet es sich über das Internet mit deinem Computer, Ende-zu-Ende-verschlüsselt.
- **Jedes Modell.** Lade eines in der App von Hugging Face herunter, verbinde llama.cpp, Ollama oder vLLM oder nutze einen Schlüssel von OpenAI, Anthropic, Google, Mistral, DeepSeek oder OpenRouter.
- **Bilder auf der eigenen Grafikkarte.** Erstellen, Teile ändern, über den Rand hinaus erweitern oder vergrößern.
- **Liest dir vor.** Eine natürliche Stimme, erzeugt auf deinem Gerät, liest Antworten vor, während sie noch geschrieben werden.

Dazu kommen GitHub, Websuche, ein Browser, ein Terminal und SSH zu deinem eigenen Server. Alles Weitere steht in [der Anleitung](../GUIDE.md) (Englisch).

## So sieht es aus

**Code.** Ein 4B-Modell auf einem Laptop findet einen Fehler, behebt ihn und führt die Tests erneut aus.

<img src="../images/code.webp" width="100%" alt="Code">

**Handy.** Gib einen Befehl frei, öffne die fertige Website und wähle den Computer, der die Arbeit macht.

<img src="../images/phone.webp" width="100%" alt="Android">

**Bilder.** Erstellt auf einer Laptop-Grafikkarte mit 8 GB, jeweils in etwa 10 Sekunden.

<img src="../images/images.webp" width="100%" alt="Images">

## Fragen

**Ist das wirklich kostenlos?** Ja. Modelle auf dem eigenen Rechner kosten nichts. Bei einem API-Schlüssel rechnet der jeweilige Anbieter mit dir ab, nicht wir.

**Was verlässt meinen Computer?** Mit einem eigenen Modell bleiben deine Nachrichten auf deinem Computer, außer du erlaubst die Websuche. Mit einem API-Schlüssel gehen sie an den jeweiligen Anbieter. Taude hat keinen Server und sammelt nichts. Die App fragt bei GitHub nach neuen Versionen und bei Hugging Face nach Modellen.

**Welches Modell soll ich nehmen?** Beim ersten Start werden drei vorgeschlagen, die zu deinem Computer passen. Beginne mit dem mittleren.

**Was braucht mein Computer?** 8 GB Arbeitsspeicher, besser 16, dazu 5 GB freien Speicherplatz plus deine Modelle. Kleine Modelle laufen ohne Grafikkarte. Mit einem API-Schlüssel reicht ein alter Laptop.

## Sponsoren

Taude ist kostenlos und hat keine Investoren. Sponsorengelder würden die Zertifikate bezahlen, mit denen die Warnungen oben verschwinden, dazu die App-Stores und Testgeräte.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Dein Logo</td>
<td width="240" align="center" height="90">Dein Logo</td>
<td width="240" align="center" height="90">Dein Logo</td>
<td width="240" align="center" height="90">Dein Logo</td>
</tr>
</table>

Möchtest du den Anfang machen? [Schreib uns](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Mitmachen

**Gefällt dir Taude? Dann gib dem Projekt einen Stern.** Das kostet nichts und hilft anderen, es zu finden.

[Melde einen Fehler oder teile eine Idee](https://github.com/imkindlabs/Taude/issues/new/choose), [verbessere eine Übersetzung](../../studio/frontend/src/i18n/locales) oder [baue die App selbst](../BUILD.md). Änderungen sind willkommen. Als Nächstes kommen stärkere Werkzeuge zum Programmieren und Linux.

## Lizenz und Danksagung

Taude ist Open Source unter der [GNU AGPL-3.0](../../COPYING). Wenn du eine geänderte Version weitergibst oder über ein Netzwerk anbietest, musst du auch deren Quellcode offenlegen. Einige Dateien stehen unter [Apache 2.0](../../LICENSE), das ist in jeder Datei vermerkt.

Taude baut auf [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta vom Unsloth-AI-Team auf, das Taude weder entwickelt noch betreut oder empfiehlt. Außerdem nutzt Taude [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) und [Supertonic](https://github.com/supertone-inc/supertonic). Die Lizenzen der Stimmen stehen in [der Anleitung](../GUIDE.md#licences-of-the-voices).

Diese Seite wurde aus dem Englischen übersetzt und noch nicht von Muttersprachlern geprüft. [Verbesserungen](https://github.com/imkindlabs/Taude/issues/new/choose) sind willkommen.
