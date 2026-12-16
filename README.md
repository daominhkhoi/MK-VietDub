# MK VietDub

App Android cá nhân: **tải video Facebook/TikTok** và **thuyết minh tiếng Việt** cho video tiếng Anh, Nhật, Trung. Mọi bước chạy ngay trên điện thoại, miễn phí, không cần mạng sau khi đã tải model (trừ khi tải video).

## Cài đặt

1. Vào mục **Releases** của repo, mở bản mới nhất, tải file `MK-VietDub-<phiên bản>-b<số build>.apk` về điện thoại.
2. Mở file để cài. Nếu máy hỏi, cho phép cài ứng dụng từ nguồn không xác định.
3. Bản mới cài đè lên bản cũ được, model đã tải vẫn giữ nguyên.

## Dùng lần đầu

Mở app, thẻ **Chuẩn bị lần đầu** hiện ra:
1. Bấm **Tải dữ liệu** (khoảng 500 MB, nên dùng Wi-Fi): nghe lời thoại, giọng đọc tiếng Việt và tiếng Anh, gói Google Dịch offline. Có thể thoát app, máy vẫn tải tiếp. Tải xong thẻ này tự ẩn.
2. Bấm **Cho phép chạy ngầm**. Trên máy Xiaomi/Poco nên vào thêm: Cài đặt > Ứng dụng > MK VietDub > Tiết kiệm pin > **Không hạn chế**.

## Cách dùng

Màn hình chính chỉ có một thẻ **Thuyết minh video**:
- **Video TikTok/Facebook:** bấm **Chia sẻ → MK VietDub** để tải video về máy, hoặc dán link rồi bấm **Chỉ tải**. Sau khi tải xong, video được chọn sẵn để bạn bấm **Bắt đầu thuyết minh** nếu muốn.
- **Video có sẵn trong máy:** bấm **Chọn video trong máy**, rồi **Bắt đầu thuyết minh**.
- Có thể tắt màn hình; tiến độ hiện trong app và trên thanh thông báo. Bấm **Dừng** để dừng.
- Bị ngắt giữa chừng (tắt app, hết pin…)? Mở lại, chọn đúng video, bấm **Bắt đầu thuyết minh**: app **làm tiếp** từ chỗ dở (hoặc bấm **Làm lại từ đầu**).
- Xong thì bấm **Xem video** / **Chia sẻ**. Video đã lưu có thể mở trong Thư viện của điện thoại.

## Kết quả

| File | Nơi lưu |
|---|---|
| Video thuyết minh `<tên>.thuyet-minh.mp4` | Thư viện, thư mục `Movies/MK-VietDub` |
| Video tải về từ TikTok/Facebook | `Movies/MK-VietDub` |
| Phụ đề tiếng Việt `.vi.srt` và song ngữ `.song-ngu.srt` | `Download/MK-VietDub` |
| Báo cáo thời gian `.bao-cao.txt` | `Download/MK-VietDub` |

## Cài đặt (nút **Cài đặt** góc trên)

- **Ngôn ngữ của video:** Tự nhận / Anh / Nhật / Trung. "Tự nhận" nghe 10 câu đầu rồi khóa ngôn ngữ đó cho cả video.
- **Âm lượng tiếng gốc** khi thuyết minh: 0–100% (mặc định 30%).
- **Tốc độ đọc:** Chậm / Vừa / Nhanh / Rất nhanh. Câu dài hơn khoảng trống còn được đọc nhanh thêm (tối đa 1,5 lần).
- App dùng 4 luồng CPU.

## Gặp lỗi

- App báo **lỗi**: bấm **Sao chép báo lỗi** rồi gửi cho người phát triển.
- App **văng**: mở lại, dòng "App vừa bị tắt bất thường" ở đầu màn hình có nút **Sao chép báo lỗi**.
- Facebook chỉ tải được **video công khai**.

## Cách hoạt động

1. **Nghe lời thoại:** Silero VAD tách đoạn có tiếng nói, SenseVoice nhận lời qua [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). Các đoạn bị cắt giữa câu được ghép lại.
2. **Dịch:** Google Dịch offline (ML Kit).
3. **Đọc thuyết minh:** giọng Piper vi_VN vais1000 (sherpa-onnx), có đọc số và ngày tháng; tự đọc nhanh hơn khi câu dài.
   - **Tên riêng:** video tiếng Anh đọc tên bằng giọng Mỹ (Piper en_US lessac); video tiếng Trung đổi tên pinyin sang âm Hán Việt theo chữ Hán trong câu gốc (bảng [`hanviet.tsv`](tools/hanviet/README.md)); video tiếng Nhật đọc tên romaji theo từng âm kiểu Việt ("Yamada" → "da ma đa").
4. **Ghép video:** trộn giọng đọc với tiếng gốc, mã hóa AAC, ghép với hình gốc (không mã hóa lại hình nên nhanh và giữ chất lượng).
5. **Tải video:** [yt-dlp](https://github.com/yt-dlp/yt-dlp) qua [youtubedl-android](https://github.com/yausername/youtubedl-android), tự cập nhật tối đa 1 lần/ngày.

## Phát triển

- Phiên bản ghi trong `version.properties` (MAJOR.MINOR.PATCH); lịch sử thay đổi trong `CHANGELOG.md`.
- Mỗi lần đẩy code lên `main`, GitHub Actions:
  - chạy kiểm thử đơn vị (`testReleaseUnitTest`) rồi build APK arm64 và đăng lên Releases;
  - chạy kiểm thử trên **máy ảo Android** (x86_64, Android 15): trọn quy trình trên video mẫu tiếng Anh, làm tiếp video dở dang, ghép video, khởi động yt-dlp.
- Khóa ký APK: nếu repo có secret `MK_KEYSTORE_B64` (file .jks mã hóa base64) và `MK_KEYSTORE_PASSWORD` thì dùng khóa đó. Nếu không, CI tự tạo khóa và giữ trong cache của GitHub Actions; cache bị xóa nếu 7 ngày liền không build, khi đó phải gỡ app cũ trước khi cài bản mới.

### Model (app tự tải)

| Model | Nguồn |
|---|---|
| Silero VAD | sherpa-onnx releases (asr-models) |
| SenseVoice int8 | huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17 |
| Giọng Piper vi_VN vais1000, lexicon-vi, vietnamese-tn | sherpa-onnx releases (tts-models) |
| Google Dịch offline (vi, ja, zh) | ML Kit tự tải |

## Cập nhật trong ứng dụng

Repo private cần [fine-grained token của GitHub](https://github.com/settings/personal-access-tokens/new). Chọn chủ sở hữu `daominhkhoi`, chỉ chọn repo `MK-VietDub`, và cấp **Contents: Read-only**. Dán token vào mục **Cập nhật ứng dụng**, bấm **Kiểm tra cập nhật** rồi bấm **Cập nhật** nếu có bản mới. Token chỉ dùng trong phiên mở màn hình.

Lần đầu cập nhật, Android có thể yêu cầu cho phép MK VietDub cài ứng dụng từ nguồn này. Quay lại app, bấm **Cập nhật** và xác nhận cài đặt. Sau khi cài xong, app tự dọn APK mà nó đã tải. APK tải thủ công trong trình duyệt vẫn nằm trong thư mục Tải xuống.
