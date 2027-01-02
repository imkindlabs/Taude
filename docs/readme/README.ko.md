<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">내 컴퓨터에서 검열 없는 오픈 AI 모델과 채팅하고 코딩하세요. 휴대폰에서도요.</h3>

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
  <strong>한국어</strong> ·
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

<img src="../images/demo.webp" width="100%" alt="실제 녹화 영상입니다. 8 GB 그래픽 카드가 있는 노트북에서 Qwen3.5 4B를 실행했습니다. 페이지를 만드는 데 걸린 22초는 빠르게 재생됩니다.">
<p align="center">실제 녹화 영상입니다. 8 GB 그래픽 카드가 있는 노트북에서 Qwen3.5 4B를 실행했습니다. 페이지를 만드는 데 걸린 22초는 빠르게 재생됩니다.</p>

**Taude**는 AI 모델을 위한 무료 오픈 소스 앱입니다. Qwen, Gemma 같은 오픈 모델을 계정도, 중간 서버도 없이 내 하드웨어에서 실행합니다. API 키를 추가하면 대형 모델도 쓸 수 있습니다. 채팅과 코드가 한 앱에서 실행 중인 모델 하나를 함께 쓰고, 휴대폰도 연결됩니다.

시작은 단순한 문제였습니다. 검열 없는 큰 모델 하나가 노트북 메모리를 거의 다 차지했고, 그 모델을 쓰기 위한 앱들이 나머지까지 요구했습니다. 그래서 Taude 자체는 1GB 미만을 유지하고, 대형 AI 앱에서 익숙한 기능을 갖추었으며, 휴대폰용 앱도 제대로 만들었습니다. 어떤 모델을 실행할지는 직접 정합니다. Taude는 자체 필터를 추가하지 않습니다.

## 다운로드

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%EB%8B%A4%EC%9A%B4%EB%A1%9C%EB%93%9C-CC4B45?style=for-the-badge" alt="다운로드" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Apple 칩 또는 Intel 칩<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%EB%8B%A4%EC%9A%B4%EB%A1%9C%EB%93%9C-CC4B45?style=for-the-badge" alt="다운로드" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 이상<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%EB%8B%A4%EC%9A%B4%EB%A1%9C%EB%93%9C-CC4B45?style=for-the-badge" alt="다운로드" height="32"></a><br><br></td>
</tr>
</table>

컴퓨터에서 파일을 열고 **시작하기**를 클릭하세요. 필요한 항목을 내려받는 데 몇 분 걸립니다. 업데이트가 작업을 방해하지 않습니다. 새 버전이 나오면 톱니바퀴에 작은 점이 표시되며, 원할 때 설정에서 설치하면 됩니다.

<details>
<summary><strong>Windows, macOS 또는 Android에 경고가 뜨나요?</strong></summary>
<br>

정상입니다. 인증서는 매년 비용이 들고 Taude는 무료이기 때문에 시스템이 아직 앱을 모릅니다. 모든 설치 파일은 이 페이지의 코드로 [공개적으로 빌드](../../.github/workflows/release.yml)됩니다.

