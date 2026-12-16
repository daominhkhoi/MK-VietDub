# MK VietDub

App Android cá nhân: tải video Facebook/TikTok và thuyết minh tiếng Việt, xử lý hoàn toàn trên điện thoại (không cần mạng sau khi tải model).

## Cách hoạt động

Chạy ngầm (foreground service), hiện tiến độ trên thanh thông báo:

1. **Nghe lời thoại**: Silero VAD tách đoạn có tiếng nói, SenseVoice nhận lời (Anh, Nhật, Trung, Hàn, Quảng Đông) qua [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
2. **Dịch sang tiếng Việt**: Google Dịch offline (ML Kit).
3. **Đọc thuyết minh**: giọng Piper vi_VN vais1000 (sherpa-onnx), tự đọc nhanh hơn khi câu dài (tối đa 1,5 lần).
4. **Ghép video**: trộn giọng đọc với tiếng gốc (giữ 30%), mã hóa AAC, ghép với hình gốc (không mã hóa lại hình).

Kết quả:

- `Movies/MK-VietDub/<tên video>.thuyet-minh.mp4`: video thuyết minh
- `Download/MK-VietDub/<tên video>.vi.srt` và `.song-ngu.srt`: phụ đề
- `Download/MK-VietDub/<tên video>.bao-cao.txt`: thời gian từng bước

Lịch sử phiên bản: xem `CHANGELOG.md`.

## Build

Mỗi lần đẩy code lên nhánh `main`, GitHub Actions tự build APK (chỉ cho chip arm64) và đăng ở mục **Releases**.

- Mỗi lần build đều chạy kiểm thử tự động (`testReleaseUnitTest`) trước khi đóng gói APK.
- sherpa-onnx dùng file AAR bản `2.0.4`, tải trong bước build.
- Khóa ký APK: nếu repo có secret `MK_KEYSTORE_B64` (file .jks mã hóa base64) và `MK_KEYSTORE_PASSWORD` thì dùng khóa đó; nếu không, CI tự tạo khóa và giữ trong cache của GitHub Actions (cache bị xóa nếu 7 ngày không build).

## Model (app tự tải ở lần đầu, khoảng 420 MB)

| Model | Nguồn |
|---|---|
| Silero VAD | sherpa-onnx releases (asr-models) |
| SenseVoice int8 | huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17 |
| Giọng Piper vi_VN vais1000, lexicon-vi, vietnamese-tn | sherpa-onnx releases (tts-models) |
| Google Dịch offline (vi, ja, zh) | ML Kit tự tải |
