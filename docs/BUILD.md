# Build Taude yourself

You only need this to change Taude or to try what isn't released yet. To use it, [download it](../README.md#download).

## The desktop app

You need:

| | Version |
|---|---|
| Windows | 11, 64-bit |
| [Node.js](https://nodejs.org) | 22.12 or newer |
| [Python](https://www.python.org/downloads/) | 3.12 |
| [Rust](https://rustup.rs) | 1.89 or newer, with the [Visual Studio C++ build tools](https://visualstudio.microsoft.com/visual-cpp-build-tools/) |

Download the source, open PowerShell in its folder, and run these one at a time:

```powershell
# 1. The interface
cd studio/frontend
npm ci
npm run build
cd ../..

# 2. The server, installed into .taude in your user folder
python scripts/install_server.py

# 3. The window
cd studio/src-tauri
cargo build --release
```

Then open `studio/src-tauri/target/release/taude.exe`.

After changing the code, close Taude and run the same steps again. Your chats and settings are kept.

To try a version beside the one you use, give it a folder of its own for its server, chats and settings. Set it before
step 2, and start Taude from the same PowerShell window:

```powershell
$env:TAUDE_HOME = "D:\taude-test"
```

Step 2 leaves PyTorch out to keep the install small. Images and the reading voices work without it, video needs it.

On a Mac the steps are the same, with Xcode's command line tools (`xcode-select --install`) in place of the Visual Studio
ones. Linux code is included, and nobody has tried it there yet.

## A setup file

It brings Taude's server along and installs everything else on the other PC by itself. After `npm ci` from step 1:

```powershell
python studio/src-tauri/make_setup.py
```

It says at the end where the file is. The file isn't signed, so Windows asks whoever opens it.
On its first start Taude asks whether to install PyTorch as well. On a Mac, `--universal` makes one file for Apple and
Intel processors.

## The phone app

You need a [JDK 21](https://adoptium.net/temurin/releases/?version=21) and the
[Android SDK](https://developer.android.com/studio), with `JAVA_HOME` and `ANDROID_HOME` pointing to them. Then, in the
`android` folder:

```powershell
.\gradlew.bat assembleDebug
```

The app is `android/app/build/outputs/apk/debug/app-debug.apk`. It needs Android 9 or newer.

That app does everything except run models on the phone itself and set up a cloud machine. For the models it needs [llama.cpp](https://github.com/ggml-org/llama.cpp)'s
server, which a script downloads and builds. Install the two tools it uses, then run it in Git Bash and build the app again:

```powershell
sdkmanager "ndk;29.0.14206865" "cmake;3.31.5"
bash engine/build.sh arm64-v8a
```

New kinds of models often need a newer llama.cpp. The top of [build.sh](../android/engine/build.sh) says how to move on.

For cloud machines the app carries Taude's own server along. Pack it, in the same folder, and build the app again:

```powershell
python server/pack.py
```

## Where things are

- `studio/frontend` is the interface (React), `studio/backend` the server (Python), `studio/src-tauri` the window
  (Rust, Tauri) and `android` the phone app (Kotlin, Compose).
- Interface tests: `npm test` in `studio/frontend`. Window tests: `cargo test` in `studio/src-tauri`. Phone tests:
  `.\gradlew.bat testDebugUnitTest` in `android`.
- The app's name is set in [brand.ts](../studio/frontend/src/config/brand.ts). For your own version, change it there and run
  `python scripts/rename_shell.py Taude`.
- Training comes with the code we build on, but Taude turns it off to stay small.

## Make a release

1. Raise `TAUDE_VERSION` in [taude_version.py](../studio/backend/utils/taude_version.py) and the version in
   [Cargo.toml](../studio/src-tauri/Cargo.toml), and write what is new into `docs/releases/VERSION.md`.
2. Start [Release files](../.github/workflows/release.yml) on GitHub. It builds everything for Windows, Mac and Android,
   installs the results on clean machines and puts the files into a draft.
3. Run `python scripts/release.py KEYS --publish`. It signs the files with the keys in the folder `KEYS` and publishes them.
   Without those keys at hand, start [Sign the release](../.github/workflows/sign.yml) on GitHub: it signs the draft with the
   keys from the encrypted secrets of the environment `signing`, and you publish the draft yourself.

For your own version, use your own keys and put the public half and your address into
[tauri.conf.json](../studio/src-tauri/tauri.conf.json).
