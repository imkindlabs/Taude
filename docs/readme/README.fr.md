<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Discutez et codez avec une IA ouverte et non censurée sur votre propre ordinateur. Et sur votre téléphone.</h3>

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
  <strong>Français</strong> ·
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

<img src="../images/demo.webp" width="100%" alt="Enregistrement réel : Qwen3.5 4B sur un ordinateur portable avec une carte graphique de 8 Go. Les 22 secondes d’écriture de la page sont accélérées.">
<p align="center">Enregistrement réel : Qwen3.5 4B sur un ordinateur portable avec une carte graphique de 8 Go. Les 22 secondes d’écriture de la page sont accélérées.</p>

**Taude** est une application gratuite et open source pour les modèles d’IA. Elle fait tourner des modèles ouverts comme Qwen et Gemma sur votre propre matériel, sans compte et sans serveur intermédiaire. Vous pouvez aussi ajouter une clé API et utiliser n’importe quel grand modèle. Discussion et Code partagent la même application et le même modèle en cours d’exécution, et votre téléphone peut s’y joindre.

Tout est parti d’un problème simple : un grand modèle non censuré occupait presque toute la mémoire d’un ordinateur portable, et les applications pour l’utiliser réclamaient le reste. Taude reste donc sous 1 Go, reprend les fonctions que vous connaissez des grandes applications d’IA et propose une application complète pour votre téléphone. C’est vous qui choisissez le modèle. Taude n’ajoute aucun filtre.

## Télécharger

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/T%C3%A9l%C3%A9charger-CC4B45?style=for-the-badge" alt="Télécharger" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Puce Apple ou Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/T%C3%A9l%C3%A9charger-CC4B45?style=for-the-badge" alt="Télécharger" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 ou version ultérieure<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/T%C3%A9l%C3%A9charger-CC4B45?style=for-the-badge" alt="Télécharger" height="32"></a><br><br></td>
</tr>
</table>

Sur l’ordinateur, ouvrez le fichier et cliquez sur **Commencer**. Taude télécharge alors ce qu’il lui faut, ce qui prend quelques minutes. Les mises à jour ne vous interrompent jamais : un petit point sur l’engrenage signale une nouvelle version, que vous installez dans les paramètres quand vous le souhaitez.

<details>
<summary><strong>Windows, macOS ou Android affiche un avertissement ?</strong></summary>
<br>

C’est normal. Les certificats coûtent de l’argent chaque année et Taude est gratuit : votre système ne le connaît donc pas encore. Tout est compilé [publiquement](../../.github/workflows/release.yml) à partir du code de cette page.

