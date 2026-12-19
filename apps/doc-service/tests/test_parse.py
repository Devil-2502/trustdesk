import io
from pathlib import Path

import pytest
from docx import Document
from fastapi.testclient import TestClient
from fpdf import FPDF

from app.main import app

client = TestClient(app)

POLICIES = Path(__file__).resolve().parents[3] / "samples" / "policies"

MARKDOWN = """# Access Control Policy

Intro paragraph.

## 3. Authentication

- MFA is required for **all** administrative access.
- Passwords must be at least 14 characters.

## 4. Shared accounts

Shared accounts are prohibited.

| Data | Retention |
|---|:---:|
| Backups | **35 days** |

```
# not a heading, this is code
```
"""


def post(filename: str, content: bytes, **params):
    return client.post("/parse", files={"file": (filename, content)}, params=params)


def test_markdown_is_chunked_by_heading():
    response = post("access.md", MARKDOWN.encode())

    assert response.status_code == 200
    body = response.json()
    assert body["format"] == "markdown"
    headings = [c["heading"] for c in body["chunks"]]
    assert headings == [
        "Access Control Policy",
        "Access Control Policy > 3. Authentication",
        "Access Control Policy > 4. Shared accounts",
    ]
    auth = body["chunks"][1]["text"]
    assert "- MFA is required for all administrative access." in auth
    assert "14 characters" in auth
    assert "not a heading" not in " ".join(headings)
    shared = body["chunks"][2]["text"]
    assert "Data | Retention\n\nBackups | 35 days" in shared
    assert "---" not in shared


def test_docx_keeps_headings_and_tables_in_order():
    document = Document()
    document.add_heading("Retention Policy", level=1)
    document.add_paragraph("We keep data only as long as needed.")
    document.add_heading("Schedule", level=2)
    table = document.add_table(rows=2, cols=2)
    table.cell(0, 0).text, table.cell(0, 1).text = "Backups", "35 days"
    table.cell(1, 0).text, table.cell(1, 1).text = "Logs", "12 months"
    buffer = io.BytesIO()
    document.save(buffer)

    response = post("retention.docx", buffer.getvalue())

    assert response.status_code == 200
    chunks = response.json()["chunks"]
    assert chunks[0]["heading"] == "Retention Policy"
    assert chunks[1]["heading"] == "Retention Policy > Schedule"
    assert "Backups | 35 days" in chunks[1]["text"]
    assert "Logs | 12 months" in chunks[1]["text"]


def test_pdf_chunks_carry_page_numbers():
    pdf = FPDF()
    pdf.set_font("Helvetica", size=12)
    for text in ["Backups are encrypted with AES-256.", "Restores are tested every quarter."]:
        pdf.add_page()
        pdf.multi_cell(0, 10, text)

    response = post("backup.pdf", bytes(pdf.output()))

    assert response.status_code == 200
    chunks = response.json()["chunks"]
    assert "AES-256" in chunks[0]["text"]
    assert chunks[0]["page_start"] == 1
    assert chunks[-1]["page_end"] == 2


def test_plain_text_is_supported():
    response = post("notes.txt", b"First paragraph.\n\nSecond paragraph.")

    assert response.status_code == 200
    assert response.json()["chunks"][0]["heading"] == ""


def test_unsupported_type_is_415():
    assert post("sheet.xlsx", b"whatever").status_code == 415


@pytest.mark.parametrize("filename", ["broken.pdf", "broken.docx"])
def test_corrupt_files_are_422(filename):
    assert post(filename, b"this is not a real file").status_code == 422


def test_empty_document_is_422():
    assert post("empty.md", b"   \n\n").status_code == 422


def test_non_utf8_text_is_422():
    assert post("latin1.txt", "café".encode("latin-1")).status_code == 422


def test_files_over_10_mb_are_413():
    assert post("huge.txt", b"a" * (10 * 1024 * 1024 + 1)).status_code == 413


def test_max_tokens_is_validated():
    assert post("a.md", b"text", max_tokens=10).status_code == 422


@pytest.mark.skipif(not POLICIES.exists(), reason="sample policies not found")
def test_every_sample_policy_parses_into_reasonable_chunks():
    files = sorted(POLICIES.glob("0*.md"))
    assert len(files) >= 5

    for path in files:
        body = post(path.name, path.read_bytes()).json()
        assert body["chunk_count"] >= 3, path.name
        assert all(c["tokens"] <= 500 for c in body["chunks"]), path.name
        assert all(c["heading"] for c in body["chunks"]), path.name
