<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Chatea y programa con IA abierta y sin censura en tu propio ordenador. Y en tu móvil.</h3>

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
  <strong>Español</strong> ·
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

<img src="../images/demo.webp" width="100%" alt="Grabación real: Qwen3.5 4B en un portátil con una tarjeta gráfica de 8 GB. Los 22 segundos que tardó en escribir la página están acelerados.">
<p align="center">Grabación real: Qwen3.5 4B en un portátil con una tarjeta gráfica de 8 GB. Los 22 segundos que tardó en escribir la página están acelerados.</p>

**Taude** es una aplicación gratuita y de código abierto para modelos de IA. Ejecuta modelos abiertos como Qwen y Gemma en tu propio equipo, sin cuenta y sin servidores de por medio. También puedes añadir una clave de API y usar cualquier modelo grande. Chat y Código comparten una misma aplicación y un mismo modelo en ejecución, y tu móvil también participa.

Todo empezó con un problema sencillo: un modelo grande sin censura ocupaba casi toda la memoria de un portátil, y las aplicaciones para usarlo querían el resto. Por eso Taude se mantiene por debajo de 1 GB, trae las funciones que conoces de las grandes aplicaciones de IA e incluye una aplicación completa para el móvil. Tú decides qué modelo usar. Taude no añade ningún filtro propio.

## Descargar

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Descargar-CC4B45?style=for-the-badge" alt="Descargar" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Chip de Apple o Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Descargar-CC4B45?style=for-the-badge" alt="Descargar" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 o posterior<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Descargar-CC4B45?style=for-the-badge" alt="Descargar" height="32"></a><br><br></td>
</tr>
</table>

En el ordenador, abre el archivo y haz clic en **Empezar**. Taude descarga lo que necesita, lo que lleva unos minutos. Las actualizaciones nunca te interrumpen: un pequeño punto en el engranaje indica que hay una versión nueva, y la instalas en la configuración cuando quieras.

<details>
<summary><strong>¿Windows, macOS o Android muestra una advertencia?</strong></summary>
<br>

Es lo esperado. Los certificados cuestan dinero cada año y Taude es gratis, así que tu sistema aún no la conoce. Todo se compila [a la vista de todos](../../.github/workflows/release.yml) a partir del código de esta página.

- **Windows:** haz clic en **Más información** y luego en **Ejecutar de todas formas**.
- **Android:** permite que tu navegador instale aplicaciones. Si tu móvil solo acepta desarrolladores verificados, [la guía](../GUIDE.md#android) (en inglés) explica qué hacer.
- **Mac:** cierra el aviso. Abre **Ajustes del Sistema**, entra en **Privacidad y seguridad**, baja y haz clic en **Abrir igualmente**. O instálala con esta línea en el Terminal:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude es una beta pública. La versión para Windows es la más usada hasta ahora; las de Mac y Android son más recientes. [Avísanos](https://github.com/imkindlabs/Taude/issues/new/choose) si algo falla.

## Por qué Taude

- **Una sola aplicación para chatear y programar.** Las dos partes usan el mismo modelo en ejecución. Al cambiar no se reinicia nada.
- **Ligera.** La aplicación usa entre 500 y 600 MB de memoria. [Una prueba](../../scripts/ram_test.py) falla si supera 1 GB. Tu modelo va aparte.
- **Limitada a una carpeta.** En Código, los comandos se ejecutan en un entorno aislado que no puede cambiar archivos fuera de la carpeta que abriste. Está activado de serie.
- **Archivos de verdad.** Pide un documento de Word, una hoja de cálculo, diapositivas, un PDF, un gráfico o una página web y se abre junto al chat.
- **Tu móvil forma parte de ella.** Aprueba un comando desde el sofá, revisa los cambios o ejecuta un modelo pequeño en el propio móvil, sin conexión. Fuera de casa se conecta a tu ordenador por internet, con cifrado de extremo a extremo.
- **Cualquier modelo.** Descarga uno de Hugging Face desde la aplicación, conecta llama.cpp, Ollama o vLLM, o usa una clave de OpenAI, Anthropic, Google, Mistral, DeepSeek u OpenRouter.
- **Imágenes con tu propia tarjeta gráfica.** Créalas, cambia una parte, amplía los bordes o aumenta su tamaño.
- **Te lee en voz alta.** Una voz natural generada en tu dispositivo lee las respuestas mientras todavía se escriben.

Hay más: GitHub, búsqueda web, un navegador, un terminal y SSH a tu propio servidor. Está todo en [la guía](../GUIDE.md) (en inglés).

## Cómo se ve

**Código.** Un modelo 4B en un portátil encuentra un error, lo corrige y vuelve a ejecutar las pruebas.

<img src="../images/code.webp" width="100%" alt="Code">

**Móvil.** Aprueba un comando, abre la web que ha creado y elige qué ordenador hace el trabajo.

<img src="../images/phone.webp" width="100%" alt="Android">

**Imágenes.** Hechas con una tarjeta gráfica de portátil de 8 GB, en unos 10 segundos cada una.

<img src="../images/images.webp" width="100%" alt="Images">

## Preguntas

**¿De verdad es gratis?** Sí. Los modelos en tu propio ordenador no cuestan nada. Con una clave de API te cobra la empresa que la ofrece, no nosotros.

**¿Qué sale de mi ordenador?** Con tu propio modelo, tus mensajes se quedan en tu ordenador, salvo que le permitas buscar en la web. Con una clave de API van a la empresa que la ofrece. Taude no tiene servidor ni recopila nada. Consulta las versiones nuevas en GitHub y los modelos en Hugging Face.

**¿Qué modelo elijo?** La primera vez te sugiere tres que encajan con tu ordenador. Empieza por el del medio.

**¿Qué necesita mi ordenador?** 8 GB de memoria, mejor 16, y 5 GB de espacio libre además de tus modelos. Los modelos pequeños funcionan sin tarjeta gráfica. Con una clave de API basta un portátil antiguo.

## Patrocinadores

Taude es gratis y no tiene inversores. El patrocinio pagaría los certificados que eliminan las advertencias de arriba, las tiendas de aplicaciones y equipos para hacer pruebas.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Tu logotipo</td>
<td width="240" align="center" height="90">Tu logotipo</td>
<td width="240" align="center" height="90">Tu logotipo</td>
<td width="240" align="center" height="90">Tu logotipo</td>
</tr>
</table>

¿Quieres ser el primero? [Escríbenos](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Participa

**¿Te gusta Taude? Dale una estrella.** No cuesta nada y ayuda a que otros la encuentren.

[Informa de un error o comparte una idea](https://github.com/imkindlabs/Taude/issues/new/choose), [corrige una traducción](../../studio/frontend/src/i18n/locales) o [compílala tú mismo](../BUILD.md). Los cambios son bienvenidos. Próximamente: herramientas de programación más potentes y Linux.

## Licencia y créditos

Taude es código abierto bajo la [GNU AGPL-3.0](../../COPYING). Si compartes una versión modificada o la ofreces a través de una red, también debes compartir su código fuente. Algunos archivos están bajo [Apache 2.0](../../LICENSE); cada archivo lo indica.

Está basada en [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta, del equipo de Unsloth AI, que no crea, mantiene ni respalda Taude. También usa [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) y [Supertonic](https://github.com/supertone-inc/supertonic). [La guía](../GUIDE.md#licences-of-the-voices) recoge las licencias de las voces.

Esta página está traducida del inglés y aún no la ha revisado un hablante nativo. [Las correcciones](https://github.com/imkindlabs/Taude/issues/new/choose) son bienvenidas.
