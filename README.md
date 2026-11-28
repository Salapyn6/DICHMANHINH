# Dịch Màn Hình (APK Android)

Dịch chữ trên màn hình sang tiếng Việt: Trung giản thể, Anh, Hàn, Nhật, Thái.

## Tạo file APK bằng GitHub (không cần Android Studio)
1. Đăng nhập https://github.com → New repository → đặt tên `DichManHinh` → Create.
2. Bấm "uploading an existing file", kéo THẢ TOÀN BỘ nội dung đã giải nén (cả thư mục
   `.github`, `app`, các file `.kts`, `gradle.properties`...) → Commit changes.
   Lưu ý: thư mục ẩn `.github` phải được tải lên (nếu không thấy, dùng GitHub Desktop hoặc git).
3. Vào tab **Actions** → "Build APK" tự chạy (5–10 phút). Nếu không, chọn Run workflow.
4. Chạy xong, bấm vào lần chạy → cuối trang, mục **Artifacts** → tải `DichManHinh-apk` → giải nén ra `app-release.apk`.
5. Chép APK sang điện thoại, mở lên cài (cho phép "cài từ nguồn không xác định").

## Dùng
1. Mở app → Bước 1 (cấp quyền hiển thị trên ứng dụng khác).
2. Bước 2 (tải gói ngôn ngữ, cần mạng, làm 1 lần; sau đó dùng offline).
3. Bước 3 (bật nút dịch nổi) → cho phép chụp màn hình.
4. Mở app cần dịch → chạm nút tròn "Dịch". Chạm lại để ẩn bản dịch. Kéo nút để đổi vị trí.
