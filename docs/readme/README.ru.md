<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Чат и программирование с открытым ИИ без цензуры на своём компьютере. И на телефоне.</h3>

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
  <a href="README.pt-BR.md">Português (Brasil)</a> ·
  <strong>Русский</strong> ·
  <a href="README.uk.md">Українська</a> ·
  <a href="README.pl.md">Polski</a> ·
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Настоящая запись: Qwen3.5 4B на ноутбуке с видеокартой на 8 ГБ. 22 секунд, за которые была написана страница, ускорены.">
<p align="center">Настоящая запись: Qwen3.5 4B на ноутбуке с видеокартой на 8 ГБ. 22 секунд, за которые была написана страница, ускорены.</p>

**Taude** — бесплатное приложение с открытым исходным кодом для моделей ИИ. Оно запускает открытые модели, такие как Qwen и Gemma, на вашем собственном оборудовании: без учётной записи и без серверов-посредников. Или добавьте ключ API и используйте любую большую модель. Чат и код работают в одном приложении с одной запущенной моделью, и телефон тоже подключается.

Всё началось с простой проблемы: большая модель без цензуры занимала почти всю память ноутбука, а приложения для неё требовали остальное. Поэтому сам Taude занимает меньше 1 ГБ, предлагает функции, знакомые по большим приложениям с ИИ, и полноценное приложение для телефона. Какую модель запускать, решаете вы. Taude не добавляет собственных фильтров.

## Скачать

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C-CC4B45?style=for-the-badge" alt="Скачать" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Чип Apple или Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C-CC4B45?style=for-the-badge" alt="Скачать" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 или новее<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C-CC4B45?style=for-the-badge" alt="Скачать" height="32"></a><br><br></td>
</tr>
</table>

На компьютере откройте файл и нажмите **Начать**. Taude скачает всё необходимое, это займёт несколько минут. Обновления никогда не отвлекают: маленькая точка на шестерёнке означает, что вышла новая версия, а установить её можно в настройках, когда захотите.

<details>
<summary><strong>Windows, macOS или Android показывает предупреждение?</strong></summary>
<br>

Так и должно быть. Сертификаты каждый год стоят денег, а Taude бесплатен, поэтому система его пока не знает. Всё собирается [открыто](../../.github/workflows/release.yml) из кода на этой странице.

- **Windows:** нажмите **Подробнее**, затем **Выполнить в любом случае**.
- **Android:** разрешите браузеру устанавливать приложения. Если телефон принимает только проверенных разработчиков, [руководство](../GUIDE.md#android) (на английском) подскажет, что делать.
- **Mac:** закройте предупреждение. Откройте **Системные настройки**, раздел **Конфиденциальность и безопасность**, прокрутите вниз и нажмите **Все равно открыть**. Или установите приложение этой строкой в Терминале:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude — открытая бета-версия. Больше всего пользовались версией для Windows, версии для Mac и Android новее. [Сообщите нам](https://github.com/imkindlabs/Taude/issues/new/choose), если что-то не работает.

## Почему Taude

- **Одно приложение для чата и кода.** Обе части используют одну и ту же запущенную модель. При переключении ничего не перезапускается.
- **Лёгкое.** Приложению нужно 500–600 МБ памяти. [Тест](../../scripts/ram_test.py) не проходит, если их больше 1 ГБ. Память для модели считается отдельно.
- **Доступ только к одной папке.** В режиме кода команды выполняются в песочнице и не могут изменять файлы вне открытой папки. Это включено по умолчанию.
- **Настоящие файлы.** Попросите документ Word, таблицу, слайды, PDF, диаграмму или веб-страницу, и результат откроется рядом с чатом.
- **Телефон тоже участвует.** Разрешайте команды с дивана, просматривайте изменения или запускайте небольшую модель прямо на телефоне, без интернета. Вне дома он подключается к вашему компьютеру через интернет со сквозным шифрованием.
- **Любая модель.** Скачайте её с Hugging Face прямо в приложении, подключите llama.cpp, Ollama или vLLM либо используйте ключ OpenAI, Anthropic, Google, Mistral, DeepSeek или OpenRouter.
- **Изображения на своей видеокарте.** Создавайте их, меняйте отдельные части, расширяйте края или увеличивайте размер.
- **Читает вслух.** Естественный голос, созданный на вашем устройстве, озвучивает ответы, пока они ещё пишутся.

Есть и другое: GitHub, поиск в интернете, браузер, терминал, SSH к вашему серверу. Всё описано в [руководстве](../GUIDE.md) (на английском).

## Как это выглядит

**Код.** Модель 4B на ноутбуке находит ошибку, исправляет её и снова запускает тесты.

<img src="../images/code.webp" width="100%" alt="Code">

**Телефон.** Разрешите команду, откройте готовый сайт и выберите компьютер, который выполняет работу.

<img src="../images/phone.webp" width="100%" alt="Android">

**Изображения.** Созданы на видеокарте ноутбука с 8 ГБ, примерно за 10 секунд каждое.

<img src="../images/images.webp" width="100%" alt="Images">

## Вопросы

**Это правда бесплатно?** Да. Модели на вашем компьютере ничего не стоят. При использовании ключа API деньги берёт компания, которая его выдала, а не мы.

**Что уходит с моего компьютера?** Со своей моделью сообщения остаются на вашем компьютере, если вы не разрешите поиск в интернете. С ключом API они отправляются компании, которая его выдала. У Taude нет сервера, и он ничего не собирает. Он узнаёт о новых версиях на GitHub, а о моделях на Hugging Face.

**Какую модель выбрать?** При первом запуске приложение предложит три подходящие для вашего компьютера. Начните со средней.

**Какой нужен компьютер?** 8 ГБ памяти, лучше 16, и 5 ГБ свободного места плюс место для моделей. Небольшие модели работают без видеокарты. С ключом API хватит и старого ноутбука.

## Спонсоры

Taude бесплатен, и у него нет инвесторов. Спонсорские деньги пошли бы на сертификаты, которые уберут предупреждения выше, на магазины приложений и устройства для тестов.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Ваш логотип</td>
<td width="240" align="center" height="90">Ваш логотип</td>
<td width="240" align="center" height="90">Ваш логотип</td>
<td width="240" align="center" height="90">Ваш логотип</td>
</tr>
</table>

Хотите стать первым? [Напишите нам](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Участие

**Нравится Taude? Поставьте звезду.** Это бесплатно и помогает другим найти проект.

[Сообщите об ошибке или поделитесь идеей](https://github.com/imkindlabs/Taude/issues/new/choose), [исправьте перевод](../../studio/frontend/src/i18n/locales) или [соберите приложение сами](../BUILD.md). Мы рады изменениям. Дальше в планах: более мощные инструменты для кода и Linux.

## Лицензия и благодарности

Taude — открытое ПО под лицензией [GNU AGPL-3.0](../../COPYING). Если вы распространяете изменённую версию или предоставляете её по сети, нужно открыть и её исходный код. Некоторые файлы распространяются по [Apache 2.0](../../LICENSE), это указано в каждом файле.

Taude основан на [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta от команды Unsloth AI, которая не разрабатывает, не поддерживает и не рекомендует Taude. Также используются [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) и [Supertonic](https://github.com/supertone-inc/supertonic). Лицензии голосов перечислены в [руководстве](../GUIDE.md#licences-of-the-voices).

Эта страница переведена с английского и ещё не проверена носителем языка. [Исправления](https://github.com/imkindlabs/Taude/issues/new/choose) приветствуются.
