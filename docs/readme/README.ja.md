<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">自分のパソコンで、オープンで検閲のない AI とチャットもコーディングも。スマートフォンでも。</h3>

<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="https://img.shields.io/github/v/release/imkindlabs/Taude?style=flat-square&color=CC4B45&label=release" alt="Release"></a>
  <img src="https://img.shields.io/badge/Windows%20%C2%B7%20Mac%20%C2%B7%20Android-2B2730?style=flat-square" alt="Windows, Mac, Android">
  <a href="../../COPYING"><img src="https://img.shields.io/badge/license-AGPL--3.0-2B2730?style=flat-square" alt="AGPL-3.0"></a>
</p>

<p align="center">
  <a href="../../README.md">English</a> ·
  <a href="README.zh-CN.md">简体中文</a> ·
  <a href="README.zh-TW.md">繁體中文</a> ·
  <strong>日本語</strong> ·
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

<img src="../images/demo.webp" width="100%" alt="実際の録画です。8 GB のグラフィックカードを積んだノートパソコンで Qwen3.5 4B を動かしています。ページ作成にかかった 22 秒は早送りしています。">
<p align="center">実際の録画です。8 GB のグラフィックカードを積んだノートパソコンで Qwen3.5 4B を動かしています。ページ作成にかかった 22 秒は早送りしています。</p>

**Taude** は、AI モデルを使うための無料のオープンソースアプリです。Qwen や Gemma などのオープンモデルを、アカウントなし、サーバーを介さずに自分のマシンで動かせます。API キーを追加すれば、大規模なモデルも使えます。チャットとコードは 1 つのアプリにまとまり、実行中の同じモデルを共有します。スマートフォンからも使えます。

きっかけは単純な問題でした。検閲のない大きなモデルがノートパソコンのメモリをほぼ使い切り、それを使うためのアプリが残りまで必要としたのです。そこで Taude 本体は 1 GB 未満に抑え、大手の AI アプリでおなじみの機能を備え、スマートフォン向けの本格的なアプリも用意しました。どのモデルを動かすかは自分で決められます。Taude が独自のフィルターを加えることはありません。

## ダウンロード

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%E3%83%80%E3%82%A6%E3%83%B3%E3%83%AD%E3%83%BC%E3%83%89-CC4B45?style=for-the-badge" alt="ダウンロード" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple シリコンまたは Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%E3%83%80%E3%82%A6%E3%83%B3%E3%83%AD%E3%83%BC%E3%83%89-CC4B45?style=for-the-badge" alt="ダウンロード" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 以降<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%E3%83%80%E3%82%A6%E3%83%B3%E3%83%AD%E3%83%BC%E3%83%89-CC4B45?style=for-the-badge" alt="ダウンロード" height="32"></a><br><br></td>
</tr>
</table>

パソコンでファイルを開き、**はじめる**をクリックします。必要なものが自動でダウンロードされ、数分で終わります。更新が作業を中断することはありません。新しいバージョンがあると歯車に小さな点が付き、好きなときに設定からインストールできます。

<details>
<summary><strong>Windows、macOS、Android に警告が表示されたら</strong></summary>
<br>

想定どおりの動作です。証明書には毎年費用がかかり、Taude は無料なので、OS はまだこのアプリを知りません。配布ファイルはすべて、このページのコードから[公開の場でビルド](../../.github/workflows/release.yml)されています。

