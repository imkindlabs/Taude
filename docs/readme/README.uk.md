<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Чат і програмування з відкритим ШІ без цензури на власному комп’ютері. І на телефоні.</h3>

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
  <a href="README.ru.md">Русский</a> ·
  <strong>Українська</strong> ·
  <a href="README.pl.md">Polski</a> ·
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Справжній запис: Qwen3.5 4B на ноутбуці з відеокартою на 8 ГБ. 22 секунд, за які було написано сторінку, прискорено.">
<p align="center">Справжній запис: Qwen3.5 4B на ноутбуці з відеокартою на 8 ГБ. 22 секунд, за які було написано сторінку, прискорено.</p>

**Taude** — безкоштовна програма з відкритим кодом для моделей ШІ. Вона запускає відкриті моделі, як-от Qwen і Gemma, на вашому власному обладнанні: без облікового запису й без серверів-посередників. Або додайте ключ API та користуйтеся будь-якою великою моделлю. Чат і код працюють в одній програмі з однією запущеною моделлю, і телефон теж приєднується.

Усе почалося з простої проблеми: велика модель без цензури займала майже всю пам’ять ноутбука, а програми для неї вимагали решту. Тому сам Taude займає менше 1 ГБ, має функції, знайомі з великих застосунків із ШІ, і повноцінний застосунок для телефона. Яку модель запускати, вирішуєте ви. Taude не додає власних фільтрів.

## Завантажити

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/%D0%97%D0%B0%D0%B2%D0%B0%D0%BD%D1%82%D0%B0%D0%B6%D0%B8%D1%82%D0%B8-CC4B45?style=for-the-badge" alt="Завантажити" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Чип Apple або Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/%D0%97%D0%B0%D0%B2%D0%B0%D0%BD%D1%82%D0%B0%D0%B6%D0%B8%D1%82%D0%B8-CC4B45?style=for-the-badge" alt="Завантажити" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 або новіша версія<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/%D0%97%D0%B0%D0%B2%D0%B0%D0%BD%D1%82%D0%B0%D0%B6%D0%B8%D1%82%D0%B8-CC4B45?style=for-the-badge" alt="Завантажити" height="32"></a><br><br></td>
</tr>
</table>

На комп’ютері відкрийте файл і натисніть **Почати**. Taude завантажить усе потрібне, це триватиме кілька хвилин. Оновлення ніколи не відволікають: маленька крапка на шестірні означає, що вийшла нова версія, а встановити її можна в налаштуваннях, коли захочете.

<details>
<summary><strong>Windows, macOS або Android показує попередження?</strong></summary>
<br>

Так і має бути. Сертифікати щороку коштують грошей, а Taude безкоштовна, тож система її ще не знає. Усе збирається [відкрито](../../.github/workflows/release.yml) з коду на цій сторінці.

