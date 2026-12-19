"""Doc service: parse tài liệu, chia chunk và tạo embedding.

Service này không giữ trạng thái và không ghi database.
Spring Boot (apps/api) gọi sang đây, nhận kết quả rồi tự lưu.
"""

from fastapi import FastAPI, File, HTTPException, Query, UploadFile
from pydantic import BaseModel

from app.chunking import DEFAULT_MAX_TOKENS, chunk_blocks
from app.parsers import DocumentParseError, UnsupportedFormatError, parse

MAX_UPLOAD_BYTES = 10 * 1024 * 1024

app = FastAPI(title="TrustDesk Doc Service", version="0.3.0")


class ChunkOut(BaseModel):
    index: int
    heading: str
    text: str
    tokens: int
    page_start: int | None = None
    page_end: int | None = None


class ParseResponse(BaseModel):
    filename: str
    format: str
    chunk_count: int
    chunks: list[ChunkOut]


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP", "service": "doc-service"}


@app.post("/parse", response_model=ParseResponse)
async def parse_document(
    file: UploadFile = File(...),
    max_tokens: int = Query(DEFAULT_MAX_TOKENS, ge=100, le=2000),
) -> ParseResponse:
    """Nhận một file PDF, DOCX, Markdown hoặc TXT; trả về các chunk ~max_tokens token kèm heading."""
    filename = file.filename or "upload"
    # Đọc dư 1 byte để biết file có vượt giới hạn hay không mà không đọc hết file lớn vào RAM
    content = await file.read(MAX_UPLOAD_BYTES + 1)
    if len(content) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="File is larger than 10 MB")

    try:
        kind, blocks = parse(filename, content)
    except UnsupportedFormatError as e:
        raise HTTPException(status_code=415, detail=str(e)) from e
    except DocumentParseError as e:
        raise HTTPException(status_code=422, detail=str(e)) from e

    chunks = chunk_blocks(blocks, max_tokens=max_tokens)
    if not chunks:
        raise HTTPException(status_code=422, detail="No text found in the document (scanned PDFs are not supported)")

    return ParseResponse(
        filename=filename,
        format=kind,
        chunk_count=len(chunks),
        chunks=[ChunkOut(**vars(c)) for c in chunks],
    )
