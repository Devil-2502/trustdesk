# Tuần 1: phần bạn tự code

Khung đã có sẵn: monorepo, docker-compose, CI, trang trạng thái, `/api/health`.
Phần còn lại của tuần 1 là của bạn: schema, đăng nhập JWT và tách dữ liệu theo tenant.
Đây là những phần nhà tuyển dụng sẽ hỏi sâu, nên hãy tự viết.

Thứ tự nên làm: **Bước 1 → 2 → 3 → 4 → 5**. Mỗi bước một nhánh, một PR.

---

## Bước 1. Flyway migration đầu tiên (~2 giờ)

**Tạo file:** `apps/api/src/main/resources/db/migration/V1__init_tenancy.sql`

Ba bảng:

| Bảng | Cột chính | Ghi chú |
|---|---|---|
| `tenants` | `id`, `name`, `created_at` | Một tenant là một công ty dùng TrustDesk |
| `users` | `id`, `email`, `password_hash`, `created_at` | `email` UNIQUE |
| `memberships` | `id`, `user_id`, `tenant_id`, `role`, `created_at` | `UNIQUE(user_id, tenant_id)`, khóa ngoại tới 2 bảng trên |

Gợi ý:
- `id` dùng `BIGINT AUTO_INCREMENT`, đủ cho MVP.
- `role` là `VARCHAR(20)`, lưu một trong `OWNER`, `ANSWERER`, `REVIEWER`, `VIEWER`. Map sang Java enum bằng `@Enumerated(EnumType.STRING)`.
- Đặt `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4` để lưu tiếng Việt.

**Xong khi:** `docker compose up` chạy, log API có dòng Flyway báo đã migrate lên version 1.

**Lưu ý:** đừng bao giờ sửa file V1 sau khi đã commit. Muốn đổi schema thì tạo V2.

---

## Bước 2. Entity và repository (~1 giờ)

Gói gợi ý: `com.trustdesk.api.tenant` và `com.trustdesk.api.user`.

- `Tenant`, `User`, `Membership` là `@Entity` khớp với bảng ở bước 1.
- `ddl-auto: validate` đã bật: nếu entity lệch schema, app sẽ không khởi động. Đây là tính năng có chủ đích, không phải lỗi.

---

## Bước 3. Đăng ký và đăng nhập bằng JWT (~3 giờ)

**Endpoint:**

| Method | Đường dẫn | Việc làm |
|---|---|---|
| POST | `/api/auth/register` | Tạo user + tenant mới, user thành `OWNER` của tenant đó, trả về token |
| POST | `/api/auth/login` | Kiểm tra email/mật khẩu, trả về token |
| GET | `/api/me` | Trả về user hiện tại, tenant và role (cần token) |

**Nội dung token (claims):** `sub` = user id, `tid` = tenant id, `role`. Hạn dùng khoảng 1 giờ.

**Các mảnh cần viết:**
1. Thêm thư viện JWT vào `pom.xml` (ví dụ bộ `jjwt-api`, `jjwt-impl`, `jjwt-jackson`).
2. `JwtService`: tạo token và đọc token. Secret lấy từ biến môi trường `JWT_SECRET` (thêm vào `.env` và `docker-compose.yml`).
3. `JwtAuthenticationFilter extends OncePerRequestFilter`: đọc header `Authorization: Bearer ...`, kiểm tra token, đặt `Authentication` vào `SecurityContextHolder`.
4. Trong `SecurityConfig`: mở `/api/auth/**`, gắn filter bằng `addFilterBefore(..., UsernamePasswordAuthenticationFilter.class)`.
5. Băm mật khẩu bằng `BCryptPasswordEncoder`. Không bao giờ lưu mật khẩu thô.

**Bẫy hay gặp:**
- Thiếu `AuthenticationEntryPoint` thì request không có token trả 403 thay vì 401. Nên tự cấu hình để trả 401.
- Đăng nhập sai email và sai mật khẩu phải trả **cùng một** thông báo lỗi, để không lộ email nào đã đăng ký.

