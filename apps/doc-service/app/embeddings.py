"""Tạo embedding bằng Gemini API (gemini-embedding-001).

Gọi REST trực tiếp bằng httpx thay vì SDK: ít phụ thuộc hơn, và test có thể thay transport giả
mà không cần mạng hay API key thật.
"""

from __future__ import annotations

import math
import os
from typing import Literal

import httpx

GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
DEFAULT_MODEL = "gemini-embedding-001"
# 768 chiều thay vì 3072 mặc định: chất lượng truy xuất giảm rất ít, lưu trữ nhỏ hơn 4 lần
DEFAULT_DIMENSIONS = 768
# Số text tối đa trong một request batchEmbedContents
BATCH_SIZE = 100

Task = Literal["document", "query"]

_TASK_TYPES = {"document": "RETRIEVAL_DOCUMENT", "query": "RETRIEVAL_QUERY"}


class EmbeddingNotConfiguredError(RuntimeError):
    pass


class EmbeddingProviderError(RuntimeError):
    def __init__(self, message: str, status_code: int | None = None):
        super().__init__(message)
        self.status_code = status_code


class GeminiEmbedder:
    def __init__(
        self,
        api_key: str | None,
        model: str = DEFAULT_MODEL,
        dimensions: int = DEFAULT_DIMENSIONS,
        transport: httpx.BaseTransport | None = None,
        timeout: float = 30.0,
    ):
        self.api_key = api_key
        self.model = model
        self.dimensions = dimensions
        self._client = httpx.Client(base_url=GEMINI_BASE_URL, transport=transport, timeout=timeout)

    @classmethod
    def from_env(cls) -> GeminiEmbedder:
        return cls(
            api_key=os.environ.get("GEMINI_API_KEY") or None,
            model=os.environ.get("EMBEDDING_MODEL", DEFAULT_MODEL),
            dimensions=int(os.environ.get("EMBEDDING_DIMENSIONS", DEFAULT_DIMENSIONS)),
        )

    def embed(self, texts: list[str], task: Task, titles: list[str] | None = None) -> list[list[float]]:
        """Trả về một vector đã chuẩn hoá (độ dài 1) cho mỗi text, đúng thứ tự đầu vào."""
        if not self.api_key:
            raise EmbeddingNotConfiguredError("GEMINI_API_KEY is not set")

        vectors: list[list[float]] = []
        for start in range(0, len(texts), BATCH_SIZE):
            batch = texts[start : start + BATCH_SIZE]
            batch_titles = titles[start : start + BATCH_SIZE] if titles else None
            vectors.extend(self._embed_batch(batch, task, batch_titles))
        return vectors

    def _embed_batch(self, texts: list[str], task: Task, titles: list[str] | None) -> list[list[float]]:
        requests = []
        for i, text in enumerate(texts):
            request: dict = {
                "model": f"models/{self.model}",
                "content": {"parts": [{"text": text}]},
                "taskType": _TASK_TYPES[task],
                "outputDimensionality": self.dimensions,
            }
            # Gemini cho kết quả tốt hơn khi tài liệu có tiêu đề (chỉ áp dụng cho RETRIEVAL_DOCUMENT)
            if task == "document" and titles and titles[i]:
                request["title"] = titles[i]
            requests.append(request)

        try:
            response = self._client.post(
                f"/models/{self.model}:batchEmbedContents",
                headers={"x-goog-api-key": self.api_key or ""},
                json={"requests": requests},
            )
        except httpx.HTTPError as e:
            raise EmbeddingProviderError(f"Cannot reach the embedding provider: {e.__class__.__name__}") from e

        if response.status_code != 200:
            raise EmbeddingProviderError(_error_message(response), status_code=response.status_code)

        embeddings = response.json().get("embeddings", [])
        if len(embeddings) != len(texts):
            raise EmbeddingProviderError(f"Expected {len(texts)} embeddings, got {len(embeddings)}")
        return [normalize(e.get("values", [])) for e in embeddings]


def normalize(vector: list[float]) -> list[float]:
    """Chuẩn hoá về độ dài 1. Gemini chỉ tự chuẩn hoá khi dùng đủ 3072 chiều;
    với vector đã chuẩn hoá, cosine similarity chỉ còn là tích vô hướng."""
    length = math.sqrt(sum(v * v for v in vector))
    if length == 0:
        raise EmbeddingProviderError("The embedding provider returned an empty vector")
    return [v / length for v in vector]


def _error_message(response: httpx.Response) -> str:
    try:
        message = response.json()["error"]["message"]
    except (ValueError, KeyError, TypeError):
        message = response.text[:200]
    # Không bao giờ đưa API key vào thông báo lỗi
    return f"Embedding provider returned {response.status_code}: {message}"
