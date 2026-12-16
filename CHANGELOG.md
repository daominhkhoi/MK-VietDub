# Nhật ký thay đổi

Phiên bản theo kiểu `MAJOR.MINOR.PATCH` (ghi trong `version.properties`).
Mỗi bản build trên GitHub có thêm số build, ví dụ `0.2.0-b5`.

## 1.3.1
- Khôi phục lớp MkApp để sửa lỗi văng ngay khi mở ứng dụng. Nếu đang dùng 1.2.0 hoặc 1.3.0, tải APK và cài đè trực tiếp.

## 1.3.0
- Tự kiểm tra GitHub Releases khi mở ứng dụng. Bấm **Cập nhật** để tải và cài bản mới, không cần token.

## 1.2.0
- Thay mục sao chép báo lỗi bằng kiểm tra và cài đặt bản mới từ GitHub Releases.
- APK cập nhật lưu tạm trong app và được dọn sau khi cài thành công.

## 1.1.1
- Bỏ mục **Video đã làm**. Kết quả vẫn lưu vào Thư viện của điện thoại.
- Link TikTok/Facebook chỉ tải video về máy. Dùng **Bắt đầu thuyết minh** để thuyết minh video đã chọn.

## 1.1.0
- **Đọc đúng tên riêng.** Trước đây giọng Việt bỏ qua (không đọc) mọi từ không có trong bảng phát âm, nên tên như "Yamada", "John" bị nuốt mất. Giờ:
  - Video **tiếng Anh**: tên và từ tiếng Anh còn giữ trong bản dịch được đọc bằng **giọng Mỹ** (Piper en_US lessac), phần còn lại vẫn giọng Việt, nối liền trong câu.
  - Video **tiếng Trung**: tên pinyin ("Zhang Wei") được đổi sang **âm Hán Việt** ("Trương Vĩ") dựa vào chữ Hán trong câu gốc; đổi cả trong phụ đề.
  - Video **tiếng Nhật**: tên romaji đọc theo từng âm kiểu Việt ("Yamada" → "da ma đa", "Tokyo" → "tô ki ô"); phụ đề giữ nguyên chữ gốc.
  - Tên nước ngoài không có trong từ điển tiếng Anh thì đọc thử theo âm Việt ("Elon" → "ê lôn").
- Dữ liệu tải thêm khoảng 73 MB (giọng Mỹ + cách đọc tiếng Anh). Sau khi cập nhật, bấm **Tải dữ liệu** một lần.
- Báo cáo thời gian ghi thêm số câu có tên riêng.
- Kiểm thử mới: đổi romaji, đổi Hán Việt, chia giọng đọc, nối/đổi tần số giọng.

## 1.0.2
- **Giao diện gọn lại**: màn hình chính chỉ còn thẻ **Thuyết minh video** (dán link → "Tải & thuyết minh" / "Chỉ tải", hoặc "Chọn video trong máy"), tiến độ, và danh sách **Video đã làm**.
- Thẻ **Chuẩn bị lần đầu** (tải dữ liệu, cho phép chạy ngầm) tự ẩn khi đã xong.
- Cài đặt (ngôn ngữ, âm lượng tiếng gốc, tốc độ đọc) chuyển vào nút **Cài đặt** góc trên. Bỏ chọn số luồng CPU (dùng 4).
- Bỏ khỏi màn hình: danh sách câu vừa dịch, báo cáo thời gian, nhật ký, chi tiết từng model, hướng dẫn. Hướng dẫn xem ở README trên GitHub; báo cáo thời gian vẫn lưu file `.bao-cao.txt`.

## 1.0.1
- **Khóa ngôn ngữ cho cả video** khi để "Tự nhận": app nghe 10 câu đầu, chọn ngôn ngữ nói nhiều nhất (theo thời lượng) rồi dùng cho cả video; 10 câu đầu được nghe lại theo ngôn ngữ đã chốt. Hết cảnh video tiếng Anh có câu ngắn bị nhận nhầm sang tiếng Nhật (phản hồi khi test trên Poco X8 Pro).
- Màn hình hiện "Ngôn ngữ chính của video".
- Kiểm thử mới: chọn ngôn ngữ chính.

