<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Mengobrol dan menulis kode dengan AI terbuka dan tanpa sensor di komputer Anda sendiri. Juga di ponsel Anda.</h3>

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
  <a href="README.uk.md">Українська</a> ·
  <a href="README.pl.md">Polski</a> ·
  <a href="README.tr.md">Türkçe</a> ·
  <a href="README.ar.md">العربية</a> ·
  <a href="README.hi.md">हिन्दी</a> ·
  <strong>Bahasa Indonesia</strong> ·
  <a href="README.vi.md">Tiếng Việt</a>
</p>

<img src="../images/demo.webp" width="100%" alt="Rekaman asli: Qwen3.5 4B di laptop dengan kartu grafis 8 GB. Waktu 22 detik untuk menulis halaman ini dipercepat.">
<p align="center">Rekaman asli: Qwen3.5 4B di laptop dengan kartu grafis 8 GB. Waktu 22 detik untuk menulis halaman ini dipercepat.</p>

**Taude** adalah aplikasi gratis dan sumber terbuka untuk model AI. Aplikasi ini menjalankan model terbuka seperti Qwen dan Gemma di perangkat keras Anda sendiri, tanpa akun dan tanpa server perantara. Atau tambahkan kunci API dan gunakan model besar apa pun. Chat dan Kode berbagi satu aplikasi dan satu model yang sedang berjalan, dan ponsel Anda ikut terhubung.

Semuanya berawal dari masalah sederhana: sebuah model besar tanpa sensor memenuhi hampir seluruh memori laptop, dan aplikasi untuk memakainya meminta sisanya. Karena itu Taude sendiri tetap di bawah 1 GB, membawa fitur yang Anda kenal dari aplikasi AI besar, dan hadir dengan aplikasi lengkap untuk ponsel Anda. Anda yang menentukan model mana yang dijalankan. Taude tidak menambahkan filter apa pun.

## Unduh

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/Unduh-CC4B45?style=for-the-badge" alt="Unduh" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Chip Apple atau Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/Unduh-CC4B45?style=for-the-badge" alt="Unduh" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 atau lebih baru<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/Unduh-CC4B45?style=for-the-badge" alt="Unduh" height="32"></a><br><br></td>
</tr>
</table>

Di komputer, buka file tersebut lalu klik **Mulai**. Taude kemudian mengunduh yang diperlukan, dan ini memakan waktu beberapa menit. Pembaruan tidak pernah mengganggu Anda: titik kecil pada ikon roda gigi menandakan ada versi baru, dan Anda memasangnya di pengaturan kapan pun Anda mau.

<details>
<summary><strong>Windows, macOS, atau Android menampilkan peringatan?</strong></summary>
<br>

Ini wajar. Sertifikat memerlukan biaya setiap tahun, sedangkan Taude gratis, jadi sistem Anda belum mengenalnya. Semuanya dibangun [secara terbuka](../../.github/workflows/release.yml) dari kode di halaman ini.

