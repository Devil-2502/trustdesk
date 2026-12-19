"""Đo chất lượng truy xuất (retrieval) của TrustDesk trên bộ câu hỏi có đáp án.

Script tự tạo một tenant mới, upload các policy mẫu, rồi hỏi từng câu ở 3 chế độ
(full-text, vector, hybrid) và đo xem đoạn đúng có nằm trong top K hay không.

Chỉ dùng thư viện chuẩn của Python, không cần cài thêm gì:

    python eval/retrieval_eval.py
    python eval/retrieval_eval.py --base http://localhost:8080 --out docs/retrieval-eval.md
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MODES = ["fulltext", "vector", "hybrid"]
TOP_K = 6          # số đoạn sẽ đưa cho LLM ở tuần 4
SEARCH_DEPTH = 20  # hỏi sâu hơn để biết đoạn đúng nằm ở hạng mấy khi trượt top K


def request(method: str, url: str, token: str | None = None, body: bytes | None = None,
            content_type: str | None = None) -> dict | list:
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if content_type:
        headers["Content-Type"] = content_type
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=120) as response:
            return json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", "replace")[:300]
        sys.exit(f"{method} {url} failed with {e.code}: {detail}")
    except urllib.error.URLError as e:
        sys.exit(f"Cannot reach {url}: {e.reason}. Is 'docker compose up' running?")


def register(base: str) -> str:
    body = json.dumps({
        "email": f"eval-{uuid.uuid4().hex[:8]}@example.com",
        "password": "eval-password-123",
        "tenantName": "Retrieval Eval",
    }).encode()
    return request("POST", f"{base}/api/auth/register", body=body, content_type="application/json")["accessToken"]


def upload(base: str, token: str, path: Path) -> dict:
    boundary = uuid.uuid4().hex
    body = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="{path.name}"\r\n'
        "Content-Type: text/markdown\r\n\r\n"
    ).encode() + path.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    return request("POST", f"{base}/api/documents", token, body, f"multipart/form-data; boundary={boundary}")


def search(base: str, token: str, question: str, mode: str) -> dict:
    query = urllib.parse.urlencode({"q": question, "k": SEARCH_DEPTH, "mode": mode})
    return request("GET", f"{base}/api/search?{query}", token)


def first_hit(results: list[dict], expected: list[str]) -> int | None:
    """Hạng (tính từ 1) của đoạn đúng đầu tiên, None nếu không có trong kết quả."""
    for rank, result in enumerate(results, start=1):
        if result["heading"] in expected:
            return rank
    return None


def summarize(ranks: list[int | None]) -> dict:
    n = len(ranks)
    return {
        "hit@1": sum(1 for r in ranks if r is not None and r <= 1),
        "hit@3": sum(1 for r in ranks if r is not None and r <= 3),
        f"hit@{TOP_K}": sum(1 for r in ranks if r is not None and r <= TOP_K),
        # Mean Reciprocal Rank: 1 nếu luôn đứng đầu, 0.5 nếu luôn đứng thứ hai...
        "mrr": sum(1 / r for r in ranks if r is not None) / n if n else 0.0,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", default="http://localhost:8080", help="API base URL")
    parser.add_argument("--cases", default=str(ROOT / "eval" / "retrieval_cases.json"))
    parser.add_argument("--policies", default=str(ROOT / "samples" / "policies"))
    parser.add_argument("--out", help="write a Markdown report to this file")
    args = parser.parse_args()

    cases = json.loads(Path(args.cases).read_text(encoding="utf-8"))["cases"]
    token = register(args.base)

    policies = sorted(Path(args.policies).glob("0*.md"))
    embedded = True
    for path in policies:
        document = upload(args.base, token, path)
        embedded = embedded and document["embedded"]
        print(f"uploaded {document['title']:<48} {document['chunkCount']:>2} chunks  embedded={document['embedded']}")
    if not embedded:
        print("WARNING: some documents have no embeddings, vector results will be empty", file=sys.stderr)

    ranks: dict[str, list[int | None]] = {mode: [] for mode in MODES}
    rows = []
    started = time.monotonic()
    for case in cases:
        row = {"id": case["id"], "question": case["question"]}
        for mode in MODES:
            response = search(args.base, token, case["question"], mode)
            rank = first_hit(response["results"], case["expected"])
            ranks[mode].append(rank)
            row[mode] = rank
            if mode == "hybrid":
                row["top"] = response["results"][0]["heading"] if response["results"] else "(none)"
        rows.append(row)
        marks = "  ".join(f"{m}={'-' if row[m] is None else row[m]:>2}" for m in MODES)
        print(f"{case['id']:>4}  {marks}  {case['question'][:60]}")

    summary = {mode: summarize(ranks[mode]) for mode in MODES}
    n = len(cases)
    print(f"\n{n} questions, {time.monotonic() - started:.1f}s")
    print(f"{'mode':<9} {'hit@1':>6} {'hit@3':>6} {'hit@' + str(TOP_K):>6} {'MRR':>6}")
    for mode in MODES:
        s = summary[mode]
        print(f"{mode:<9} {s['hit@1']:>6} {s['hit@3']:>6} {s[f'hit@{TOP_K}']:>6} {s['mrr']:>6.3f}")

    if args.out:
        Path(args.out).write_text(report(rows, summary, n, embedded), encoding="utf-8")
        print(f"\nReport written to {args.out}")


def report(rows: list[dict], summary: dict, n: int, embedded: bool) -> str:
    def cell(rank: int | None) -> str:
        return "–" if rank is None else ("**1**" if rank == 1 else str(rank))

    lines = [
        "# Retrieval evaluation",
        "",
        f"_Generated by `eval/retrieval_eval.py` on {date.today().isoformat()}._",
        "",
        f"{n} questions from the sample questionnaire, searched against the 7 sample policies in "
        "`samples/policies/`. Each question has one or more policy sections that answer it "
        "(`eval/retrieval_cases.json`). A question **passes** if one of those sections is among the "
        f"top {TOP_K} chunks, which is what the AI will receive as context.",
        "",
        "Embeddings: `gemini-embedding-001`, 768 dimensions." if embedded
        else "**Warning:** some documents had no embeddings, so vector results are incomplete.",
        "",
        "## Summary",
        "",
        f"| Mode | hit@1 | hit@3 | hit@{TOP_K} (pass) | MRR |",
        "|---|---|---|---|---|",
    ]
    names = {"fulltext": "Full-text only (MySQL FULLTEXT)", "vector": "Vector only (Gemini)",
             "hybrid": "**Hybrid (RRF)**"}
    for mode in MODES:
        s = summary[mode]
        lines.append(f"| {names[mode]} | {s['hit@1']}/{n} | {s['hit@3']}/{n} | {s[f'hit@{TOP_K}']}/{n} "
                     f"| {s['mrr']:.3f} |")
    lines += [
        "",
        "MRR (mean reciprocal rank) is 1.0 when the right section is always first and 0.5 when it is always second.",
        "",
        "## Per question",
        "",
        "Rank of the first correct section (– means not in the top 20).",
        "",
        "| # | Question | Full-text | Vector | Hybrid | Hybrid top result |",
        "|---|---|---|---|---|---|",
    ]
    for r in rows:
        lines.append(f"| {r['id']} | {r['question']} | {cell(r['fulltext'])} | {cell(r['vector'])} "
                     f"| {cell(r['hybrid'])} | {r['top']} |")
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    main()