## 1.0.0 – bản chính thức đầu tiên
Tính năng:
- Tải video Facebook/TikTok (dán link hoặc Chia sẻ thẳng từ app TikTok/Facebook), lưu vào Thư viện.
- Thuyết minh tiếng Việt cho video tiếng Anh, Nhật, Trung (và Hàn, Quảng Đông): nghe lời thoại → dịch bằng Google Dịch offline → đọc bằng giọng Piper → ghép ra video mới, giữ tiếng gốc nhỏ bên dưới.
- Chạy ngầm khi tắt màn hình, báo tiến độ trên thanh thông báo, làm tiếp khi bị ngắt.
- Phụ đề tiếng Việt và song ngữ (.srt), báo cáo thời gian từng bước.
- Danh sách video đã làm; cài đặt âm lượng tiếng gốc, tốc độ đọc, ngôn ngữ, số luồng CPU.
- Tự ghi lỗi (kể cả khi văng app) để sao chép gửi đi.

Chất lượng:
- Mỗi lần build: kiểm thử đơn vị + 5 kiểm thử trên máy ảo Android 15 (trọn quy trình thuyết minh, làm tiếp video dở dang, ghép video, khởi động yt-dlp, tải video bằng yt-dlp).
- Bản phát hành từ 1.0.0 không còn đánh dấu "thử nghiệm" trên GitHub.

## 0.9.1
- Sửa kiểm thử tải video: máy chủ web thử nghiệm làm văng tiến trình kiểm thử khi yt-dlp đóng kết nối sớm (lỗi của bài kiểm thử, không phải của app).

## 0.9.0 (bản ứng viên phát hành)
- Kiểm thử mới trên máy ảo: tải video bằng yt-dlp từ máy chủ web chạy ngay trên máy ảo, lưu vào Thư viện và đọc lại được (kiểm tra cả bộ tải lẫn bước lưu video).
- Tổng cộng 5 kiểm thử trên máy ảo + các kiểm thử đơn vị chạy mỗi lần build.

## 0.8.0
- Giao diện gọn hơn: khi đã tải đủ model chỉ hiện 1 dòng "Đã tải đủ model" (bấm Chi tiết để xem); nhật ký các bước ẩn đi, chỉ hiện khi bấm xem hoặc khi có lỗi, có nút Sao chép.
- Kiểm thử mới trên máy ảo: video đã nghe + dịch từ lần trước thì chạy lại phải bỏ qua 2 bước đó, làm tiếp và xóa tiến độ khi xong.
- README viết lại thành hướng dẫn sử dụng đầy đủ.
- Từ bản 1.0.0, bản phát hành trên GitHub không còn đánh dấu "thử nghiệm".

## 0.7.0
- **Dịch sát nghĩa hơn**: ghép các đoạn bị cắt giữa câu (người nói ngập ngừng) thành câu trọn vẹn trước khi dịch và đọc.
- Bấm thông báo "Đã xong" thì mở luôn video thuyết minh.
- Lỗi tải video được giải thích dễ hiểu (video cần đăng nhập, link không hỗ trợ, mất mạng...).
- Thêm mục "Hướng dẫn nhanh" trong app.
- Giảm số lần kiểm tra gói Google Dịch (5 giây/lần) cho đỡ tốn pin.
- Kiểm thử trên máy ảo (từ 0.6.0) đã chạy qua toàn bộ quy trình: nghe → dịch → đọc → ghép video.

