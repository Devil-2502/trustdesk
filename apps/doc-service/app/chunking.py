"""Chia tài liệu thành các chunk vừa đủ nhỏ để đưa vào LLM, nhưng vẫn giữ ngữ cảnh.

Cách làm:
1. Parser (xem parsers.py) biến mọi định dạng về một danh sách Block: đoạn văn kèm đường dẫn heading.
2. Gom các đoạn văn liên tiếp cùng một mục (cùng đường dẫn heading) cho tới khi gần đủ ~500 token.
3. Đoạn văn quá dài thì cắt theo câu; câu quá dài thì cắt theo từ.

Mỗi chunk mang theo đường dẫn heading ("Access Control Policy > 4. Multi-factor authentication").
Khi truy xuất, heading giúp cả tìm kiếm full-text lẫn LLM hiểu chunk đang nói về mục nào.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

DEFAULT_MAX_TOKENS = 500

_SENTENCE_END = re.compile(r"(?<=[.!?])\s+")


def estimate_tokens(text: str) -> int:
    """Ước lượng số token: khoảng 4 ký tự tiếng Anh một token.

    Đủ chính xác để chia chunk mà không phải kéo theo tokenizer của một model cụ thể.
    """
    return max(1, (len(text) + 3) // 4)


@dataclass
class Block:
    """Một đoạn văn (hoặc một mục danh sách) cùng các heading bao quanh nó."""

    text: str
    headings: tuple[str, ...] = ()
    page: int | None = None


@dataclass
class Chunk:
    index: int
    heading: str
    text: str
    tokens: int
    page_start: int | None = None
    page_end: int | None = None


def chunk_blocks(blocks: list[Block], max_tokens: int = DEFAULT_MAX_TOKENS) -> list[Chunk]:
    chunks: list[Chunk] = []
    current: list[str] = []
    current_tokens = 0
    current_headings: tuple[str, ...] | None = None
    current_pages: list[int | None] = []

    def flush() -> None:
        nonlocal current, current_tokens, current_pages
        if current:
            text = "\n\n".join(current)
            pages = [p for p in current_pages if p is not None]
            chunks.append(
                Chunk(
                    index=len(chunks),
                    heading=" > ".join(current_headings or ()),
                    text=text,
                    tokens=estimate_tokens(text),
                    page_start=min(pages) if pages else None,
                    page_end=max(pages) if pages else None,
                )
            )
        current, current_tokens, current_pages = [], 0, []

    for block in blocks:
        text = block.text.strip()
        if not text:
            continue

        # Sang mục mới thì bắt đầu chunk mới, để một chunk không trộn hai chủ đề
        if block.headings != current_headings:
            flush()
            current_headings = block.headings

        for piece in _split_to_fit(text, max_tokens):
            piece_tokens = estimate_tokens(piece)
            if current and current_tokens + piece_tokens > max_tokens:
                flush()
            current.append(piece)
            current_tokens += piece_tokens
            current_pages.append(block.page)

    flush()
    return chunks


def _split_to_fit(text: str, max_tokens: int) -> list[str]:
    """Cắt một đoạn văn dài thành nhiều phần, mỗi phần không quá max_tokens."""
    if estimate_tokens(text) <= max_tokens:
        return [text]

    parts: list[str] = []
    buffer = ""
    for sentence in _SENTENCE_END.split(text):
        for unit in _split_words(sentence, max_tokens):
            candidate = f"{buffer} {unit}".strip()
            if buffer and estimate_tokens(candidate) > max_tokens:
                parts.append(buffer)
                buffer = unit
            else:
                buffer = candidate
    if buffer:
        parts.append(buffer)
    return parts


def _split_words(sentence: str, max_tokens: int) -> list[str]:
    """Câu dài bất thường (ví dụ bảng bị dàn thành một dòng) thì cắt theo từ."""
    if estimate_tokens(sentence) <= max_tokens:
        return [sentence]
    words = sentence.split()
    parts: list[str] = []
    buffer: list[str] = []
    for word in words:
        if buffer and estimate_tokens(" ".join([*buffer, word])) > max_tokens:
            parts.append(" ".join(buffer))
            buffer = []
        buffer.append(word)
    if buffer:
        parts.append(" ".join(buffer))
    return parts