- **Windows:** натисніть **Докладніше** (More info), потім кнопку запуску (Run anyway).
- **Android:** дозвольте браузеру встановлювати програми. Якщо телефон приймає лише перевірених розробників, [посібник](../GUIDE.md#android) (англійською) пояснить, що робити.
- **Mac:** закрийте попередження. Відкрийте **Системні параметри**, розділ **Приватність і безпека**, прокрутіть униз і клацніть **Все одно відкрити**. Або встановіть програму цим рядком у Терміналі:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude — відкрита бета-версія. Найбільше користувалися версією для Windows, версії для Mac і Android новіші. [Повідомте нас](https://github.com/imkindlabs/Taude/issues/new/choose), якщо щось не працює.

## Чому Taude

- **Одна програма для чату й коду.** Обидві частини користуються тією самою запущеною моделлю. Під час перемикання нічого не перезапускається.
- **Легка.** Програмі потрібно 500–600 МБ пам’яті. [Тест](../../scripts/ram_test.py) не проходить, якщо їх більше ніж 1 ГБ. Пам’ять для моделі рахується окремо.
- **Доступ лише до однієї папки.** У режимі коду команди виконуються в пісочниці й не можуть змінювати файли поза відкритою папкою. Це ввімкнено від початку.
- **Справжні файли.** Попросіть документ Word, таблицю, слайди, PDF, діаграму або вебсторінку, і результат відкриється поруч із чатом.
- **Телефон теж бере участь.** Дозволяйте команди з дивана, переглядайте зміни або запускайте невелику модель просто на телефоні, без інтернету. Поза домом він підключається до вашого комп’ютера через інтернет із наскрізним шифруванням.
- **Будь-яка модель.** Завантажте її з Hugging Face просто в програмі, під’єднайте llama.cpp, Ollama чи vLLM або скористайтеся ключем OpenAI, Anthropic, Google, Mistral, DeepSeek чи OpenRouter.
- **Зображення на власній відеокарті.** Створюйте їх, змінюйте окремі частини, розширюйте краї або збільшуйте розмір.
- **Читає вголос.** Природний голос, створений на вашому пристрої, озвучує відповіді, поки вони ще пишуться.

Є й інше: GitHub, пошук в інтернеті, браузер, термінал, SSH до вашого сервера. Усе описано в [посібнику](../GUIDE.md) (англійською).

## Який це має вигляд

**Код.** Модель 4B на ноутбуці знаходить помилку, виправляє її та знову запускає тести.

<img src="../images/code.webp" width="100%" alt="Code">

**Телефон.** Дозвольте команду, відкрийте готовий сайт і виберіть комп’ютер, який виконує роботу.

<img src="../images/phone.webp" width="100%" alt="Android">

**Зображення.** Створені на відеокарті ноутбука з 8 ГБ, приблизно за 10 секунд кожне.

<img src="../images/images.webp" width="100%" alt="Images">

## Запитання

**Це справді безкоштовно?** Так. Моделі на вашому комп’ютері нічого не коштують. Якщо ви користуєтеся ключем API, гроші бере компанія, яка його видала, а не ми.

**Що залишає мій комп’ютер?** Із власною моделлю повідомлення залишаються на вашому комп’ютері, якщо ви не дозволите пошук в інтернеті. З ключем API вони надсилаються компанії, яка його видала. Taude не має сервера й нічого не збирає. Вона дізнається про нові версії на GitHub, а про моделі на Hugging Face.

**Яку модель вибрати?** Під час першого запуску програма запропонує три, що підходять вашому комп’ютеру. Почніть із середньої.

**Який потрібен комп’ютер?** 8 ГБ пам’яті, краще 16, і 5 ГБ вільного місця плюс місце для моделей. Невеликі моделі працюють без відеокарти. З ключем API вистачить і старого ноутбука.

## Спонсори

Taude безкоштовна й не має інвесторів. Спонсорські кошти пішли б на сертифікати, які приберуть попередження вище, на магазини програм і пристрої для тестування.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Ваш логотип</td>
<td width="240" align="center" height="90">Ваш логотип</td>
<td width="240" align="center" height="90">Ваш логотип</td>
<td width="240" align="center" height="90">Ваш логотип</td>
</tr>
</table>

Хочете бути першими? [Напишіть нам](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Долучайтеся

**Подобається Taude? Поставте зірку.** Це безкоштовно й допомагає іншим знайти проєкт.

[Повідомте про помилку або поділіться ідеєю](https://github.com/imkindlabs/Taude/issues/new/choose), [виправте переклад](../../studio/frontend/src/i18n/locales) або [зберіть програму самостійно](../BUILD.md). Ми раді змінам. Далі в планах: потужніші інструменти для коду та Linux.

## Ліцензія та подяки

Taude — відкрите програмне забезпечення за ліцензією [GNU AGPL-3.0](../../COPYING). Якщо ви поширюєте змінену версію або надаєте її через мережу, потрібно відкрити і її вихідний код. Деякі файли мають ліцензію [Apache 2.0](../../LICENSE), це зазначено в кожному файлі.

Taude створено на основі [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta від команди Unsloth AI, яка не розробляє, не підтримує й не рекомендує Taude. Також використовуються [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) і [Supertonic](https://github.com/supertone-inc/supertonic). Ліцензії голосів наведено в [посібнику](../GUIDE.md#licences-of-the-voices).

Цю сторінку перекладено з англійської, і її ще не перевіряв носій мови. [Виправлення](https://github.com/imkindlabs/Taude/issues/new/choose) вітаються.
