# Bộ dữ liệu PFC-CORE

Bộ nguồn dùng để nhập 5 đề Đánh giá định kỳ v2 qua Studio. Mỗi mã có một
workbook 50 câu và 12 tệp PCM WAV tiếng Anh tổng hợp trong `WAV/`.

| Mã đề | Chủ đề |
| --- | --- |
| [PFC-CORE-CAMPUS-01](PFC-CORE-CAMPUS-01/) | Campus Life and Shared Facilities |
| [PFC-CORE-CULTURE-01](PFC-CORE-CULTURE-01/) | Arts, Exhibitions and Public Stories |
| [PFC-CORE-HARBOUR-01](PFC-CORE-HARBOUR-01/) | Harbour Services and Coastal Decisions |
| [PFC-CORE-RESOURCE-01](PFC-CORE-RESOURCE-01/) | Resource Use and Neighbourhood Projects |
| [PFC-CORE-WORKPLACE-01](PFC-CORE-WORKPLACE-01/) | Workplace Tasks and Customer Service |

## Kiểm tệp và nhập qua Studio

Từ gốc repo trong Ubuntu hoặc WSL, kiểm checksum.

```bash
(cd tools/assessment/samples/pfc-core && sha256sum -c SHA256SUMS)
```

[wav-manifest.tsv](wav-manifest.tsv) ghi mã đề, phần, tên WAV, số byte, thời lượng
và SHA-256. Mỗi workbook để trống `AmThuWav` để dùng âm thử chung đã cấu hình trên
môi trường đích.

1. Mở `/admin/assessment` trên môi trường được nhóm duyệt bằng tài khoản
   `ADMIN` hoặc `CONTENT_MANAGER`. Kiểm backend cùng môi trường đã cấu hình
   Media/Cloudinary và database ứng dụng.
2. Chọn một workbook và đúng 12 WAV trong `WAV/` của mã đó. Chọn
   **Kiểm tra và xem thử** rồi **Xác nhận tạo nháp từ Excel**. Nếu tải tệp giữa
   chừng thất bại, chọn lại cùng workbook và WAV để thử lại.
3. Kiểm đủ 50 câu, nghe các đoạn, xác nhận revision và xuất bản. Thử Placement →
   Đánh giá định kỳ với một tài khoản đủ điều kiện, phát câu Nghe đơn và nhóm,
   rồi phát lại từ lịch sử. Lặp quy trình cho các mã còn lại.
4. Ghi mã, phiên bản và revision đã xuất bản trên đích. Backend lưu nội dung đề
   và tham chiếu Media vào MongoDB, còn Media lưu WAV trên Cloudinary của đích.

Bộ này được nhập thủ công qua Studio theo
[hợp đồng nhập workbook](../../../../docs/technical/assessment.md).
Trình nạp JSON dùng [thư mục mẫu riêng](../../../mongo-json-importer/README.md).
