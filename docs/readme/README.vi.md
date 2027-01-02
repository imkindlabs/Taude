<p align="center">
  <a href="https://github.com/imkindlabs/Taude/releases/latest"><img src="../images/banner.webp" width="100%" alt="Taude"></a>
</p>

<h3 align="center">Trò chuyện và viết mã với AI mở, không kiểm duyệt ngay trên máy tính của bạn. Và cả trên điện thoại.</h3>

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
  <a href="README.id.md">Bahasa Indonesia</a> ·
  <strong>Tiếng Việt</strong>
</p>

<img src="../images/demo.webp" width="100%" alt="Bản ghi thực tế: Qwen3.5 4B trên laptop có card đồ họa 8 GB. 22 giây viết trang web đã được tua nhanh.">
<p align="center">Bản ghi thực tế: Qwen3.5 4B trên laptop có card đồ họa 8 GB. 22 giây viết trang web đã được tua nhanh.</p>

**Taude** là ứng dụng miễn phí, mã nguồn mở dành cho các mô hình AI. Ứng dụng chạy các mô hình mở như Qwen và Gemma trên chính phần cứng của bạn, không cần tài khoản và không qua máy chủ trung gian. Bạn cũng có thể thêm khóa API để dùng bất kỳ mô hình lớn nào. Trò chuyện và Mã dùng chung một ứng dụng và một mô hình đang chạy, và điện thoại của bạn cũng tham gia.

Mọi thứ bắt đầu từ một vấn đề đơn giản: một mô hình lớn không kiểm duyệt chiếm gần hết bộ nhớ của máy tính xách tay, còn các ứng dụng để dùng nó lại đòi nốt phần còn lại. Vì vậy bản thân Taude luôn dưới 1 GB, có những tính năng bạn đã quen từ các ứng dụng AI lớn và đi kèm một ứng dụng đầy đủ cho điện thoại. Chạy mô hình nào là do bạn quyết định. Taude không thêm bộ lọc nào của riêng mình.

## Tải xuống

<table>
<tr>
<td width="320" align="center"><br><strong>Windows</strong><br>Windows 11<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Windows.exe"><img src="https://img.shields.io/badge/T%E1%BA%A3i%20xu%E1%BB%91ng-CC4B45?style=for-the-badge" alt="Tải xuống" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Mac</strong><br>Chip Apple hoặc Intel<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg"><img src="https://img.shields.io/badge/T%E1%BA%A3i%20xu%E1%BB%91ng-CC4B45?style=for-the-badge" alt="Tải xuống" height="32"></a><br><br></td>
<td width="320" align="center"><br><strong>Android</strong><br>Android 9 trở lên<br><br><a href="https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Android.apk"><img src="https://img.shields.io/badge/T%E1%BA%A3i%20xu%E1%BB%91ng-CC4B45?style=for-the-badge" alt="Tải xuống" height="32"></a><br><br></td>
</tr>
</table>

Trên máy tính, mở tệp rồi nhấp vào **Bắt đầu**. Taude sẽ tải những thành phần cần thiết, mất vài phút. Bản cập nhật không bao giờ làm gián đoạn bạn: một chấm nhỏ trên biểu tượng bánh răng cho biết có phiên bản mới, và bạn cài đặt trong phần cài đặt bất cứ khi nào muốn.

<details>
<summary><strong>Windows, macOS hoặc Android hiện cảnh báo?</strong></summary>
<br>

Điều này là bình thường. Chứng chỉ tốn tiền mỗi năm còn Taude thì miễn phí, nên hệ thống của bạn chưa biết đến ứng dụng. Mọi thứ đều được dựng [công khai](../../.github/workflows/release.yml) từ mã nguồn trên trang này.

