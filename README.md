# TrustDesk
![CI](https://github.com/Devil-2502/trustdesk/actions/workflows/ci.yml/badge.svg)

Web app soạn nháp câu trả lời cho bảng câu hỏi bảo mật (security questionnaire) bằng RAG, có trích dẫn nguồn và người duyệt.

> Đang phát triển. Lộ trình 7 tuần: v0.1 nền móng → v1.0 demo công khai.

<!-- Tuần 1 (phần của bạn): viết đoạn giới thiệu vấn đề, tính năng, ảnh chụp màn hình -->

## Kiến trúc

| Thành phần | Công nghệ | Thư mục |
|---|---|---|
| Frontend | React + TypeScript (Vite) | `apps/web` |
| Backend | Spring Boot 3, Spring Security, JPA, Flyway | `apps/api` |
| Doc service | FastAPI (parse, chunk, embed) | `apps/doc-service` |
| Database | MySQL 8.4 | `docker-compose.yml` |

## Chạy local

Cần Docker Desktop.

```bash
cp .env.example .env        # rồi đổi mật khẩu trong .env
docker compose up --build
```

| Địa chỉ | Nội dung |
|---|---|
| http://localhost:3000 | Web (trang trạng thái hệ thống) |
| http://localhost:8080/api/health | API |
| http://localhost:8000/health | Doc service |

## Chạy test

```bash
cd apps/api && mvn verify
cd apps/doc-service && pip install -r requirements-dev.txt && pytest
cd apps/web && npm ci && npm run build
```

## Cấu trúc thư mục

```
apps/
  api/            Spring Boot
  doc-service/    FastAPI
  web/            React
docs/             hướng dẫn, quyết định kiến trúc (ADR)
eval/             bộ đánh giá chất lượng AI
samples/          dữ liệu mẫu công khai
```