- **Windows：** **詳細情報**、**実行**の順にクリックします。
- **Android：** ブラウザーからのインストールを許可します。確認済みの開発者しか受け付けない場合は、[ガイド](../GUIDE.md#android)（英語）をご覧ください。
- **Mac：** 警告を閉じ、**システム設定**の**プライバシーとセキュリティ**を開き、下にスクロールして**このまま開く**をクリックします。ターミナルで次の 1 行を実行してインストールすることもできます。

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude は公開ベータ版です。いちばん使われてきたのは Windows 版で、Mac 版と Android 版はまだ新しいものです。問題があれば[お知らせください](https://github.com/imkindlabs/Taude/issues/new/choose)。

## Taude の特長

- **チャットもコーディングも 1 つのアプリで。** どちらも実行中の同じモデルを使うので、切り替えても何も再起動しません。
- **軽い。** アプリのメモリ使用量は 500〜600 MB です。1 GB を超えると[テスト](../../scripts/ram_test.py)が失敗します。モデルの分は別に必要です。
- **1 つのフォルダーの中だけで動く。** コードモードのコマンドはサンドボックスで実行され、開いたフォルダーの外のファイルは変更できません。初期設定で有効です。
- **本物のファイルを作る。** Word 文書、表計算、スライド、PDF、グラフ、Web ページを頼むと、チャットの横に開きます。
- **スマートフォンも仲間。** ソファからコマンドを許可したり、変更を確認したり。小さなモデルならスマートフォンだけでオフラインでも動きます。外出先からは、エンドツーエンドで暗号化されたインターネット接続でパソコンにつながります。
- **モデルは自由。** アプリ内で Hugging Face からダウンロードするほか、llama.cpp、Ollama、vLLM に接続したり、OpenAI、Anthropic、Google、Mistral、DeepSeek、OpenRouter のキーを使ったりできます。
- **自分のグラフィックカードで画像を生成。** 生成、部分的な修正、端の拡張、高解像度化ができます。
- **読み上げる。** デバイス上で作られる自然な声が、書いている途中の回答から読み上げます。

ほかにも GitHub、Web 検索、ブラウザー、ターミナル、自分のサーバーへの SSH などがあります。詳しくは[ガイド](../GUIDE.md)（英語）へ。

## 画面

**コード。** ノートパソコンの 4B モデルがバグを見つけ、直し、テストをもう一度実行しています。

<img src="../images/code.webp" width="100%" alt="Code">

**スマートフォン。** コマンドを許可し、できあがった Web サイトを開き、作業するパソコンを選べます。

<img src="../images/phone.webp" width="100%" alt="Android">

**画像。** 8 GB のノートパソコン用グラフィックカードで、1 枚約 10 秒です。

<img src="../images/images.webp" width="100%" alt="Images">

## よくある質問

**本当に無料ですか？** はい。自分のパソコンでモデルを動かすのに費用はかかりません。API キーを使う場合は、キーの提供元が料金を請求します。

**パソコンの外に出るデータは？** 自分のモデルなら、Web 検索を許可しないかぎり、メッセージはパソコンの中にとどまります。API キーを使う場合は、キーの提供元に送られます。Taude にはサーバーがなく、何も収集しません。新しいバージョンを GitHub に、モデルを Hugging Face に問い合わせるだけです。

**どのモデルを選べばいいですか？** 初回起動時に、パソコンに合う 3 つが提案されます。まずは真ん中をどうぞ。

**必要なスペックは？** メモリは 8 GB 以上（できれば 16 GB）、空き容量は 5 GB とモデルの分です。小さなモデルはグラフィックカードなしでも動きます。API キーを使うなら、古いノートパソコンで十分です。

## スポンサー

Taude は無料で、投資家もいません。スポンサーからの支援は、上の警告をなくす証明書、アプリストアへの登録、テスト用の機器に使います。

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">ロゴ募集中</td>
<td width="240" align="center" height="90">ロゴ募集中</td>
<td width="240" align="center" height="90">ロゴ募集中</td>
<td width="240" align="center" height="90">ロゴ募集中</td>
</tr>
</table>

最初のスポンサーになりませんか？[ご連絡ください](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20)。

## 参加する

**Taude が気に入ったら、スターをお願いします。** 無料で、ほかの人が見つけやすくなります。

[バグ報告やアイデア](https://github.com/imkindlabs/Taude/issues/new/choose)、[翻訳の修正](../../studio/frontend/src/i18n/locales)、[自分でのビルド](../BUILD.md)、どれも歓迎です。変更の提案もお待ちしています。次の予定は、より強力なコーディング機能と Linux 版です。

## ライセンスとクレジット

Taude は [GNU AGPL-3.0](../../COPYING) のオープンソースです。変更した版を配布したり、ネットワーク経由で提供したりする場合は、そのソースコードも公開する必要があります。一部のファイルは [Apache 2.0](../../LICENSE) で、各ファイルに記載があります。

Taude は Unsloth AI チームの [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta をもとにしています。同チームは Taude の制作、サポート、推奨には関わっていません。ほかに [llama.cpp](https://github.com/ggml-org/llama.cpp)、[Tauri](https://github.com/tauri-apps/tauri)、[assistant-ui](https://github.com/assistant-ui/assistant-ui)、[stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp)、[Space Grotesk](https://github.com/floriankarsten/space-grotesk)、[Pocket TTS](https://github.com/kyutai-labs/pocket-tts)、[Supertonic](https://github.com/supertone-inc/supertonic) を使っています。音声のライセンスは[ガイド](../GUIDE.md#licences-of-the-voices)にあります。

このページは英語からの翻訳で、ネイティブによる確認はまだです。[修正のご提案](https://github.com/imkindlabs/Taude/issues/new/choose)を歓迎します。
