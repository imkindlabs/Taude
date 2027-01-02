# The guide

Everything about [Taude](../README.md) in one place.

[Install](#install) · [What your computer needs](#what-your-computer-needs) · [Updates](#updates) · [What it does](#what-it-does) · [Connect a model](#connect-a-model) · [The folder lock](#the-folder-lock) · [The phone app](#the-phone-app) · [Something doesn't work](#something-doesnt-work)

## Install

### Windows 11

1. Download **[Taude-Windows.exe](https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe)** and open it.
2. Windows may say *"Windows protected your PC"*, because the file has no paid certificate. Click **More info**, then
   **Run anyway**.
3. Taude opens. Click **Get Started** and wait a few minutes while it downloads what it needs.

It installs for your user only and asks for no administrator password. The folder lock, which Code offers when you open your
first folder, may ask for it once.

### Mac

1. Download **[Taude-Mac.dmg](https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg)**, open it and drag Taude into **Applications**.
2. Open Taude. The first time, macOS says it can't check it, because Apple charges for that. Click **Done**, open
   **System Settings**, then **Privacy & Security**, scroll down and click **Open Anyway**.
3. Click **Get Started** and wait a few minutes.

One file for Apple and Intel processors. If you prefer the Terminal, this does all of it, without step 2:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

### Android

1. On your phone, download **[Taude-Android.apk](https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk)** and open it.
2. Android asks whether your browser may install apps. Tap **Settings**, switch it on, go back and tap **Install**.

During 2027 Google starts asking for more when an app comes from a developer who hasn't paid to be verified. If your phone says
so, turn on **Developer options** on it, then under **Settings**, **System**, **Developer options** turn on **Allow apps from
unverified developers**. Android makes you wait 24 hours once, then you can install Taude
([Google's page about it](https://support.google.com/android/answer/17588095)).

Android 9 or newer. The app works by itself, or together with Taude on your computer: there, open **Settings**, then
**Linked devices**, and turn on **Allow device connections**.

## What your computer needs

| | At least | Better |
|---|---|---|
| Memory | 8 GB | 16 GB or more |
| Free space | 5 GB, plus your models (1 to 20 GB each) | |
| Graphics card | none, small models run without one | NVIDIA with 8 GB or more, or an Apple chip |

With an API key or a model on another computer, an old laptop is enough.

## Updates

Taude never interrupts you with an update. When there is a newer version, a small dot appears on the gear. Open
**Settings**, and **Update now** installs it and starts Taude again. On the phone it is under **Settings > About Taude**.
Your chats, settings and models stay where they are.

Nothing is installed without your press. **Check for updates** looks at once, in the same place. If you prefer a reminder on
the computer, switch one on under **Settings > General > Notifications**.

To remove Taude, uninstall it like any other app. Your chats stay in the `.taude` folder in your user folder until you delete
that too.

## What it does

- **Chat and Code in one app.** Chat is for talking, web search and files. Code works inside one folder you pick. Both
  use the same running model, and switching between them restarts nothing.
- **Your model, your choice.** Connect a llama.cpp, Ollama, vLLM or SGLang server you already run, download a model from
  the built-in hub, or use an API key from OpenAI, Google, Mistral, DeepSeek, OpenRouter and others.
- **Real files from a chat.** Ask for a Word document, a spreadsheet, slides, a PDF, a chart or a small web page, and it
  appears under the answer, ready to open or save. Pick a folder and the model works with the files in it.
- **A chat in its own window.** Put two chats side by side, or keep one beside your editor. A chat window has just the
  chat, and opens and closes on its own.
- **"What went wrong in my terminal?"** In Code a terminal opens beside the chat. When you ask about it, the model can read
  its last lines, once you allow it.
- **Easy on memory.** The window and its server used 500 to 600 MB together in our tests. A
  [RAM test](../scripts/ram_test.py) fails when they pass 1 GB. The model's own memory comes on top.
- **Folder lock.** On by default. Commands run inside a sandbox that keeps them in the open folder, or they don't run at
  all. [More below](#the-folder-lock).
- **You decide what it may do.** Ask every time, Allow file edits, or Plan only. For a model you fully trust there is Full
  access, once you turn the folder lock off.
- **See what you are building.** When a model starts a website, it opens in a browser next to the chat. The folder lock
  stays on.
- **Your phone, linked or on its own.** Follow a task, approve a command, look through the changes, or try out the website
  from the sofa. Without a computer, the phone runs small models itself. [More below](#the-phone-app).
- **Your other computers.** Taude finds one on the same network by itself, and you compare a number on both screens. For a
  Linux server, sign in over SSH and Taude sets itself up there, and updates itself from this window later. Under the
  message box you pick which computer a chat runs on. SSH has been tried with one Debian machine so far.
- **Starts your model for you.** Pick the `.bat` you normally double-click, and Taude runs it in the background when it
  opens and stops it when it closes. [How](#connect-a-model).
- **GitHub, with your yes.** Connect your account and a model can create a repository, commit, push, and open or merge a
  pull request from the folder you are working in. Taude asks before each change, and keeps a pasted sign-in encrypted.
  If you switch it on, Taude opens the pull request itself and sends the model back to work when its checks fail.
- **Hide things before you send them.** Draw on a picture you attached, point at a detail, or cover private parts with a
  solid box, pixels, blur or a brush. What you cover is gone from the picture that is sent.
- **Images on your own card.** Describe one, or change a photo: replace a part, extend it past its edges, or make it larger.
  Nothing is uploaded. The first model is one press away, and about 5 GB.
- **Read aloud.** A natural voice made on your own device reads a response, or every response while it's still being written.
  Pause, skip, change the speed, and see which sentence it is at. Or use [a voice from a provider](#a-voice-from-a-provider).
- **Talk instead of typing.** Press the microphone. With a speech model on your computer, the words appear while you speak,
  and you can go on reading, typing and adding pictures. **Enter** ends the dictation and a second Enter sends it, **Shift +
  Enter** does both at once, and **Esc** discards it.
- **Web search you control.** Tavily, Exa, Brave, your own SearXNG, or free search without a key.
- **Follow the work.** For a longer task the model keeps a to-do list in its answer and ticks it off. **Activity** on the right
  shows the current step, what ran before it and every changed file, and opens any step you pick.
- **See what's going on.** Tokens per second on every answer, a small circle that shows how full the context is, and a
  Faster to Smarter slider for models that can think longer.
- **Your look.** Boxy, mixed or round corners, light and dark, and themes.
- **In 25 languages.** The parts Taude added are translated, but nobody who speaks them has checked that yet, and some pages
  are still English only. Corrections are welcome.
- **Extras when you want them.** Assistants, a prompt and file library, and role-play characters behind a switch in
  Settings.

## Connect a model

**A model you already run.** Start your server, for example llama.cpp:

```powershell
llama-server -m your-model.gguf --port 8080
```

On Taude's first start, choose **On my own server** and enter its address, such as `http://127.0.0.1:8080/v1`. Taude
reads the model's name and context size from the server.

To stop starting it by hand, open **Settings**, then **Model providers**, edit the connection and choose its **start
file**: the `.bat` or `.cmd` that starts your server. Taude only runs the exact file you picked. If its contents change, it
asks you to pick it again.

**A model from the hub.** Open **Model hub**, pick one that fits your graphics card, and download it.

**An API key.** Open **Settings**, then **Model providers**, and add yours.

### A voice from a provider

Responses can also be read by OpenAI, by your own server, such as Kokoro, or by Fish Audio, whose model `s3-pro-free`
costs nothing within its limits. For Fish Audio:

1. Open **Settings**, then **Model providers**, and choose **Fish Audio**.
2. Press **Get an API key**, sign in or create a free account there, and paste the key into Taude.
3. Press **Add provider**, then **Use it to read aloud**, and pick a voice.

What is read aloud is then sent to that provider. The natural voice stays on your device.

## The folder lock

A model that can run commands can also delete the wrong thing. In Code, Taude keeps commands inside the folder you opened:

- It is on from the start. Only you can turn it off, in **Settings** under **Security**.
- On Windows it uses Microsoft's MXC sandbox. Taude offers to set it up the first time you open a folder.
- If the sandbox is missing or not working, commands stay off. The model can still read and edit the files in the folder, but
  it can't run or test them. Taude never quietly runs commands without the sandbox.

We tested the lock against a real sandbox. From inside it, a model couldn't read or change files outside the folder, reach
saved passwords, or leave a program running. Those [tests](../studio/backend/tests/test_folder_lock_live.py) come with the
code. It is still new, so keep a backup of anything important. A folder that contains links to other folders can't run
commands yet. Commands can still use the internet, so the lock protects your other files, not the ones in the folder you open.

## The phone app

Linked, the phone app works with the models, chats and folders on your computer. Your computer does the work, so the phone
stays cool, and what you start on one goes on on the other. It also works without a computer.

- **Models on the phone.** Search Hugging Face from the app, download a model that fits, and chat without internet. The app
  marks which sizes suit the phone's memory. Or add an API key or the address of your own server.
- **They search the web too.** Turn on *Search the web* behind the plus. Taude searches before the model answers and hands it
  what the pages say, so this works with every model, however small. Free, or with your own key for Tavily, Exa or Brave.
- **Link it once.** On the computer, open **Settings**, then **Linked devices**, and turn on **Allow device connections**. On the
  same Wi-Fi the phone finds the computer, and you compare a number on both screens. Or scan the code.
- **Code without a computer.** Rent a small Linux machine at any company and give the phone its address. Taude sets itself up
  there, takes your API key and your GitHub repositories, and goes on with the work while the phone is in your pocket.
  1 GB of memory and 5 GB of free disk are enough. Tried with emulated Debian 13, Ubuntu 24.04 and Ubuntu 26.04 machines.
- **You choose what a phone may do:** only look, chat, or everything. No phone can turn off the folder lock, read your keys
  or link another device. You can unlink one at any time.
- **Nobody in between.** On your Wi-Fi the phone talks straight to your computer. There is no Taude account and no Taude
  server. What is sent is encrypted with a key that only the two of them have.
- **Let it read to you.** Responses and voice calls use a natural voice made on your computer, or on the phone itself
  after one 193 MB download. It works offline, in 31 languages, and also with the screen off.
- **Your pictures and files.** Look through what is on the computer, open PDFs, tables, code, sound and video, save them to
  the phone, or ask a model about them. Start pictures on the computer's graphics card and watch them appear.
- **Answer from the notification.** When a response is ready, press **Reply** and write. The app stays closed, and the next
  response comes the same way. Approvals can be allowed or denied there too.
- **An app lock**, if you want one: a PIN, a password, your fingerprint or the phone's own screen lock.
- **Copy on one, paste on the other.** Send copied text to the computer or get it from there with one press. Nothing is
  copied by itself, and the switch for it is off until you turn it on.
- **Access from anywhere** is a switch of its own. Your devices then connect to each other directly, over
  [iroh](https://iroh.computer): they meet at a public relay server and switch to a line of their own when both networks
  allow it. They find your computer by its key, so they find it again after a restart. Relays only see encrypted data.
- **Where iroh isn't available** (Intel Macs, Windows on ARM and 32-bit phones) a Cloudflare tunnel carries the same
  encrypted data. It gets a new address each time it starts, and your computer leaves that address in a small sealed note on
  public servers ([pkarr](https://pkarr.org)) that only your own devices can find and open. We haven't tested this part with a
  real tunnel yet.

## Something doesn't work

Open **Settings**, then **Logs**, copy the part with the error and
[open an issue](https://github.com/imkindlabs/Taude/issues/new/choose). Look through it first, and remove what you don't want to
share.

## Licences of the voices

The natural reading voices are made by [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) from Kyutai and
[Supertonic](https://github.com/supertone-inc/supertonic) from Supertone, run by audio.cpp. The Pocket TTS speakers come
from the [VCTK corpus](https://datashare.ed.ac.uk/handle/10283/3443) and from Alba MacKenna, both under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The short samples in `studio/frontend/public/voices` were made
with these voices.
