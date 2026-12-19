"""Đọc PDF, DOCX, Markdown và văn bản thường thành danh sách Block (đoạn văn + heading bao quanh)."""

from __future__ import annotations

import io
import re
import zipfile

from docx import Document
from docx.opc.exceptions import PackageNotFoundError
from docx.table import Table
from pypdf import PdfReader
from pypdf.errors import PdfReadError

from app.chunking import Block

SUPPORTED_EXTENSIONS = {".pdf": "pdf", ".docx": "docx", ".md": "markdown", ".markdown": "markdown", ".txt": "text"}

_MD_HEADING = re.compile(r"^(#{1,6})\s+(.+?)\s*#*\s*$")
_MD_LIST_ITEM = re.compile(r"^\s*(?:[-*+]|\d+[.)])\s+")
_MD_TABLE_SEPARATOR = re.compile(r"^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?\s*$")
_DOCX_HEADING = re.compile(r"^(?:Heading|Title)\s*(\d*)$", re.IGNORECASE)


class UnsupportedFormatError(ValueError):
    pass


class DocumentParseError(ValueError):
    pass


def detect_format(filename: str) -> str:
    lower = filename.lower()
    for extension, kind in SUPPORTED_EXTENSIONS.items():
        if lower.endswith(extension):
            return kind
    raise UnsupportedFormatError(
        f"Unsupported file type: {filename}. Use one of: {', '.join(sorted(SUPPORTED_EXTENSIONS))}"
    )


def parse(filename: str, content: bytes) -> tuple[str, list[Block]]:
    """Trả về (định dạng, danh sách block)."""
    kind = detect_format(filename)
    if kind == "pdf":
        return kind, parse_pdf(content)
    if kind == "docx":
        return kind, parse_docx(content)
    text = _decode(content)
    return kind, parse_markdown(text) if kind == "markdown" else parse_text(text)


def _decode(content: bytes) -> str:
    try:
        return content.decode("utf-8-sig")
    except UnicodeDecodeError as e:
        raise DocumentParseError("Text files must be UTF-8 encoded") from e


def parse_markdown(text: str) -> list[Block]:
    """Mỗi heading mở một mục; dòng liền nhau gộp thành đoạn; mỗi mục danh sách là một đoạn riêng."""
    blocks: list[Block] = []
    headings: list[tuple[int, str]] = []
    paragraph: list[str] = []
    in_code = False

    def flush() -> None:
        if paragraph:
            blocks.append(Block(" ".join(paragraph).strip(), tuple(h for _, h in headings)))
            paragraph.clear()

    for raw in text.splitlines():
        line = raw.rstrip()
        if line.strip().startswith("```"):
            in_code = not in_code
            continue
        heading = None if in_code else _MD_HEADING.match(line)
        if heading:
            flush()
            level = len(heading.group(1))
            headings[:] = [h for h in headings if h[0] < level]
            headings.append((level, _strip_inline_markdown(heading.group(2))))
        elif not line.strip():
            flush()
        elif line.lstrip().startswith("|"):
            # Mỗi dòng bảng là một đoạn riêng: "| Backups | 35 days |" -> "Backups | 35 days"
            flush()
            if not _MD_TABLE_SEPARATOR.match(line):
                cells = [_strip_inline_markdown(c.strip()) for c in line.strip().strip("|").split("|")]
                blocks.append(Block(" | ".join(cells), tuple(h for _, h in headings)))
        elif _MD_LIST_ITEM.match(line):
            flush()
            paragraph.append(_strip_inline_markdown(line.strip()))
        else:
            paragraph.append(_strip_inline_markdown(line.strip()))
    flush()
    return blocks


def _strip_inline_markdown(text: str) -> str:
    text = re.sub(r"\*\*(.+?)\*\*|__(.+?)__", lambda m: m.group(1) or m.group(2), text)
    text = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", text)
    return text.replace("`", "")


def parse_text(text: str) -> list[Block]:
    return [Block(p.replace("\n", " ").strip()) for p in re.split(r"\n\s*\n", text) if p.strip()]


def parse_docx(content: bytes) -> list[Block]:
    try:
        document = Document(io.BytesIO(content))
    except (PackageNotFoundError, zipfile.BadZipFile, KeyError, ValueError) as e:
        raise DocumentParseError("Not a valid .docx file") from e

    blocks: list[Block] = []
    headings: list[tuple[int, str]] = []
    # Duyệt đoạn văn và bảng theo đúng thứ tự trong file, để bảng nằm dưới đúng heading của nó
    for item in document.iter_inner_content():
        current = tuple(h for _, h in headings)
        if isinstance(item, Table):
            # Bảng trong policy thường chứa thông tin quan trọng (ví dụ thời hạn lưu trữ): mỗi dòng là một đoạn
            for row in item.rows:
                cells = [c.text.strip() for c in row.cells if c.text.strip()]
                if cells:
                    blocks.append(Block(" | ".join(dict.fromkeys(cells)), current))
            continue

        text = item.text.strip()
        if not text:
            continue
        style = item.style.name if item.style is not None else ""
        heading = _DOCX_HEADING.match(style or "")
        if heading:
            level = int(heading.group(1) or 0)  # "Title" là cấp 0, trên cả Heading 1
            headings[:] = [h for h in headings if h[0] < level]
            headings.append((level, text))
        else:
            blocks.append(Block(text, current))
    return blocks


def parse_pdf(content: bytes) -> list[Block]:
    """PDF không có heading rõ ràng nên chỉ giữ số trang, để trích dẫn vẫn chỉ được vị trí."""
    try:
        reader = PdfReader(io.BytesIO(content))
        pages = [page.extract_text() or "" for page in reader.pages]
    except (PdfReadError, ValueError, KeyError) as e:
        raise DocumentParseError("Not a valid PDF file") from e

    blocks: list[Block] = []
    for number, text in enumerate(pages, start=1):
        for paragraph in re.split(r"\n\s*\n", text):
            cleaned = re.sub(r"\s+", " ", paragraph).strip()
            if cleaned:
                blocks.append(Block(cleaned, page=number))
    return blocks
