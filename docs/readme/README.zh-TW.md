<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">在自己的電腦上用開放、無審查的 AI 聊天、寫程式，手機也可以。</h3>

<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="https://img.shields.io/github/v/release/imkindlabs/Taude?style=flat-square&color=CC4B45&label=release" alt="Release"></a>
  <img src="https://img.shields.io/badge/Windows%20%C2%B7%20Mac%20%C2%B7%20Android-2B2730?style=flat-square" alt="Windows, Mac, Android">
  <a href="../../COPYING"><img src="https://img.shields.io/badge/license-AGPL--3.0-2B2730?style=flat-square" alt="AGPL-3.0"></a>
</p>

<p align="center">
  <a href="../../README.md">English</a> ·
  <a href="README.zh-CN.md">简体中文</a> ·
  <strong>繁體中文</strong> ·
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
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="真實錄影：Qwen3.5 4B 在一台 8 GB 顯示記憶體的筆電上執行。產生網頁花了 22 秒，這一段已加速。">
<p align="center">真實錄影：Qwen3.5 4B 在一台 8 GB 顯示記憶體的筆電上執行。產生網頁花了 22 秒，這一段已加速。</p>

**Taude** 是一款免費的開源 AI 應用程式。它在你自己的硬體上執行 Qwen、Gemma 等開放模型，不需要帳號，中間也沒有伺服器。你也可以填入 API 金鑰，使用任何大型模型。聊天和程式碼在同一個應用程式裡，共用一個執行中的模型，手機也能一起用。

起因很簡單：一個大型無審查模型幾乎占滿了筆記型電腦的記憶體，而用來執行它的應用程式還想要剩下的那一點。所以 Taude 本身的記憶體用量不到 1 GB，具備你在各大 AI 應用程式裡熟悉的功能，還有一款完整的手機應用程式。執行哪個模型由你決定，Taude 不會額外加上任何過濾。

## 下載

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BC%89-CC4B45?style=for-the-badge" alt="下載" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple 晶片或 Intel 晶片<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BC%89-CC4B45?style=for-the-badge" alt="下載" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 或更新版本<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BC%89-CC4B45?style=for-the-badge" alt="下載" height="32"></a><br><br></td>
</tr>
</table>

在電腦上開啟檔案，按一下**開始使用**。Taude 會下載所需的元件，需要幾分鐘。更新不會打擾你：有新版本時，齒輪圖示上會出現一個小圓點，你可以隨時在設定中安裝。

<details>
<summary><strong>Windows、macOS 或 Android 出現警告？</strong></summary>
<br>

這是正常的。簽署憑證每年都要花錢，而 Taude 是免費的，所以系統還不認識它。所有安裝檔都由本頁的程式碼[公開建置](../../.github/workflows/release.yml)。

