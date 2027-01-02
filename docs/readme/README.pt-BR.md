<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Converse e programe com IA aberta e sem censura no seu próprio computador. E no celular.</h3>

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
  <strong>Português (Brasil)</strong> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.uk.md">Українська</a> ·
  <a href="README.pl.md">Polski</a> ·
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Gravação real: Qwen3.5 4B em um notebook com placa de vídeo de 8 GB. Os 22 segundos que ele levou para escrever a página estão acelerados.">
<p align="center">Gravação real: Qwen3.5 4B em um notebook com placa de vídeo de 8 GB. Os 22 segundos que ele levou para escrever a página estão acelerados.</p>

**Taude** é um aplicativo gratuito e de código aberto para modelos de IA. Ele roda modelos abertos como Qwen e Gemma no seu próprio hardware, sem conta e sem servidor no meio do caminho. Ou adicione uma chave de API e use qualquer modelo grande. Chat e Código compartilham um só aplicativo e um só modelo em execução, e o seu celular também participa.

Tudo começou com um problema simples: um modelo grande sem censura ocupava quase toda a memória de um notebook, e os aplicativos para usá-lo queriam o resto. Por isso o Taude fica abaixo de 1 GB, traz os recursos que você conhece dos grandes aplicativos de IA e tem um aplicativo completo para o celular. Você decide qual modelo usar. O Taude não acrescenta nenhum filtro próprio.

## Baixar

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Baixar-CC4B45?style=for-the-badge" alt="Baixar" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Chip Apple ou Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Baixar-CC4B45?style=for-the-badge" alt="Baixar" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 ou mais recente<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Baixar-CC4B45?style=for-the-badge" alt="Baixar" height="32"></a><br><br></td>
</tr>
</table>

No computador, abra o arquivo e clique em **Começar**. O Taude baixa o que precisa, o que leva alguns minutos. As atualizações nunca interrompem você: um pequeno ponto na engrenagem mostra que há uma nova versão, e você a instala nas configurações quando quiser.

<details>
<summary><strong>O Windows, o macOS ou o Android mostra um aviso?</strong></summary>
<br>

É o esperado. Certificados custam dinheiro todo ano e o Taude é gratuito, então o seu sistema ainda não o conhece. Tudo é compilado [abertamente](../../.github/workflows/release.yml) a partir do código desta página.

- **Windows:** clique em **Mais informações** e depois em **Executar assim mesmo**.
- **Android:** permita que o navegador instale apps. Se o celular só aceitar desenvolvedores verificados, [o guia](../GUIDE.md#android) (em inglês) explica o que fazer.
- **Mac:** feche o aviso. Abra os **Ajustes do Sistema**, vá em **Privacidade e Segurança**, role para baixo e clique em **Abrir Mesmo Assim**. Ou instale com esta linha no Terminal:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> O Taude é um beta público. A versão para Windows é a mais usada até agora; as de Mac e Android são mais novas. [Avise](https://github.com/imkindlabs/Taude/issues/new/choose) se algo não funcionar.

## Por que o Taude

- **Um só aplicativo para conversar e programar.** Os dois lados usam o mesmo modelo em execução. Ao alternar, nada é reiniciado.
- **Leve.** O aplicativo usa de 500 a 600 MB de memória. [Um teste](../../scripts/ram_test.py) falha quando passa de 1 GB. O modelo é contado à parte.
- **Restrito a uma pasta.** Em Código, os comandos rodam em uma sandbox que não pode alterar arquivos fora da pasta que você abriu. Já vem ativado.
- **Arquivos de verdade.** Peça um documento do Word, uma planilha, slides, um PDF, um gráfico ou uma página web, e o resultado abre ao lado da conversa.
- **O celular faz parte dele.** Aprove um comando do sofá, confira as alterações ou rode um modelo pequeno no próprio celular, offline. Fora de casa, ele se conecta ao seu computador pela internet, com criptografia de ponta a ponta.
- **Qualquer modelo.** Baixe um do Hugging Face dentro do aplicativo, conecte o llama.cpp, o Ollama ou o vLLM, ou use uma chave da OpenAI, Anthropic, Google, Mistral, DeepSeek ou OpenRouter.
- **Imagens na sua própria placa de vídeo.** Crie, altere uma parte, estenda as bordas ou aumente o tamanho.
- **Lê para você.** Uma voz natural, gerada no seu dispositivo, lê as respostas enquanto elas ainda estão sendo escritas.

E tem mais: GitHub, busca na web, navegador, terminal e SSH para o seu próprio servidor. Está tudo [no guia](../GUIDE.md) (em inglês).

## Como é

**Código.** Um modelo 4B em um notebook encontra um bug, corrige e roda os testes de novo.

<img src="../images/code.webp" width="100%" alt="Code">

**Celular.** Aprove um comando, abra o site que ele criou e escolha o computador que faz o trabalho.

<img src="../images/phone.webp" width="100%" alt="Android">

**Imagens.** Feitas com a placa de vídeo de 8 GB de um notebook, em cerca de 10 segundos cada.

<img src="../images/images.webp" width="100%" alt="Images">

## Perguntas

**É grátis mesmo?** Sim. Modelos no seu próprio computador não custam nada. Com uma chave de API, quem cobra é a empresa que a fornece, não nós.

**O que sai do meu computador?** Com um modelo seu, as mensagens ficam no seu computador, a menos que você permita a busca na web. Com uma chave de API, elas vão para a empresa que a fornece. O Taude não tem servidor e não coleta nada. Ele consulta o GitHub por novas versões e o Hugging Face por modelos.

**Qual modelo devo usar?** Na primeira vez, ele sugere três que combinam com o seu computador. Comece pelo do meio.

**Do que o meu computador precisa?** 8 GB de memória, de preferência 16, e 5 GB livres além dos modelos. Modelos pequenos rodam sem placa de vídeo. Com uma chave de API, um notebook antigo basta.

## Patrocinadores

O Taude é gratuito e não tem investidores. O patrocínio pagaria os certificados que acabam com os avisos acima, as lojas de aplicativos e aparelhos para testes.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Seu logotipo</td>
<td width="240" align="center" height="90">Seu logotipo</td>
<td width="240" align="center" height="90">Seu logotipo</td>
<td width="240" align="center" height="90">Seu logotipo</td>
</tr>
</table>

Quer ser o primeiro? [Fale com a gente](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Participe

**Gostou do Taude? Deixe uma estrela.** Não custa nada e ajuda outras pessoas a encontrá-lo.

[Relate um bug ou compartilhe uma ideia](https://github.com/imkindlabs/Taude/issues/new/choose), [corrija uma tradução](../../studio/frontend/src/i18n/locales) ou [compile você mesmo](../BUILD.md). Alterações são bem-vindas. Próximos passos: ferramentas de programação mais fortes e Linux.

## Licença e créditos

O Taude é de código aberto sob a [GNU AGPL-3.0](../../COPYING). Se você compartilhar uma versão modificada ou oferecê-la por uma rede, também precisa compartilhar o código-fonte dela. Alguns arquivos estão sob a [Apache 2.0](../../LICENSE); cada arquivo informa a sua licença.

Ele é baseado no [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta, da equipe Unsloth AI, que não desenvolve, não oferece suporte nem endossa o Taude. Também usa [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) e [Supertonic](https://github.com/supertone-inc/supertonic). [O guia](../GUIDE.md#licences-of-the-voices) lista as licenças das vozes.

Esta página foi traduzida do inglês e ainda não foi revisada por um falante nativo. [Correções](https://github.com/imkindlabs/Taude/issues/new/choose) são bem-vindas.