- **Windows:** nhấp vào **Thông tin thêm**, rồi **Vẫn chạy**.
- **Android:** cho phép trình duyệt cài đặt ứng dụng. Nếu điện thoại chỉ chấp nhận nhà phát triển đã xác minh, [hướng dẫn](../GUIDE.md#android) (tiếng Anh) sẽ chỉ cách làm.
- **Mac:** đóng cảnh báo. Mở **Cài đặt hệ thống**, vào **Quyền riêng tư & Bảo mật**, cuộn xuống và bấm vào **Vẫn mở**. Hoặc cài đặt bằng dòng lệnh này trong Terminal:

```bash
curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
```

</details>

> [!NOTE]
> Taude đang ở giai đoạn beta công khai. Bản Windows được dùng nhiều nhất, còn bản Mac và Android mới hơn. Hãy [cho chúng tôi biết](https://github.com/imkindlabs/Taude/issues/new/choose) nếu có gì không hoạt động.

## Vì sao chọn Taude

- **Một ứng dụng cho cả trò chuyện và viết mã.** Cả hai dùng chung mô hình đang chạy. Chuyển qua lại không khởi động lại gì cả.
- **Nhẹ.** Ứng dụng cần 500 đến 600 MB bộ nhớ. [Một bài kiểm thử](../../scripts/ram_test.py) sẽ báo lỗi nếu vượt quá 1 GB. Bộ nhớ cho mô hình được tính riêng.
- **Giới hạn trong một thư mục.** Trong phần Mã, lệnh chạy trong sandbox và không thể thay đổi tệp bên ngoài thư mục bạn đã mở. Tính năng này được bật sẵn.
- **Tệp thật.** Hãy yêu cầu tài liệu Word, bảng tính, bản trình chiếu, PDF, biểu đồ hoặc trang web, kết quả sẽ mở ngay cạnh cuộc trò chuyện.
- **Điện thoại cũng tham gia.** Duyệt lệnh ngay từ ghế sofa, xem các thay đổi hoặc chạy một mô hình nhỏ trên chính điện thoại, không cần mạng. Khi bạn ra ngoài, điện thoại kết nối với máy tính của bạn qua internet, được mã hóa đầu cuối.
- **Mô hình nào cũng được.** Tải từ Hugging Face ngay trong ứng dụng, kết nối llama.cpp, Ollama hoặc vLLM, hoặc dùng khóa của OpenAI, Anthropic, Google, Mistral, DeepSeek hay OpenRouter.
- **Tạo ảnh bằng card đồ họa của bạn.** Tạo ảnh, sửa một phần, mở rộng viền hoặc phóng to.
- **Đọc cho bạn nghe.** Giọng nói tự nhiên được tạo trên thiết bị của bạn đọc câu trả lời ngay khi đang được viết.

Còn nhiều hơn nữa: GitHub, tìm kiếm web, trình duyệt, terminal, SSH đến máy chủ của bạn. Tất cả đều có trong [hướng dẫn](../GUIDE.md) (tiếng Anh).

## Giao diện

**Mã.** Một mô hình 4B trên laptop tìm ra lỗi, sửa lỗi và chạy lại kiểm thử.

<img src="../images/code.webp" width="100%" alt="Code">

**Điện thoại.** Duyệt lệnh, mở trang web vừa tạo và chọn máy tính sẽ thực hiện công việc.

<img src="../images/phone.webp" width="100%" alt="Android">

**Ảnh.** Được tạo bằng card đồ họa laptop 8 GB, mỗi ảnh khoảng 10 giây.

<img src="../images/images.webp" width="100%" alt="Images">

## Câu hỏi

**Có thật sự miễn phí không?** Có. Chạy mô hình trên máy tính của bạn không tốn phí. Nếu dùng khóa API, công ty cung cấp khóa sẽ tính phí, không phải chúng tôi.

**Dữ liệu nào rời khỏi máy tính của tôi?** Với mô hình của riêng bạn, tin nhắn ở lại trên máy tính, trừ khi bạn cho phép tìm kiếm trên web. Với khóa API, tin nhắn được gửi đến công ty cung cấp khóa. Taude không có máy chủ và không thu thập gì. Ứng dụng chỉ hỏi GitHub về phiên bản mới và Hugging Face về mô hình.

**Tôi nên chọn mô hình nào?** Ở lần mở đầu tiên, Taude gợi ý ba mô hình phù hợp với máy tính của bạn. Hãy bắt đầu với mô hình ở giữa.

**Máy tính của tôi cần gì?** Bộ nhớ 8 GB, tốt hơn là 16, và 5 GB dung lượng trống chưa kể các mô hình. Mô hình nhỏ chạy được mà không cần card đồ họa. Với khóa API, một chiếc laptop cũ là đủ.

## Nhà tài trợ

Taude miễn phí và không có nhà đầu tư. Tiền tài trợ sẽ dùng cho các chứng chỉ giúp xóa bỏ cảnh báo ở trên, cho các cửa hàng ứng dụng và thiết bị kiểm thử.

<!-- One cell for each sponsor: a link around a logo, at most 48 pixels high. -->
<table>
<tr>
<td width="240" align="center" height="90">Logo của bạn</td>
<td width="240" align="center" height="90">Logo của bạn</td>
<td width="240" align="center" height="90">Logo của bạn</td>
<td width="240" align="center" height="90">Logo của bạn</td>
</tr>
</table>

Bạn muốn là nhà tài trợ đầu tiên? [Viết cho chúng tôi](https://github.com/imkindlabs/Taude/issues/new?title=Sponsor&body=This%20page%20is%20public.%20Please%20leave%20only%20an%20email%20address%20or%20a%20link%20where%20we%20can%20reach%20you%2C%20and%20no%20prices%20or%20other%20details.%20We%20will%20write%20to%20you%20there.%0A%0AReach%20me%20at%3A%20).

## Tham gia

**Bạn thích Taude? Hãy tặng một ngôi sao.** Việc này miễn phí và giúp người khác tìm thấy ứng dụng.

[Báo lỗi hoặc chia sẻ ý tưởng](https://github.com/imkindlabs/Taude/issues/new/choose), [sửa bản dịch](../../studio/frontend/src/i18n/locales) hoặc [tự dựng ứng dụng](../BUILD.md). Chúng tôi hoan nghênh mọi đóng góp. Sắp tới: công cụ viết mã mạnh hơn và Linux.

## Giấy phép và ghi công

Taude là mã nguồn mở theo [GNU AGPL-3.0](../../COPYING). Nếu bạn chia sẻ phiên bản đã sửa đổi hoặc cung cấp nó qua mạng, bạn cũng phải chia sẻ mã nguồn của phiên bản đó. Một số tệp dùng [Apache 2.0](../../LICENSE), mỗi tệp đều ghi rõ.

Taude được xây dựng trên [Unsloth](https://github.com/unslothai/unsloth) 0.1.942-beta của nhóm Unsloth AI, nhóm này không phát triển, hỗ trợ hay bảo chứng cho Taude. Ứng dụng cũng dùng [llama.cpp](https://github.com/ggml-org/llama.cpp), [Tauri](https://github.com/tauri-apps/tauri), [assistant-ui](https://github.com/assistant-ui/assistant-ui), [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), [Space Grotesk](https://github.com/floriankarsten/space-grotesk), [Pocket TTS](https://github.com/kyutai-labs/pocket-tts) và [Supertonic](https://github.com/supertone-inc/supertonic). [Hướng dẫn](../GUIDE.md#licences-of-the-voices) liệt kê giấy phép của các giọng nói.

Trang này được dịch từ tiếng Anh và chưa được người bản ngữ kiểm tra. Rất hoan nghênh [các chỉnh sửa](https://github.com/imkindlabs/Taude/issues/new/choose).
