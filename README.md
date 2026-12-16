# MK VietDub

App Android cá nhân: tải video Facebook/TikTok và thuyết minh tiếng Việt, xử lý hoàn toàn trên điện thoại (không cần mạng sau khi tải model).

## Giai đoạn hiện tại: bản thử đo tốc độ

Bản thử chỉ làm 2 bước, chạy ngầm và hiện tiến độ trên thanh thông báo:

1. **Nghe lời thoại**: Silero VAD tách đoạn có tiếng nói, SenseVoice nhận lời (Anh, Nhật, Trung, Hàn, Quảng Đông) qua [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
2. **Dịch sang tiếng Việt**: model HY-MT 1.5 1.8B (bản Q4_K_M) của Tencent chạy bằng [llama.cpp](https://github.com/ggml-org/llama.cpp), có thể kèm 2 câu trước làm ngữ cảnh.

Kết quả lưu vào `Download/MK-VietDub/`:

- `<tên video>.vi.srt`: phụ đề tiếng Việt
- `<tên video>.song-ngu.srt`: phụ đề song ngữ để so bản dịch
- `<tên video>.bao-cao.txt`: thời gian từng bước, ước tính cho video 1h40

## Build

Mỗi lần đẩy code lên nhánh `main`, GitHub Actions tự build APK (chỉ cho chip arm64) và đăng ở mục **Releases**.

- llama.cpp được ghim ở bản `b13381` và tải tự động khi build (xem `app/src/main/cpp/CMakeLists.txt`).
- sherpa-onnx dùng file AAR bản `2.0.4`, tải trong bước build.
- Khóa ký APK: nếu repo có secret `MK_KEYSTORE_B64` (file .jks mã hóa base64) và `MK_KEYSTORE_PASSWORD` thì dùng khóa đó; nếu không, CI tự tạo khóa và giữ trong cache của GitHub Actions (cache bị xóa nếu 7 ngày không build).

## Model (app tự tải ở lần đầu, khoảng 1,4 GB)

| Model | Nguồn |
|---|---|
| Silero VAD | sherpa-onnx releases |
| SenseVoice int8 | huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17 |
| HY-MT1.5-1.8B-Q4_K_M.gguf | huggingface.co/tencent/HY-MT1.5-1.8B-GGUF |