- **Windows：** 按一下**其他資訊**，再按**仍要執行**。
- **Android：** 瀏覽器詢問時，允許它安裝應用程式。如果你的手機只接受已驗證的開發者，請看[指南](../GUIDE.md#android)（英文）。
- **Mac：** 先關閉提示，打開**系統設定**，進入**隱私權與安全性**，向下捲動，然後按一下允許打開 Taude 的按鈕（Open Anyway）。也可以在終端機用這一行指令安裝：

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude 目前是公開測試版。Windows 版用得最多，Mac 版和 Android 版較新。遇到問題請[告訴我們](https://github.com/imkindlabs/Taude/issues/new/choose)。

## 為什麼選擇 Taude

- **聊天和寫程式，一個應用程式就夠。** 兩邊使用同一個執行中的模型，切換時不會重新啟動任何東西。
- **輕巧。** 應用程式本身占用 500 到 600 MB 記憶體。一旦超過 1 GB，[測試](../../scripts/ram_test.py)就會失敗。模型占用的記憶體另計。
- **只在一個資料夾裡工作。** 在程式碼模式中，指令在沙箱裡執行，無法更改你開啟的資料夾以外的檔案。預設開啟。
- **產生真正的檔案。** 請它製作 Word 文件、試算表、簡報、PDF、圖表或網頁，成品會直接在聊天旁邊開啟。
- **手機也是它的一部分。** 坐在沙發上核准指令、查看變更，或直接在手機上離線執行小模型。外出時，手機會透過網際網路連接你的電腦，全程端對端加密。
- **任何模型都行。** 在應用程式裡從 Hugging Face 下載，連接 llama.cpp、Ollama 或 vLLM，或使用 OpenAI、Anthropic、Google、Mistral、DeepSeek、OpenRouter 的金鑰。
- **用自己的顯示卡產生圖片。** 可以產生、局部修改、延伸邊緣，也可以放大。
- **讀給你聽。** 自然的語音直接在你的裝置上產生，回覆還沒寫完就開始朗讀。

還有更多：GitHub、網頁搜尋、瀏覽器、終端機、透過 SSH 連到自己的伺服器。詳見[指南](../GUIDE.md)（英文）。

## 畫面預覽

**程式碼。** 筆電上的 4B 模型找到一個錯誤，修正它，然後重新執行測試。

<img src="../images/code.webp" width="100%" alt="Code">

**手機。** 核准指令，開啟它做好的網站，選擇由哪台電腦來執行。

<img src="../images/phone.webp" width="100%" alt="Android">

**圖片。** 在 8 GB 顯示記憶體的筆電上產生，每張約 10 秒。

<img src="../images/images.webp" width="100%" alt="Images">

## 常見問題

**真的免費嗎？** 是的。在自己的電腦上執行模型不花錢。使用 API 金鑰時，由提供金鑰的公司收費，而不是我們。

**哪些資料會離開我的電腦？** 使用自己的模型時，訊息留在你的電腦上，除非你允許它搜尋網頁。使用 API 金鑰時，訊息會傳送給提供金鑰的公司。Taude 沒有伺服器，也不收集任何資料。它只向 GitHub 查詢新版本，向 Hugging Face 查詢模型。

**該選哪個模型？** 首次啟動時，它會推薦三個適合你電腦的模型。先試中間那個。

**電腦需要什麼規格？** 至少 8 GB 記憶體，最好 16 GB，另需 5 GB 可用空間和存放模型的空間。小模型沒有顯示卡也能執行。使用 API 金鑰時，舊筆電就夠了。

## 贊助

Taude 是免費的，背後沒有投資人。贊助將用於購買憑證（讓上面的警告消失）、上架應用程式商店，以及購買測試裝置。

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">你的標誌</td>
<td width="240" align="center" height="90">你的標誌</td>
<td width="240" align="center" height="90">你的標誌</td>
<td width="240" align="center" height="90">你的標誌</td>
</tr>
</table>

想成為第一位贊助者嗎？[聯絡我們](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20)。

## 一起參與

**喜歡 Taude？給它一顆星吧。** 不花一毛錢，還能讓更多人發現它。

你可以[回報問題或提出想法](https://github.com/imkindlabs/Taude/issues/new/choose)、[修正翻譯](../../studio/frontend/src/i18n/locales)，或者[自己建置](../BUILD.md)。歡迎提交變更。接下來的計畫：更強的程式設計工具和 Linux 版。

## 授權與致謝

Taude 以 [GNU AGPL-3.0](../../COPYING) 開源。如果你分享修改後的版本，或透過網路提供它，也必須公開對應的原始碼。部分檔案採用 [Apache 2.0](../../LICENSE)，每個檔案裡都有註明。

Taude 以 Unsloth AI 團隊的 [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta 為基礎。該團隊不參與製作、支援或認可 Taude。它還使用了 [llama.cpp](https://github.com/ggml-org/llama.cpp)、[Tauri](https://github.com/tauri-apps/tauri)、[assistant-ui](https://github.com/assistant-ui/assistant-ui)、[stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp)、[Space Grotesk](https://github.com/floriankarsten/space-grotesk)、[Pocket TTS](https://github.com/kyutai-labs/pocket-tts) 和 [Supertonic](https://github.com/supertone-inc/supertonic)。語音的授權見[指南](../GUIDE.md#licences-of-the-voices)。

本頁譯自英文，尚未經母語者校對。歡迎[指正](https://github.com/imkindlabs/Taude/issues/new/choose)。
