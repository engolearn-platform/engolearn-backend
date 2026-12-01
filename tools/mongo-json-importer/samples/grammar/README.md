# Grammar A1–B2 — dữ liệu dùng chung theo importer của nhóm

Bộ chuẩn hiện tại: `grammar-cefr-a1-b2.v2.importer.json`, cấu trúc `{metadata, collections}`. Ba collection nghiệp vụ: grammar_topics (43), grammar_lessons (106), grammar_lesson_progress (0). Kèm hai collection kỹ thuật đã có trong BE: grammar_published_revisions (99) và grammar_counters (1), tổng 249 document. Tổng 468 khối/530 câu; UUID String ổn định, snake_case, Date/Long theo Extended JSON. Không chứa progress/session/tài khoản cá nhân. BE cần Grammar V2 trên nhánh hiện tại.

Trạng thái demo có sẵn:39 chủ đề/99 bài Published,4 chủ đề/7 bài Draft-ready (mỗi cấp một chủ đề). Import xong là học được theo quyền cấp; không cần chạy lệnh xuất bản. Mỗi bài Published có snapshot và revision ổn định `<lessonId>:1` theo quy ước BE. Đây là snapshot demo được đóng gói từ học liệu repo, không giả lập audit của một quản trị viên. Không Apply lại bộ này lên DB đã có Grammar. [Nguồn từng bài](../../../../docs/technical/grammar/grammar-coverage-sources.md) và [roadmap hiện hành](../../../../docs/technical/grammar/grammar-cefr-roadmap.md).

## Thành viên khác nạp vào MongoDB dev

Chạy từ repo BE, bật MongoDB replica set và cấu hình `.env` theo [importer chung](../../README.md). Chỉ nạp vào namespace Grammar trống: chưa có Topic/Lesson/counter/progress/session/revision/unlock Grammar cần giữ. Không yêu cầu các module khác trống và không reset DB nhóm.

1. Kiểm tra DB đích/sao lưu và chạy preflight phân loại DB (nếu trả `LEGACY` hoặc `MIXED`, dừng lại ngay, không replace hay dùng skip để che xung đột):

```powershell
.\tools\mongo-json-importer\preflight-placement-grammar-catalog.ps1 -Modules grammar
```

2. Trong `.env` importer: `MONGO_IMPORT_OBJECT_ID_FIELDS=none`, `MONGO_IMPORT_CONFLICT_POLICY=fail`, `MONGO_IMPORT_CONTINUE_ON_ERROR=false`; chạy DryRun một file bên dưới.
3. Chỉ bỏ -DryRun khi đã xác nhận namespace `EMPTY`. Tool có bước IMPORT. Không dùng replace. Importer không phải transaction liên collection; nếu lỗi giữa chừng phải đối chiếu trước khi tiếp tục. Sau import chạy lại preflight để xác nhận `CANONICAL`.
4. Counter đã nằm trong bundle, sequence=44 vì có khoảng trống mã lịch sử; không nhập file counter bootstrap riêng hoặc hạ counter đang dùng.

```powershell
.\tools\mongo-json-importer\import.ps1 -File .\tools\mongo-json-importer\samples\grammar\grammar-cefr-a1-b2.v2.importer.json -DryRun
```

Bundle gồm 249 document (43 Topic +106 Lesson +99 revision +1 counter); progress rỗng. Không đổi UUID thành ObjectId. Bundle hiện hành được import mặc định cùng data nhóm bằng `.\tools\mongo-json-importer\import.ps1`; lệnh `-File` ở trên chỉ dành trường hợp cần chọn riêng. Marker `.importer-explicit-only` chỉ nằm trong `legacy/`, không loại trừ catalog chuẩn.

## Xem Admin và học viên

Chạy EngolearnApplication và npm run dev. Admin chung mở /admin/grammar:39 chủ đề Published,4 chủ đề đang hoàn thiện. Học liệu mới tạo vẫn qua checklist → Sẵn sàng → Xuất bản theo nghiệp vụ Admin. Không có migration/seed/xuất bản ngầm khi startup hoặc git pull.

Học viên /grammar thấy nội dung Published ngay theo quyền cấp. Tên hiển thị English (Tiếng Việt); Present Simple có6 bài. Bộ seed không cấp tài khoản/quyền, không tạo tiến độ giả.

## File cũ và an toàn tích hợp

Các mẫu `grammar-a1-present-simple*.importer.json` và hai counter bootstrap đã được chuyển vào `legacy/` (chỉ chọn bằng -File). Không nhập chung: mã T0001 trùng nhưng root ID khác catalog chuẩn. ValidateGrammarSeed.java chỉ kiểm tra mẫu legacy. data_1.json là tài liệu thiết kế, không phải importer. Migration xem [Grammar V2](../../../../docs/technical/grammar/grammar-v2-importer.md); không tự chạy ở startup.

## Giới hạn bàn giao

Seed là gói học liệu, không phải bản sao DB đang chạy và không chứa tiến độ/session người dùng. Thành viên phải dry-run với DB đích, kiểm tra xung đột và dùng luồng Admin hoặc lệnh thiết lập demo trước khi xem học viên. Không suy ra toàn app hoặc mọi ngoại lệ ngữ pháp đã được kiểm tra từ cấu trúc seed. Các mẫu A1 cũ còn là đầu vào kiểm thử compatibility trong repo, không nhập chung vào namespace hiện hành.

## Cùng trạng thái demo trên máy thành viên

Push/pull Git chỉ chuyển file, không tự thay MongoDB. DB mới chỉ cần import bundle này; không cần `setup-placement-grammar-demo.ps1 -Apply`. Placement dùng catalog riêng đã có7 Published/9 Draft.

- **Đã import đúng bộ43/106:** không import lại, chạy dry-run rồi Apply bên dưới.
- **DB Grammar mới:** import một gói nội dung đã kèm revision/counter theo hướng dẫn trên là đủ.
- **Bản A1/32 Topic cũ hơn, dữ liệu đã sửa hoặc khác ID/order:** preflight dừng, cần đối chiếu/tích hợp chênh lệch trước. Không dùng replace/skip hoặc xóa DB chung để vượt kiểm tra.

```powershell
.\tools\mongo-json-importer\setup-placement-grammar-demo.ps1
.\tools\mongo-json-importer\setup-placement-grammar-demo.ps1 -Apply
```

Nhập tài khoản ADMIN hiện có của app. Lệnh mặc định chỉ kiểm tra; -Apply yêu cầu xác nhận DEMO và chỉ ready/publish các bản ghi khớp seed qua API có version/revision. Chạy lại đúng trạng thái thì0 thao tác. Không ghi trực tiếp status trong Mongo, không reset progress/session/unlock, không nhập tài khoản từ máy người phụ trách, không tự áp dụng bản chỉnh sửa chưa xuất bản hoặc hạ nội dung Published về Draft.

Bốn chủ đề giữ Draft-ready: A1 ENG-GRM-T0009, A2 ENG-GRM-T0017, B1 ENG-GRM-T0041, B2 ENG-GRM-T0044. UI hiển thị “Đang hoàn thiện” vì các bài đã Ready; trạng thái lưu vẫn DRAFT. Counts áp dụng cho43 Topic/106 Lesson chuẩn, không xóa nội dung khác do thành viên tự tạo.
