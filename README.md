<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="docs/images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Chat and code with open and uncensored AI on your own computer. And on your phone.</h3>

<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="https://img.shields.io/github/v/release/imkindlabs/Taude?style=flat-square&color=CC4B45&label=release" alt="Release"></a>
  <img src="https://img.shields.io/badge/Windows%20%C2%B7%20Mac%20%C2%B7%20Android-2B2730?style=flat-square" alt="Windows, Mac, Android">
  <a href="COPYING"><img src="https://img.shields.io/badge/license-AGPL--3.0-2B2730?style=flat-square" alt="AGPL-3.0"></a>
</p>

<p align="center">
  <strong>English</strong> ·
  <a href="docs/readme/README.zh-CN.md">简体中文</a> ·
  <a href="docs/readme/README.zh-TW.md">繁體中文</a> ·
  <a href="docs/readme/README.ja.md">日本語</a> ·
  <a href="docs/readme/README.ko.md">한국어</a> ·
  <a href="docs/readme/README.de.md">Deutsch</a> ·
  <a href="docs/readme/README.es.md">Español</a> ·
  <a href="docs/readme/README.fr.md">Français</a> ·
  <a href="docs/readme/README.it.md">Italiano</a> ·
  <a href="docs/readme/README.pt-BR.md">Português (Brasil)</a> ·
  <a href="docs/readme/README.ru.md">Русский</a> ·
  <a href="docs/readme/README.uk.md">Українська</a> ·
  <a href="docs/readme/README.pl.md">Polski</a> ·
  <a href="docs/readme/README.tr.md">Türkçe</a> ·
  <a href="docs/readme/README.ar.md">العربية</a> ·
  <a href="docs/readme/README.hi.md">हिन्दी</a> ·
  <a href="docs/readme/README.id.md">Bahasa Indonesia</a> ·
  <a href="docs/readme/README.vi.md">Tiếng Việt</a>
</p>

<img src="docs/images/demo.webp" width="100%" alt="A real recording: Qwen3.5 4B on a laptop with an 8 GB graphics card. The 22 seconds it took to write the page are sped up.">
<p align="center">A real recording: Qwen3.5 4B on a laptop with an 8 GB graphics card. The 22 seconds it took to write the page are sped up.</p>

**Taude** is a free, open source app for AI models. It runs open models such as Qwen and Gemma on your own hardware, with no account and no server in between. Or add an API key and use any large model. Chat and Code share one app and one running model, and your phone joins in.

It began with a simple problem: a large uncensored model filled nearly all the memory of a laptop, and the apps to use it with wanted the rest. So Taude itself stays under 1 GB, brings the features you know from the big AI apps, and comes with a full app for your phone. Which model you run is up to you. Taude adds no filter of its own.

## Download

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Download-CC4B45?style=for-the-badge" alt="Download" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple or Intel chip<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Download-CC4B45?style=for-the-badge" alt="Download" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 or newer<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Download-CC4B45?style=for-the-badge" alt="Download" height="32"></a><br><br></td>
</tr>
</table>

On a computer, open the file and click **Get Started**. Taude then downloads what it needs, which takes a few minutes. Updates never interrupt you: a small dot on the gear shows that there is a new version, and you install it in the settings whenever you like.

<details>
<summary><strong>Windows, macOS or Android shows a warning?</strong></summary>
<br>

That is expected. Certificates cost money every year and Taude is free, so your system doesn't know it yet. Everything is built [in the open](.github/workflows/release.yml) from the code on this page.

- **Windows:** click **More info**, then **Run anyway**.
- **Android:** allow your browser to install apps when it asks. If your phone accepts verified developers only, [the guide](docs/GUIDE.md#android) says what to do.
- **Mac:** click **Done**. Then open **System Settings**, go to **Privacy & Security**, scroll down and click **Open Anyway**. Or install it with this line in the Terminal:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude is a public beta. It has been used most on Windows. The Mac and Android versions are newer. Please [tell us](https://github.com/imkindlabs/Taude/issues/new/choose) when something breaks.

## Why Taude

- **One app for chatting and coding.** Both sides use the same running model. Switching restarts nothing.
- **Light.** The app needs 500 to 600 MB of memory. [A test](scripts/ram_test.py) fails when it passes 1 GB. Your model comes on top.
- **Locked to one folder.** In Code, commands run in a sandbox that can't change files outside the folder you opened. It is on by default.
- **Real files.** Ask for a Word document, a spreadsheet, slides, a PDF, a chart or a web page, and it opens beside the chat.
- **Your phone is part of it.** Approve a command from the sofa, check the changes, or run a small model on the phone itself, offline. Away from home, it connects to your computer over the internet, end-to-end encrypted.
- **Any model.** Download one from Hugging Face inside the app, connect llama.cpp, Ollama or vLLM, or use a key from OpenAI, Anthropic, Google, Mistral, DeepSeek or OpenRouter.
- **Images on your own graphics card.** Create them, change a part, extend the edges or make them larger.
- **Reads to you.** A natural voice made on your device reads responses aloud while they are still being written.

There is more: GitHub, web search, a browser, a terminal, SSH to your own server. [The guide](docs/GUIDE.md) has all of it.

## What it looks like

**Code.** A 4B model on a laptop finds a bug, fixes it and runs the tests again.

<img src="docs/images/code.webp" width="100%" alt="Code">

**Phone.** Approve a command, open the website it built, and pick the computer that does the work.

<img src="docs/images/phone.webp" width="100%" alt="Android">

**Images.** Made on a laptop graphics card with 8 GB, in about 10 seconds each.

<img src="docs/images/images.webp" width="100%" alt="Images">

## Questions

**Is it really free?** Yes. Models on your own computer cost nothing. With an API key, the company behind the key charges you, not us.

**What leaves my computer?** With your own model your messages stay on your computer, unless you let it search the web. With an API key they go to the company behind the key. Taude has no server and collects nothing. It asks GitHub for new versions and Hugging Face for models.

**Which model should I take?** The first start suggests three that fit your computer. Begin with the middle one.

**What does my computer need?** 8 GB of memory, better 16, and 5 GB of free space plus your models. Small models run without a graphics card. With an API key, an old laptop is enough.

## Sponsors

Taude is free and has no investors. Sponsoring it would pay for the certificates that end the warnings above, for the app stores, and for computers to test on.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Your logo</td>
<td width="240" align="center" height="90">Your logo</td>
<td width="240" align="center" height="90">Your logo</td>
<td width="240" align="center" height="90">Your logo</td>
</tr>
</table>

Would you like to be the first? [Write to us](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Take part

**Do you like Taude? Give it a star.** It costs nothing and helps others find it.

[Report a bug or share an idea](https://github.com/imkindlabs/Taude/issues/new/choose), [correct a translation](studio/frontend/src/i18n/locales), or [build it yourself](docs/BUILD.md). Changes are welcome. Next up: stronger coding tools and Linux.

## Licence and credits

Taude is open source under the [GNU AGPL-3.0](COPYING). If you share a changed version or offer it over a network, you have to share its source code too. Some files are under [Apache 2.0](LICENSE). Each file says which.

It is built on [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta by the Unsloth AI team, who don't make, support or endorse Taude. It also relies on [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) and [Supertonic](https://github.com/supertone-inc/supertonic). [The guide](docs/GUIDE.md#licences-of-the-voices) lists the licences of the voices.