- **Windows:** klik **Info selengkapnya**, lalu **Tetap jalankan**.
- **Android:** izinkan browser Anda memasang aplikasi. Jika ponsel Anda hanya menerima pengembang terverifikasi, [panduan](../GUIDE.md#android) (dalam bahasa Inggris) menjelaskan caranya.
- **Mac:** tutup peringatannya. Buka **Pengaturan Sistem**, masuk ke **Privasi & Keamanan**, gulir ke bawah, lalu klik **Tetap Buka**. Atau pasang dengan baris ini di Terminal:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude masih beta publik. Versi Windows paling banyak dipakai sejauh ini, sedangkan versi Mac dan Android lebih baru. [Beri tahu kami](https://github.com/imkindlabs/Taude/issues/new/choose) jika ada yang tidak berfungsi.

## Mengapa Taude

- **Satu aplikasi untuk mengobrol dan menulis kode.** Keduanya memakai model yang sama. Tidak ada yang dimulai ulang saat Anda beralih.
- **Ringan.** Aplikasi ini memerlukan memori 500 hingga 600 MB. [Sebuah pengujian](../../scripts/ram_test.py) gagal jika melebihi 1 GB. Memori untuk model dihitung terpisah.
- **Terkunci pada satu folder.** Di Kode, perintah berjalan dalam sandbox yang tidak dapat mengubah file di luar folder yang Anda buka. Fitur ini aktif sejak awal.
- **File sungguhan.** Minta dokumen Word, spreadsheet, slide, PDF, grafik, atau halaman web, dan hasilnya terbuka di samping chat.
- **Ponsel Anda ikut serta.** Setujui perintah dari sofa, periksa perubahan, atau jalankan model kecil langsung di ponsel secara offline. Saat Anda di luar rumah, ponsel terhubung ke komputer Anda lewat internet dengan enkripsi ujung ke ujung.
- **Model apa pun.** Unduh dari Hugging Face di dalam aplikasi, hubungkan llama.cpp, Ollama, atau vLLM, atau gunakan kunci dari OpenAI, Anthropic, Google, Mistral, DeepSeek, atau OpenRouter.
- **Gambar dengan kartu grafis Anda sendiri.** Buat gambar, ubah sebagian, perluas tepinya, atau perbesar.
- **Membacakan untuk Anda.** Suara alami yang dibuat di perangkat Anda membacakan respons selagi masih ditulis.

Masih ada lagi: GitHub, pencarian web, browser, terminal, dan SSH ke server Anda sendiri. Semuanya ada di [panduan](../GUIDE.md) (dalam bahasa Inggris).

## Tampilannya

**Kode.** Model 4B di laptop menemukan bug, memperbaikinya, lalu menjalankan pengujian lagi.

<img src="../images/code.webp" width="100%" alt="Code">

**Ponsel.** Setujui perintah, buka situs web yang dibuatnya, dan pilih komputer yang mengerjakannya.

<img src="../images/phone.webp" width="100%" alt="Android">

**Gambar.** Dibuat dengan kartu grafis laptop 8 GB, masing-masing sekitar 10 detik.

<img src="../images/images.webp" width="100%" alt="Images">

## Pertanyaan

**Apakah benar-benar gratis?** Ya. Model di komputer Anda sendiri tidak dikenai biaya. Dengan kunci API, perusahaan penyedia kunci yang menagih Anda, bukan kami.

**Apa yang keluar dari komputer saya?** Dengan model Anda sendiri, pesan tetap berada di komputer Anda, kecuali jika Anda mengizinkannya mencari di web. Dengan kunci API, pesan dikirim ke perusahaan penyedia kunci. Taude tidak memiliki server dan tidak mengumpulkan apa pun. Aplikasi ini menanyakan versi baru ke GitHub dan model ke Hugging Face.

**Model mana yang sebaiknya saya pilih?** Saat pertama kali dibuka, Taude menyarankan tiga model yang cocok dengan komputer Anda. Mulailah dari yang tengah.

**Apa yang dibutuhkan komputer saya?** Memori 8 GB, sebaiknya 16, dan ruang kosong 5 GB di luar model Anda. Model kecil berjalan tanpa kartu grafis. Dengan kunci API, laptop lama pun cukup.

## Sponsor

Taude gratis dan tidak memiliki investor. Dana sponsor akan dipakai untuk sertifikat yang menghilangkan peringatan di atas, toko aplikasi, dan perangkat pengujian.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Logo Anda</td>
<td width="240" align="center" height="90">Logo Anda</td>
<td width="240" align="center" height="90">Logo Anda</td>
<td width="240" align="center" height="90">Logo Anda</td>
</tr>
</table>

Ingin menjadi yang pertama? [Hubungi kami](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Ikut serta

**Suka Taude? Beri bintang.** Gratis, dan membantu orang lain menemukannya.

[Laporkan bug atau bagikan ide](https://github.com/imkindlabs/Taude/issues/new/choose), [perbaiki terjemahan](../../studio/frontend/src/i18n/locales), atau [bangun sendiri](../BUILD.md). Kontribusi Anda kami sambut. Berikutnya: alat pemrograman yang lebih kuat dan Linux.

## Lisensi dan kredit

Taude adalah perangkat lunak sumber terbuka berlisensi [GNU AGPL-3.0](../../COPYING). Jika Anda membagikan versi yang diubah atau menyediakannya melalui jaringan, Anda juga harus membagikan kode sumbernya. Sebagian file berlisensi [Apache 2.0](../../LICENSE), dan setiap file mencantumkannya.

Taude dibangun di atas [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta dari tim Unsloth AI, yang tidak membuat, mendukung, atau merekomendasikan Taude. Taude juga memakai [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts), dan [Supertonic](https://github.com/supertone-inc/supertonic). Lisensi suaranya tercantum di [panduan](../GUIDE.md#licences-of-the-voices).

Halaman ini diterjemahkan dari bahasa Inggris dan belum diperiksa oleh penutur asli. [Perbaikan](https://github.com/imkindlabs/Taude/issues/new/choose) sangat kami hargai.
