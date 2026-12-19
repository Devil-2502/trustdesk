"""Doc service: parse tài liệu, chia chunk và tạo embedding.

Service này không giữ trạng thái và không ghi database.
Spring Boot (apps/api) gọi sang đây, nhận kết quả rồi tự lưu.
"""

from functools import lru_cache
from typing import Annotated

from fastapi import Depends, FastAPI, File, HTTPException, Query, UploadFile
from pydantic import BaseModel, Field, model_validator

from app.chunking import DEFAULT_MAX_TOKENS, chunk_blocks
from app.drafting import DraftFormatError, GeminiDrafter, Source
from app.embeddings import EmbeddingNotConfiguredError, EmbeddingProviderError, GeminiEmbedder, Task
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


class EmbedRequest(BaseModel):
    texts: list[Annotated[str, Field(min_length=1, max_length=20_000)]] = Field(min_length=1, max_length=500)
    task: Task = "document"
    # Tiêu đề tài liệu cho từng text (không bắt buộc), giúp embedding của tài liệu tốt hơn
    titles: list[str] | None = None

    @model_validator(mode="after")
    def titles_match_texts(self) -> "EmbedRequest":
        if self.titles is not None and len(self.titles) != len(self.texts):
            raise ValueError("titles must have the same length as texts")
        return self


class EmbedResponse(BaseModel):
    model: str
    dimensions: int
    vectors: list[list[float]]


@lru_cache
def get_embedder() -> GeminiEmbedder:
    return GeminiEmbedder.from_env()


@app.post("/embed", response_model=EmbedResponse)
def embed(request: EmbedRequest, embedder: GeminiEmbedder = Depends(get_embedder)) -> EmbedResponse:
    """Tạo embedding: task "document" khi lưu chunk, "query" khi embed câu hỏi lúc tìm kiếm."""
    try:
        vectors = embedder.embed(request.texts, request.task, request.titles)
    except EmbeddingNotConfiguredError as e:
        raise HTTPException(status_code=503, detail="Embeddings are not configured: set GEMINI_API_KEY") from e
    except EmbeddingProviderError as e:
        # 429 từ Gemini nghĩa là hết quota: trả lại 429 để bên gọi biết mà thử lại sau
        status = 429 if e.status_code == 429 else 502
        raise HTTPException(status_code=status, detail=str(e)) from e
    return EmbedResponse(model=embedder.model, dimensions=embedder.dimensions, vectors=vectors)


class SourceIn(BaseModel):
    id: int
    heading: str = ""
    text: str = Field(min_length=1, max_length=20_000)


class DraftRequest(BaseModel):
    question: str = Field(min_length=1, max_length=2_000)
    sources: list[SourceIn] = Field(max_length=20)


class CitationOut(BaseModel):
    source_id: int
    quote: str


class DraftResponse(BaseModel):
    model: str
    answer: str
    answer_type: str
    citations: list[CitationOut]
    prompt_tokens: int | None = None
    output_tokens: int | None = None


@lru_cache
def get_drafter() -> GeminiDrafter:
    return GeminiDrafter.from_env()


@app.post("/draft", response_model=DraftResponse)
def draft(request: DraftRequest, drafter: GeminiDrafter = Depends(get_drafter)) -> DraftResponse:
    """Soạn nháp câu trả lời từ các nguồn đã truy xuất. Bên gọi phải tự kiểm tra lại trích dẫn."""
    try:
        result = drafter.draft(request.question, [Source(s.id, s.heading, s.text) for s in request.sources])
    except EmbeddingNotConfiguredError as e:
        raise HTTPException(status_code=503, detail="LLM is not configured: set GEMINI_API_KEY") from e
    except EmbeddingProviderError as e:
        raise HTTPException(status_code=429 if e.status_code == 429 else 502, detail=str(e)) from e
    except DraftFormatError as e:
        raise HTTPException(status_code=502, detail=str(e)) from e
    return DraftResponse(
        model=result.model,
        answer=result.answer,
        answer_type=result.answer_type,
        citations=[CitationOut(**c) for c in result.citations],
        prompt_tokens=result.prompt_tokens,
        output_tokens=result.output_tokens,
    )