- **Windows :** cliquez sur **Informations complémentaires**, puis sur **Exécuter quand même**.
- **Android :** autorisez votre navigateur à installer des applications. Si votre téléphone n’accepte que les développeurs vérifiés, [le guide](../GUIDE.md#android) (en anglais) explique la marche à suivre.
- **Mac :** fermez l’avertissement. Ouvrez **Réglages Système**, allez dans **Confidentialité et sécurité**, faites défiler vers le bas et cliquez sur **Ouvrir quand même**. Ou installez Taude avec cette ligne dans le Terminal :

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude est une bêta publique. La version Windows est la plus utilisée à ce jour ; celles pour Mac et Android sont plus récentes. [Dites-le-nous](https://github.com/imkindlabs/Taude/issues/new/choose) si quelque chose ne fonctionne pas.

## Pourquoi Taude

- **Une seule application pour discuter et coder.** Les deux côtés utilisent le même modèle en cours d’exécution. Passer de l’un à l’autre ne redémarre rien.
- **Légère.** L’application utilise 500 à 600 Mo de mémoire. [Un test](../../scripts/ram_test.py) échoue si elle dépasse 1 Go. Votre modèle s’y ajoute.
- **Limitée à un dossier.** Dans Code, les commandes s’exécutent dans un bac à sable qui ne peut pas modifier de fichiers hors du dossier ouvert. C’est activé par défaut.
- **De vrais fichiers.** Demandez un document Word, un tableur, des diapositives, un PDF, un graphique ou une page web : le résultat s’ouvre à côté de la discussion.
- **Votre téléphone en fait partie.** Approuvez une commande depuis le canapé, vérifiez les modifications ou faites tourner un petit modèle sur le téléphone lui-même, hors ligne. Hors de chez vous, il se connecte à votre ordinateur par internet, avec un chiffrement de bout en bout.
- **N’importe quel modèle.** Téléchargez-en un depuis Hugging Face dans l’application, connectez llama.cpp, Ollama ou vLLM, ou utilisez une clé OpenAI, Anthropic, Google, Mistral, DeepSeek ou OpenRouter.
- **Des images sur votre propre carte graphique.** Créez-les, modifiez une partie, étendez les bords ou agrandissez-les.
- **Lecture à voix haute.** Une voix naturelle, générée sur votre appareil, lit les réponses pendant qu’elles s’écrivent encore.

Et aussi : GitHub, la recherche web, un navigateur, un terminal et SSH vers votre propre serveur. Tout est dans [le guide](../GUIDE.md) (en anglais).

## Aperçu

**Code.** Un modèle 4B sur un ordinateur portable trouve un bug, le corrige et relance les tests.

<img src="../images/code.webp" width="100%" alt="Code">

**Téléphone.** Approuvez une commande, ouvrez le site créé et choisissez l’ordinateur qui fait le travail.

<img src="../images/phone.webp" width="100%" alt="Android">

**Images.** Créées avec une carte graphique d’ordinateur portable de 8 Go, en 10 secondes environ chacune.

<img src="../images/images.webp" width="100%" alt="Images">

## Questions

**Est-ce vraiment gratuit ?** Oui. Les modèles sur votre propre ordinateur ne coûtent rien. Avec une clé API, c’est l’entreprise qui la fournit qui vous facture, pas nous.

**Qu’est-ce qui quitte mon ordinateur ?** Avec votre propre modèle, vos messages restent sur votre ordinateur, sauf si vous autorisez la recherche web. Avec une clé API, ils sont envoyés à l’entreprise qui la fournit. Taude n’a pas de serveur et ne collecte rien. L’application interroge GitHub pour les nouvelles versions et Hugging Face pour les modèles.

**Quel modèle choisir ?** Au premier démarrage, trois modèles adaptés à votre ordinateur vous sont proposés. Commencez par celui du milieu.

**De quoi mon ordinateur a-t-il besoin ?** 8 Go de mémoire, de préférence 16, et 5 Go d’espace libre en plus de vos modèles. Les petits modèles fonctionnent sans carte graphique. Avec une clé API, un vieil ordinateur portable suffit.

## Sponsors

Taude est gratuit et n’a pas d’investisseurs. Le sponsoring financerait les certificats qui font disparaître les avertissements ci-dessus, les boutiques d’applications et des appareils de test.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Votre logo</td>
<td width="240" align="center" height="90">Votre logo</td>
<td width="240" align="center" height="90">Votre logo</td>
<td width="240" align="center" height="90">Votre logo</td>
</tr>
</table>

Envie d’être le premier ? [Écrivez-nous](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Participer

**Taude vous plaît ? Ajoutez une étoile.** C’est gratuit et cela aide d’autres personnes à le trouver.

[Signalez un bug ou partagez une idée](https://github.com/imkindlabs/Taude/issues/new/choose), [corrigez une traduction](../../studio/frontend/src/i18n/locales) ou [compilez l’application vous-même](../BUILD.md). Les contributions sont les bienvenues. À venir : des outils de code plus puissants et Linux.

## Licence et crédits

Taude est open source sous licence [GNU AGPL-3.0](../../COPYING). Si vous partagez une version modifiée ou la proposez via un réseau, vous devez aussi partager son code source. Certains fichiers sont sous licence [Apache 2.0](../../LICENSE) ; chaque fichier l’indique.

Taude s’appuie sur [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta de l’équipe Unsloth AI, qui ne développe pas Taude, n’en assure pas l’assistance et ne le cautionne pas. L’application utilise aussi [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) et [Supertonic](https://github.com/supertone-inc/supertonic). [Le guide](../GUIDE.md#licences-of-the-voices) indique les licences des voix.

Cette page est traduite de l’anglais et n’a pas encore été relue par une personne de langue maternelle française. [Les corrections](https://github.com/imkindlabs/Taude/issues/new/choose) sont les bienvenues.
