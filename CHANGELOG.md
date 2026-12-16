# Nhật ký thay đổi

Phiên bản theo kiểu `MAJOR.MINOR.PATCH` (ghi trong `version.properties`).
Mỗi bản build trên GitHub có thêm số build, ví dụ `0.2.0-b5`.

## 0.2.0
- Đổi bộ dịch sang **Google Dịch offline (ML Kit)**: nhanh hơn rất nhiều so với HY-MT, mỗi gói ngôn ngữ khoảng 30 MB.
- Bỏ model HY-MT (1,1 GB) và thư viện llama.cpp; app tự xóa file model cũ trên máy.
- Bỏ tùy chọn "dịch có ngữ cảnh" (Google Dịch offline dịch từng câu).
- Thêm kiểm thử tự động (đổi tần số âm thanh, định dạng phụ đề) chạy mỗi lần build.

## 0.1.x (bản thử đo tốc độ)
- 0.1.4: Sửa lỗi văng app trên Android 15+ khi bắt đầu chạy ngầm (ServiceCompat lọc mất loại dịch vụ `mediaProcessing`).
- 0.1.3: Thêm chẩn đoán lỗi: ghi từng bước, báo lỗi lần trước kể cả lỗi native.
- 0.1.2: Bản đầu tiên: nghe lời thoại (SenseVoice) + dịch (HY-MT 1.5) chạy ngầm, xuất phụ đề .srt.
