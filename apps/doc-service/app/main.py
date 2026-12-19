"""Doc service: parse tài liệu, chia chunk và tạo embedding.

Service này không giữ trạng thái và không ghi database.
Spring Boot (apps/api) gọi sang đây, nhận kết quả rồi tự lưu.
"""

from fastapi import FastAPI

app = FastAPI(title="TrustDesk Doc Service", version="0.1.0")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP", "service": "doc-service"}


# Tuần 3: thêm POST /parse (PDF, DOCX, MD -> chunk) và POST /embed (text -> vector).