**Xong khi:** gọi register, lấy token, gọi `/api/me` với token thấy đúng thông tin. Gọi `/api/me` không có token thì nhận 401.

---

## Bước 4. Tự lọc dữ liệu theo tenant (~3 giờ) ⭐

Đây là phần quan trọng nhất tuần này. Mục tiêu: **không có cách nào** đọc nhầm dữ liệu tenant khác, kể cả khi quên viết `WHERE tenant_id = ?`.

**Cách làm:**
1. `TenantContext`: một `ThreadLocal<Long>` giữ tenant id của request hiện tại. Nhớ `clear()` trong `finally`, nếu không thread của Tomcat được tái dùng sẽ mang tenant cũ sang request khác.
2. `JwtAuthenticationFilter` đọc claim `tid` rồi đặt vào `TenantContext`.
3. Tạo một lớp cha `@MappedSuperclass TenantScopedEntity` có cột `tenant_id`, khai báo `@FilterDef(name = "tenantFilter", parameters = @ParamDef(name = "tenantId", type = Long.class))` và `@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")`.
4. Bật filter cho mỗi request: lấy `Session` từ `EntityManager` (`entityManager.unwrap(Session.class)`) rồi `enableFilter("tenantFilter").setParameter("tenantId", ...)`. Có thể làm trong một `HandlerInterceptor` hoặc một aspect bọc quanh các service.
5. Khi lưu entity mới, tự gán `tenant_id` từ `TenantContext` (dùng `@PrePersist`).

Để có dữ liệu thử, tạo một bảng nhỏ kế thừa `TenantScopedEntity`, ví dụ `V2__projects.sql` với bảng `projects(id, tenant_id, name)`, kèm endpoint `GET/POST /api/projects`.

**Điểm cần hiểu để trả lời phỏng vấn:** Hibernate `@Filter` chỉ áp dụng cho truy vấn qua Hibernate (JPQL, Criteria, `findAll`). Nó **không** áp dụng cho `findById` (vì đi theo đường load-by-id) và native SQL. Hãy tự kiểm chứng điều này trong test, rồi ghi lại cách bạn xử lý (ví dụ tự kiểm tra `tenant_id` sau khi load, hoặc dùng truy vấn có điều kiện).

---

## Bước 5. Test cách ly tenant (~2 giờ)

**Tạo:** `apps/api/src/test/java/com/trustdesk/api/tenant/TenantIsolationTest.java`

Kịch bản:
1. Đăng ký user A (tenant A), tạo 2 project.
2. Đăng ký user B (tenant B), tạo 1 project.
3. Dùng token của B gọi `GET /api/projects`: chỉ thấy đúng 1 project.
4. Dùng token của B gọi `GET /api/projects/{id của A}`: phải nhận 404 (không phải 403, để không lộ rằng id đó tồn tại).

Test này cần database thật. Dùng **Testcontainers** (`org.testcontainers:mysql` + `spring-boot-testcontainers`) với `@ServiceConnection`. GitHub Actions có sẵn Docker nên CI chạy được.

**Xong khi:** `mvn verify` xanh ở máy bạn và trên CI.

---

## Cuối tuần: README và tag v0.1 (~1 giờ)

1. Viết đoạn giới thiệu đầu README: vấn đề là gì, TrustDesk giải quyết thế nào, 3–4 gạch đầu dòng tính năng sẽ có.
2. Thêm badge CI: `![CI](https://github.com/Devil-2502/trustdesk/actions/workflows/ci.yml/badge.svg)`.
3. Tạo tag và release:

```bash
git tag -a v0.1.0 -m "v0.1: nền móng, auth JWT, multi-tenancy"
git push origin v0.1.0
```

Rồi vào GitHub tạo Release từ tag đó, ghi 3–5 dòng đã làm được.

---

Làm xong bước nào, gửi mình code (hoặc link PR) để mình review.