## 0.6.0
- **Làm tiếp khi bị ngắt**: tiến độ của từng video được lưu sau bước nghe, bước dịch và cứ mỗi 10 câu đọc. Chạy lại cùng video thì app bỏ qua phần đã xong. Có nút "Làm lại từ đầu".
- **Kiểm tra dung lượng trống** trước khi chạy (cần khoảng 1,2 lần dung lượng video + 300 MB).
- **Danh sách video đã thuyết minh**: xem, chia sẻ, bỏ khỏi danh sách.
- **Cài đặt**: âm lượng tiếng gốc (0–100%, mặc định 30%) và tốc độ đọc (Chậm / Vừa / Nhanh / Rất nhanh).
- CI: dọn ổ đĩa và dùng 4 nhân cho máy ảo kiểm thử (lần trước máy ảo không khởi động được vì thiếu chỗ).
- Kiểm thử mới: lưu/đọc tiến độ, danh sách video đã làm.

## 0.5.0
- **Kiểm thử tự động trên máy ảo Android** (x86_64, Android 15) mỗi lần đẩy code:
  - Chạy trọn quy trình trên video mẫu có lời nói tiếng Anh: nghe → dịch → đọc thuyết minh → ghép video.
  - Kiểm tra riêng bước ghép video (trộn tiếng, mã hóa AAC, ghép hình).
  - Kiểm tra bộ tải yt-dlp khởi động được.
- Bản debug có thêm thư viện x86_64 để chạy trên máy ảo (bản phát hành vẫn chỉ arm64).

## 0.4.0
- **Tải video Facebook/TikTok** bằng yt-dlp chạy trên máy: dán link, hoặc bấm Chia sẻ trong app TikTok/Facebook rồi chọn MK VietDub (app tự tải ngay).
- Tùy chọn "Tải xong thì thuyết minh luôn" (mặc định bật).
- Video tải về được lưu vào Thư viện (Movies/MK-VietDub) và được chọn sẵn để thuyết minh.
- Bộ tải yt-dlp tự cập nhật tối đa 1 lần/ngày vì Facebook/TikTok hay đổi cách chặn tải.
- Nút Dừng trên thanh thông báo dừng được cả lúc đang tải.

## 0.3.0
- **Thuyết minh tiếng Việt**: đọc bản dịch bằng giọng Piper (vi_VN vais1000) chạy ngay trên máy, có đọc số và ngày tháng.
- Câu đọc dài hơn khoảng trống thì đọc nhanh hơn (tối đa 1,5 lần); nếu vẫn dài thì lấn sang khoảng lặng phía sau, không đè lên câu khác.
- Tiếng gốc được giữ nhỏ bên dưới (30%).
- **Xuất video mới** vào Thư viện (Movies/MK-VietDub): chép nguyên hình gốc, chỉ thay âm thanh, nên nhanh và giữ chất lượng.
- Nút "Xem video" và "Chia sẻ" sau khi xong.
- Phụ đề được lưu ngay sau bước dịch, lỡ bước sau lỗi vẫn có phụ đề.
- Kiểm thử mới: canh thời gian giọng đọc, trộn âm thanh, rãnh giọng đọc, giải nén an toàn.

## 0.2.0
- Đổi bộ dịch sang **Google Dịch offline (ML Kit)**: nhanh hơn rất nhiều so với HY-MT, mỗi gói ngôn ngữ khoảng 30 MB.
- Bỏ model HY-MT (1,1 GB) và thư viện llama.cpp; app tự xóa file model cũ trên máy.
- Bỏ tùy chọn "dịch có ngữ cảnh" (Google Dịch offline dịch từng câu).
- Thêm kiểm thử tự động (đổi tần số âm thanh, định dạng phụ đề) chạy mỗi lần build.

## 0.1.x (bản thử đo tốc độ)
- 0.1.4: Sửa lỗi văng app trên Android 15+ khi bắt đầu chạy ngầm (ServiceCompat lọc mất loại dịch vụ `mediaProcessing`).
- 0.1.3: Thêm chẩn đoán lỗi: ghi từng bước, báo lỗi lần trước kể cả lỗi native.
- 0.1.2: Bản đầu tiên: nghe lời thoại (SenseVoice) + dịch (HY-MT 1.5) chạy ngầm, xuất phụ đề .srt.
