# Grammar — import và chuyển đổi

Bộ hiện hành và các lệnh dry-run nằm ở [README dữ liệu](../../../tools/mongo-json-importer/samples/grammar/README.md). Định dạng chung `{metadata, collections}`, UUID String, snake_case và Extended JSON. Không thêm field/schema hoặc sinh tiến độ người dùng để phục vụ seed.

Với DB mới, lệnh chung `.\tools\mongo-json-importer\import.ps1` tự nạp catalog này cùng Placement và các module khác; không cần chọn -File riêng. Các mẫu A1/counter cũ ở `samples/grammar/legacy/` có marker explicit-only nên không tham gia import mặc định.

## Namespace Grammar mới

Xác nhận Topic/Lesson/counter/progress/session/revision/unlock Grammar trống, đúng DB đích, sao lưu và dừng biên soạn. Không yêu cầu các module khác trống. Dry-run gói nội dung đã kèm revision/counter; chỉ Apply sau khi xem báo cáo. Generic importer không có transaction chung xuyên tất cả collection; lỗi giữa chừng phải đối chiếu trạng thái rồi mới tiếp tục. Không dùng replace/skip để che dữ liệu khác nhau.

Seed chuẩn gồm43 Topic/106 Lesson/468 khối/530 câu:39 Topic/99 Lesson Published,4 Topic/7 Lesson Draft-ready, progress rỗng. Bundle đã kèm99 revision theo khóa `<lessonId>:1` và1 counter (sequence44 vì có khoảng trống mã lịch sử), tổng249 document. Import một file là học được theo quyền cấp; không nạp counter riêng hay chạy lệnh xuất bản sau import. Không nạp cùng các mẫu A1 legacy/V2 cũ do mã có thể trùng nhưng ID khác.

## DB có dữ liệu legacy

Mặc định chỉ đọc:

```powershell
.\tools\mongo-json-importer\grammar-v2-migrate.ps1
```

Sau khi kiểm tra report, sao lưu, dừng ghi và được phép chuyển:

```powershell
.\tools\mongo-json-importer\grammar-v2-migrate.ps1 -TopicId '<ID từ report>' -Apply
```

Apply yêu cầu MIGRATE, kiểm tra lại source/hash/version/counter/order/child conflict, chuyển từng Topic trong transaction. Giữ ID/code, child version, draft/published, first_published_at, revisions/progress/session/audit; tăng parent edit token. Không tự sửa counter thấp hoặc nội dung xung đột. Topic đã chuyển thành công trước lỗi ở Topic sau vẫn giữ; chạy preflight mới để tiếp tục. ALREADY_V2 xác nhận cấu trúc, không xác nhận nội dung vẫn giống snapshot cũ.

Không migrate/import tự động khi khởi động app. Các mẫu A1 và ValidateGrammarSeed còn được giữ để kiểm tra tương thích legacy/V2; chúng không phải bundle nhập mặc định và không thay xác minh toàn bộ học liệu hiện hành.

Sau nạp mới: Admin mở `/admin/grammar` thấy39 Published/4 Draft-ready; học viên `/grammar` học được ngay theo quyền cấp. Học liệu mới tạo vẫn qua checklist → Sẵn sàng → xuất bản. Không ghi đè DB có lịch sử để ép trạng thái demo.

DB mới nhận trạng thái demo ngay trong bundle. Chỉ DB đã nạp bộ43/106 Nháp trước đây mới dùng [shared setup tùy chọn](../../../tools/mongo-json-importer/README.md#shared-placementgrammar-demo-state) để nâng qua Admin API; không import lại hoặc ghi đè status. Metadata giữ4 chủ đề Draft-ready,39 chủ đề Published. Seed demo không chứa audit giả hoặc lịch sử người học.
