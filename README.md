# EngoLearn Backend

API của EngoLearn, chạy bằng Spring Boot và MongoDB.

## 1. Chuẩn bị môi trường

Cài **JDK 21**, **Docker** và **Docker Compose v2**. Repo có sẵn Maven Wrapper (`mvnw` và `mvnw.cmd`).

Chạy các lệnh từ thư mục `engolearn-backend`. Nếu chưa có `.env`, sao chép từ [`.env.example`](.env.example).

**Windows PowerShell**

```powershell
Copy-Item .env.example .env
```

**Linux / macOS**

```bash
cp .env.example .env
```

- Dùng `MONGODB_URI` và `APP_DB` trong file mẫu cho MongoDB local. Giữ cổng host `27017` để khớp địa chỉ replica set.
- Thay giá trị mẫu của `AUTH_JWT_SECRET` bằng khóa ngẫu nhiên dài ít nhất 32 byte. Lưu khóa riêng trong `.env` hoặc kho bí mật của môi trường triển khai.
- Đặt `CORS_ALLOWED_ORIGINS` theo origin frontend đang chạy. File mẫu dùng `http://localhost:3000`.

## 2. Chạy hạ tầng local bằng Docker

[docker-compose.yaml](docker-compose.yaml) khởi động MongoDB replica set, Mongo Express và Qdrant. Backend chạy riêng bằng Maven Wrapper ở bước tiếp theo.

```bash
docker compose up -d
docker compose ps
```

Đợi MongoDB báo `healthy` trước khi chạy backend. Khi cần xem log, dùng `docker compose logs -f mongodb`. Dùng `docker compose down` để dừng hạ tầng và giữ dữ liệu. Tùy chọn `-v` xóa cả volume MongoDB và Qdrant.

| Dịch vụ | Địa chỉ local |
| --- | --- |
| MongoDB | `localhost:27017` |
| Mongo Express | [localhost:8081](http://localhost:8081), đăng nhập bằng `ME_BASIC_USER` và `ME_BASIC_PASS` trong `.env` |
| Qdrant REST | [localhost:6333/readyz](http://localhost:6333/readyz) để kiểm tra trạng thái |

### Import toàn bộ dữ liệu mẫu vào MongoDB local

Chạy từ thư mục `engolearn-backend` trên PowerShell sau khi đã tạo `.env` ở bước 1. Nếu chưa có `tools/mongo-json-importer/.env`, sao chép từ [file mẫu của importer](tools/mongo-json-importer/.env.example) và giữ `MONGO_IMPORT_OBJECT_ID_FIELDS=none` để bảo toàn kiểu ID của dữ liệu mẫu.

```powershell
.\tools\mongo-json-importer\import.ps1
```

Script tự tìm các tệp JSON trong [`samples/`](tools/mongo-json-importer/samples/) và bỏ qua những thư mục có marker `.importer-explicit-only` như các bộ `legacy`. Kiểm tra database đích là MongoDB local dùng cho phát triển, rồi gõ `IMPORT` khi được hỏi. Với cấu hình mẫu `skip`, các bản ghi đã có cùng `_id` được giữ nguyên.

Xem [hướng dẫn importer](tools/mongo-json-importer/README.md) để kiểm tra trước bằng `-DryRun` hoặc nạp riêng một tệp bằng `-File`.

## 3. Chạy backend theo profile

Chọn đúng một Spring profile khi khởi động. `dev` dùng hạ tầng local ở trên. `prod` dùng MongoDB replica set được quản lý và cookie xác thực qua HTTPS.

### `dev` · Phát triển local

**Windows PowerShell**

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

**Linux / macOS**

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

API chạy tại `http://localhost:8080`.

### `prod` · Triển khai

Khai báo `MONGODB_URI`, `APP_DB`, `AUTH_JWT_SECRET` và `CORS_ALLOWED_ORIGINS` trong môi trường triển khai. Qdrant Cloud dùng `QDRANT_CLUSTER_ENDPOINT` (HTTPS REST) và `QDRANT_KEY` (khóa có quyền đọc/ghi). Backend đọc cổng từ `PORT`, mặc định `8080`.

**Windows PowerShell**

```powershell
.\mvnw.cmd -DskipTests package
java -jar target/engolearn-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

**Linux / macOS**

```bash
./mvnw -DskipTests package
java -jar target/engolearn-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

Xem đầy đủ các biến môi trường và yêu cầu triển khai trong [hợp đồng cấu hình runtime](docs/architecture/runtime-configuration.md).

## 4. Endpoint quan trọng

| Endpoint | Mục đích |
| --- | --- |
| [`GET /swagger-ui/index.html`](http://localhost:8080/swagger-ui/index.html) | Swagger UI, chỉ bật trong `dev` |
| [`GET /v3/api-docs`](http://localhost:8080/v3/api-docs) | OpenAPI JSON trong `dev`. Tài liệu theo nhóm ở `/v3/api-docs/{group}` |
| `POST /api/v1/auth/login` | Đăng nhập và nhận cookie `ACCESS_TOKEN` |
| [`GET /actuator/health`](http://localhost:8080/actuator/health) | Trạng thái tổng thể, bao gồm MongoDB |
| [`GET /actuator/health/readiness`](http://localhost:8080/actuator/health/readiness) | Trạng thái sẵn sàng nhận request |
| `POST /api/v1/companion/first-turns` | Tạo hội thoại và stream câu trả lời đầu tiên qua SSE |
| `POST /api/v1/companion/conversations/{conversationId}/turns` | Stream câu trả lời cho hội thoại hiện có qua SSE |

Để thử API cần đăng nhập trong Swagger, gọi `POST /api/v1/auth/login` từ nhóm **User**. Trình duyệt tự gửi cookie HttpOnly trong các request tiếp theo cùng origin.

### AI Companion và Speaking

Backend hiện dùng **Gemini** cho AI Companion và phần hội thoại của Speaking. Cấu hình `AI_COMPANION_GEMINI_API_KEY` cho Companion và `GEMINI_API_KEY` cho Speaking. Backend chưa có cấu hình `OPENAI_API_KEY` hoặc endpoint dành riêng cho OpenAI.

Các endpoint Companion yêu cầu đăng nhập với quyền `ROLE_USER`. Xem payload và sự kiện stream trong [hợp đồng HTTP/SSE của AI Companion](docs/technical/ai-companion/api-contract.md) và các provider âm thanh trong [cấu hình Speaking](docs/technical/speaking-ai/module-contract.md#runtime-configuration).

## Tài liệu liên quan

- [Tài liệu backend](docs/README.md)
- [Khởi tạo dữ liệu Placement local](docs/technical/placement/placement-local-runtime.md) và [hợp đồng Learner Assessment](docs/technical/assessment.md)
- [Vận hành Qdrant](docs/technical/ai-companion/recovery.md) và [cấu hình VNPay](docs/runbooks/vnpay.md)
- [Kiểm tra sau triển khai](docs/deployment/health-smoke-check.md)