- **Windows:** **추가 정보**를 클릭한 다음 **실행**을 클릭하세요.
- **Android:** 브라우저의 앱 설치를 허용하세요. 휴대폰이 인증된 개발자만 허용한다면 [가이드](../GUIDE.md#android)(영어)를 참고하세요.
- **Mac:** 경고를 닫고 **시스템 설정**에서 **개인정보 보호 및 보안**으로 이동한 뒤 아래로 스크롤해 **그래도 열기**를 클릭하세요. 터미널에서 다음 한 줄로 설치할 수도 있습니다.

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude는 공개 베타입니다. Windows 버전이 가장 많이 쓰였고 Mac과 Android 버전은 더 새롭습니다. 문제가 생기면 [알려 주세요](https://github.com/imkindlabs/Taude/issues/new/choose).

## Taude를 쓰는 이유

- **채팅과 코딩을 한 앱에서.** 양쪽이 실행 중인 같은 모델을 씁니다. 전환해도 아무것도 다시 시작되지 않습니다.
- **가볍습니다.** 앱은 메모리를 500~600 MB 사용합니다. 1 GB를 넘으면 [테스트](../../scripts/ram_test.py)가 실패합니다. 모델이 쓰는 메모리는 별도입니다.
- **폴더 하나에 잠깁니다.** 코드 모드의 명령은 샌드박스에서 실행되며, 연 폴더 밖의 파일은 변경할 수 없습니다. 기본으로 켜져 있습니다.
- **진짜 파일을 만듭니다.** Word 문서, 스프레드시트, 슬라이드, PDF, 차트, 웹 페이지를 요청하면 채팅 옆에 열립니다.
- **휴대폰도 함께합니다.** 소파에서 명령을 승인하고 변경 사항을 확인하거나, 작은 모델을 휴대폰에서 오프라인으로 실행하세요. 집 밖에서는 종단 간 암호화된 인터넷 연결로 컴퓨터에 접속합니다.
- **어떤 모델이든.** 앱 안에서 Hugging Face 모델을 내려받거나, llama.cpp, Ollama, vLLM에 연결하거나, OpenAI, Anthropic, Google, Mistral, DeepSeek, OpenRouter 키를 사용하세요.
- **내 그래픽 카드로 이미지 생성.** 새로 만들고, 일부를 바꾸고, 가장자리를 확장하고, 크게 키울 수 있습니다.
- **읽어 줍니다.** 기기에서 만든 자연스러운 목소리가 작성 중인 응답부터 소리 내어 읽습니다.

이 밖에도 GitHub, 웹 검색, 브라우저, 터미널, 내 서버로의 SSH가 있습니다. 전체 내용은 [가이드](../GUIDE.md)(영어)에 있습니다.

## 화면

**코드.** 노트북의 4B 모델이 버그를 찾아 고치고 테스트를 다시 실행합니다.

<img src="../images/code.webp" width="100%" alt="Code">

**휴대폰.** 명령을 승인하고, 만들어진 웹사이트를 열고, 작업할 컴퓨터를 고르세요.

<img src="../images/phone.webp" width="100%" alt="Android">

**이미지.** 8 GB 노트북 그래픽 카드로 한 장에 약 10초가 걸립니다.

<img src="../images/images.webp" width="100%" alt="Images">

## 자주 묻는 질문

**정말 무료인가요?** 네. 내 컴퓨터에서 모델을 실행하는 데는 비용이 들지 않습니다. API 키를 쓰면 키를 제공한 회사가 요금을 청구합니다.

**내 컴퓨터 밖으로 나가는 데이터는 무엇인가요?** 내 모델을 쓰면 웹 검색을 허용하지 않는 한 메시지가 컴퓨터에 머뭅니다. API 키를 쓰면 메시지가 키를 제공한 회사로 전송됩니다. Taude는 서버가 없고 아무것도 수집하지 않습니다. GitHub에서 새 버전을, Hugging Face에서 모델을 확인할 뿐입니다.

**어떤 모델을 골라야 하나요?** 처음 실행하면 컴퓨터에 맞는 세 가지를 추천합니다. 가운데 것부터 시작하세요.

**컴퓨터 사양은 어느 정도여야 하나요?** 메모리 8 GB(16 GB 권장), 여유 공간 5 GB와 모델을 저장할 공간이 필요합니다. 작은 모델은 그래픽 카드 없이도 실행됩니다. API 키를 쓴다면 오래된 노트북으로도 충분합니다.

## 후원

Taude는 무료이고 투자자도 없습니다. 후원금은 위의 경고를 없애는 인증서, 앱 스토어 등록, 테스트용 기기에 쓰입니다.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">로고 자리</td>
<td width="240" align="center" height="90">로고 자리</td>
<td width="240" align="center" height="90">로고 자리</td>
<td width="240" align="center" height="90">로고 자리</td>
</tr>
</table>

첫 번째 후원자가 되어 주시겠어요? [연락 주세요](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## 참여하기

**Taude가 마음에 드시나요? 별을 눌러 주세요.** 돈이 들지 않고, 다른 사람들이 찾는 데 도움이 됩니다.

[버그 신고나 아이디어 공유](https://github.com/imkindlabs/Taude/issues/new/choose), [번역 수정](../../studio/frontend/src/i18n/locales), [직접 빌드](../BUILD.md) 모두 좋습니다. 변경 제안을 환영합니다. 다음 계획은 더 강력한 코딩 도구와 Linux 버전입니다.

## 라이선스와 크레딧

Taude는 [GNU AGPL-3.0](../../COPYING) 오픈 소스입니다. 수정한 버전을 공유하거나 네트워크로 제공하면 해당 소스 코드도 공개해야 합니다. 일부 파일은 [Apache 2.0](../../LICENSE)이며 각 파일에 표시되어 있습니다.

Taude는 Unsloth AI 팀의 [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta를 바탕으로 만들었습니다. 해당 팀은 Taude를 제작하거나 지원하거나 보증하지 않습니다. 그 밖에 [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts), [Supertonic](https://github.com/supertone-inc/supertonic)을 사용합니다. 음성 라이선스는 [가이드](../GUIDE.md#licences-of-the-voices)에 있습니다.

이 페이지는 영어에서 번역했으며 아직 원어민이 검토하지 않았습니다. [수정 제안](https://github.com/imkindlabs/Taude/issues/new/choose)을 환영합니다.
