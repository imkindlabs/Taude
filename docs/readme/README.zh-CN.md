<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">在自己的电脑上用开放、无审查的 AI 聊天、写代码，手机也可以。</h3>

<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="https://img.shields.io/github/v/release/imkindlabs/Taude?style=flat-square&color=CC4B45&label=release" alt="Release"></a>
  <img src="https://img.shields.io/badge/Windows%20%C2%B7%20Mac%20%C2%B7%20Android-2B2730?style=flat-square" alt="Windows, Mac, Android">
  <a href="../../COPYING"><img src="https://img.shields.io/badge/license-AGPL--3.0-2B2730?style=flat-square" alt="AGPL-3.0"></a>
</p>

<p align="center">
  <a href="../../README.md">English</a> ·
  <strong>简体中文</strong> ·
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
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="真实录屏：Qwen3.5 4B 运行在一台 8 GB 显存的笔记本上。生成网页用了 22 秒，这一段已加速。">
<p align="center">真实录屏：Qwen3.5 4B 运行在一台 8 GB 显存的笔记本上。生成网页用了 22 秒，这一段已加速。</p>

**Taude** 是一款免费的开源 AI 应用。它在你自己的硬件上运行 Qwen、Gemma 等开放模型，不需要账号，中间也没有服务器。你也可以填入 API 密钥，使用任何大型模型。聊天和代码在同一个应用里，共用一个正在运行的模型，手机也能一起用。

起因很简单：一个大型无审查模型几乎占满了笔记本电脑的内存，而用来运行它的应用还想要剩下的那一点。所以 Taude 自身的内存占用不到 1 GB，具备你在各大 AI 应用里熟悉的功能，还有一款完整的手机应用。运行哪个模型由你决定，Taude 不会额外添加任何过滤。

## 下载

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-CC4B45?style=for-the-badge" alt="下载" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple 芯片或 Intel 芯片<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-CC4B45?style=for-the-badge" alt="下载" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 或更高版本<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-CC4B45?style=for-the-badge" alt="下载" height="32"></a><br><br></td>
</tr>
</table>

在电脑上打开文件，点击**开始使用**。Taude 会下载所需的组件，需要几分钟。更新不会打扰你：有新版本时，齿轮图标上会出现一个小圆点，你可以随时在设置中安装。

<details>
<summary><strong>Windows、macOS 或 Android 弹出警告？</strong></summary>
<br>

这是正常的。签名证书每年都要花钱，而 Taude 是免费的，所以系统还不认识它。所有安装文件都由本页的代码[公开构建](../../.github/workflows/release.yml)。

- **Windows：** 点击**更多信息**，再点击**仍要运行**。
- **Android：** 浏览器询问时，允许它安装应用。如果你的手机只接受已验证的开发者，请看[指南](../GUIDE.md#android)（英文）。
- **Mac：** 先关闭提示，打开**系统设置**，进入**隐私与安全性**，向下滚动并点击**仍要打开**。也可以在终端里用这一行命令安装：

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude 目前是公开测试版。Windows 版用得最多，Mac 版和 Android 版较新。遇到问题请[告诉我们](https://github.com/imkindlabs/Taude/issues/new/choose)。

## 为什么选择 Taude

- **聊天和写代码，一个应用就够。** 两边使用同一个正在运行的模型，切换时不会重新启动任何东西。
- **轻量。** 应用本身占用 500 到 600 MB 内存。一旦超过 1 GB，[测试](../../scripts/ram_test.py)就会失败。模型占用的内存另算。
- **只在一个文件夹里工作。** 在代码模式中，命令在沙盒里运行，无法修改你打开的文件夹以外的文件。默认开启。
- **生成真正的文件。** 让它做 Word 文档、表格、幻灯片、PDF、图表或网页，成品会直接在聊天旁边打开。
- **手机也是它的一部分。** 坐在沙发上批准命令、查看改动，或者直接在手机上离线运行小模型。外出时，手机会通过互联网连接你的电脑，全程端到端加密。
- **任何模型都行。** 在应用里从 Hugging Face 下载，连接 llama.cpp、Ollama 或 vLLM，或者使用 OpenAI、Anthropic、Google、Mistral、DeepSeek、OpenRouter 的密钥。
- **用自己的显卡生成图像。** 可以生成、局部修改、扩展边缘，也可以放大。
- **读给你听。** 自然的语音直接在你的设备上生成，回复还没写完就开始朗读。

还有更多：GitHub、网页搜索、浏览器、终端、通过 SSH 连接自己的服务器。详见[指南](../GUIDE.md)（英文）。

## 界面预览

**代码。** 笔记本上的 4B 模型找到一个错误，修复它，然后重新运行测试。

<img src="../images/code.webp" width="100%" alt="Code">

**手机。** 批准命令，打开它做好的网站，选择由哪台电脑来执行。

<img src="../images/phone.webp" width="100%" alt="Android">

**图像。** 在 8 GB 显存的笔记本上生成，每张约 10 秒。

<img src="../images/images.webp" width="100%" alt="Images">

## 常见问题

**真的免费吗？** 是的。在自己的电脑上运行模型不花钱。使用 API 密钥时，由提供密钥的公司收费，而不是我们。

**哪些数据会离开我的电脑？** 使用自己的模型时，消息留在你的电脑上，除非你允许它搜索网页。使用 API 密钥时，消息会发送给提供密钥的公司。Taude 没有服务器，也不收集任何数据。它只向 GitHub 查询新版本，向 Hugging Face 查询模型。

**该选哪个模型？** 首次启动时，它会推荐三个适合你电脑的模型。先试中间那个。

**电脑需要什么配置？** 至少 8 GB 内存，最好 16 GB，另需 5 GB 可用空间和存放模型的空间。小模型没有显卡也能运行。使用 API 密钥时，旧笔记本就够了。

## 赞助

Taude 是免费的，背后没有投资人。赞助将用于购买证书（让上面的警告消失）、上架应用商店，以及购买测试设备。

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">你的标志</td>
<td width="240" align="center" height="90">你的标志</td>
<td width="240" align="center" height="90">你的标志</td>
<td width="240" align="center" height="90">你的标志</td>
</tr>
</table>

想成为第一位赞助者吗？[联系我们](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20)。

## 参与进来

**喜欢 Taude？点一颗星吧。** 不花一分钱，还能让更多人发现它。

你可以[报告问题或提出想法](https://github.com/imkindlabs/Taude/issues/new/choose)、[修正翻译](../../studio/frontend/src/i18n/locales)，或者[自己构建](../BUILD.md)。欢迎提交改动。接下来的计划：更强的编程工具和 Linux 版。

## 许可证与致谢

Taude 以 [GNU AGPL-3.0](../../COPYING) 开源。如果你分享修改后的版本，或通过网络提供它，也必须公开相应的源代码。部分文件采用 [Apache 2.0](../../LICENSE)，每个文件里都有注明。

Taude 基于 Unsloth AI 团队的 [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta。该团队不参与制作、支持或认可 Taude。它还使用了 [llama.cpp](https://github.com/ggml-org/llama.cpp)、[Tauri](https://github.com/tauri-apps/tauri)、[assistant-ui](https://github.com/assistant-ui/assistant-ui)、[stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp)、[Space Grotesk](https://github.com/floriankarsten/space-grotesk)、[Pocket TTS](https://github.com/kyutai-labs/pocket-tts) 和 [Supertonic](https://github.com/supertone-inc/supertonic)。语音的许可证见[指南](../GUIDE.md#licences-of-the-voices)。

本页译自英文，尚未经母语者校对。欢迎[指正](https://github.com/imkindlabs/Taude/issues/new/choose)。
