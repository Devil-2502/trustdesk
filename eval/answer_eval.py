"""Chấm câu trả lời của AI trên bộ 50 câu kiểu CAIQ có đáp án chuẩn.

Kịch bản chạy như người dùng thật: tạo tenant mới, upload 7 policy mẫu, upload bảng hỏi
samples/questionnaires/caiq-eval-questionnaire.xlsx, bấm "AI soạn tất cả" (job chạy nền), chờ job xong,
rồi so từng câu với eval/answer_cases.json.

Chỉ số:
- answer accuracy: loại câu trả lời (YES / NO / PARTIAL / NOT_ENOUGH_INFORMATION) khớp đáp án;
- citation accuracy: câu có đáp án được trích dẫn đúng policy;
- abstention: câu policy không nói tới có được trả lời "không đủ thông tin" thay vì bịa không;
- unsupported answers: Yes/No mà không có trích dẫn nào qua được bước kiểm tra.

Thoát với mã 1 nếu answer accuracy dưới --min-accuracy (CI dùng để chặn PR làm AI tệ đi).
Chỉ dùng thư viện chuẩn của Python:

    python eval/answer_eval.py --out docs/answer-eval.md
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import time
import urllib.error
import urllib.request
import uuid
from collections import Counter
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CASES = ROOT / "eval" / "answer_cases.json"
QUESTIONNAIRE = ROOT / "samples" / "questionnaires" / "caiq-eval-questionnaire.xlsx"
MAPPING = {"sheetName": "CAIQ Lite", "questionColumn": "B", "answerColumn": "C", "startRow": 4}
XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
NEI = "NOT_ENOUGH_INFORMATION"


class Api:
    def __init__(self, base: str):
        self.base = base.rstrip("/")
        self.token: str | None = None

    def call(self, method: str, path: str, body: bytes | None = None, content_type: str | None = None):
        headers = {"Accept": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        if content_type:
            headers["Content-Type"] = content_type
        req = urllib.request.Request(self.base + path, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=180) as response:
                raw = response.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            sys.exit(f"{method} {path} failed with {e.code}: {e.read().decode('utf-8', 'replace')[:300]}")
        except urllib.error.URLError as e:
            sys.exit(f"Cannot reach {self.base}: {e.reason}. Is 'docker compose up' running?")

    def json(self, method: str, path: str, payload: dict | None = None):
        body = json.dumps(payload).encode() if payload is not None else None
        return self.call(method, path, body, "application/json" if payload is not None else None)

    def upload(self, path: str, file: Path, content_type: str):
        boundary = uuid.uuid4().hex
        body = (
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{file.name}\"\r\n"
            f"Content-Type: {content_type}\r\n\r\n"
        ).encode() + file.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
        return self.call("POST", path, body, f"multipart/form-data; boundary={boundary}")


def normalize(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip().lower()


def run_job(api: Api, questionnaire_id: int, timeout: float) -> dict:
    job = api.call("POST", f"/api/questionnaires/{questionnaire_id}/draft-jobs")
    started = time.monotonic()
    last = -1
    while job["status"] == "RUNNING":
        if time.monotonic() - started > timeout:
            sys.exit(f"Draft job {job['id']} did not finish within {timeout:.0f}s")
        time.sleep(3)
        job = api.call("GET", f"/api/draft-jobs/{job['id']}")
        processed = job["done"] + job["skipped"] + job["failed"] + job["cancelled"]
        if processed != last:
            last = processed
            note = f" (retrying: {job['lastError'][:80]})" if job["lastError"] and job["pending"] else ""
            print(f"  {processed}/{job['total']} questions drafted{note}", flush=True)
    return job


def grade(cases: list[dict], questions: list[dict]) -> list[dict]:
    by_text = {normalize(q["text"]): q for q in questions}
    rows = []
    for case in cases:
        q = by_text.get(normalize(case["question"]))
        if q is None:
            sys.exit(f"Question {case['id']} is missing from the questionnaire; regenerate the xlsx")
        got = q["answerType"] or "NONE"
        cited_docs = sorted({c["documentTitle"] for c in q["citations"] if c.get("documentTitle")})
        answer_ok = got in case["expected"]
        # document: một policy, hoặc danh sách nếu nhiều policy cùng nói đúng (ví dụ thời hạn lưu log)
        expected_docs = case["document"] if isinstance(case["document"], list) else [case["document"]]
        if case["document"] is None:
            citation_ok = None  # không có tài liệu nào để trích
        else:
            citation_ok = any(doc in cited_docs for doc in expected_docs)
        rows.append({
            "id": case["id"], "question": case["question"], "expected": case["expected"], "got": got,
            "answer_ok": answer_ok, "expected_doc": " or ".join(expected_docs) if case["document"] else None,
            "cited": cited_docs,
            "citation_ok": citation_ok, "confidence": q["confidence"], "status": q["status"],
            "unsupported": got in ("YES", "NO") and not q["citations"],
        })
    return rows


def summarize(rows: list[dict]) -> dict:
    total = len(rows)
    answerable = [r for r in rows if NEI not in r["expected"]]
    uncovered = [r for r in rows if NEI in r["expected"]]
    said_nei = [r for r in rows if r["got"] == NEI]
    return {
        "total": total,
        "answer_accuracy": sum(r["answer_ok"] for r in rows) / total,
        "answerable": len(answerable),
        "answerable_accuracy": sum(r["answer_ok"] for r in answerable) / max(len(answerable), 1),
        "citation_accuracy": sum(bool(r["citation_ok"]) for r in answerable) / max(len(answerable), 1),
        "uncovered": len(uncovered),
        "abstention_recall": sum(r["got"] == NEI for r in uncovered) / max(len(uncovered), 1),
        "abstention_precision": sum(NEI in r["expected"] for r in said_nei) / max(len(said_nei), 1),
        "said_nei": len(said_nei),
        "unsupported": sum(r["unsupported"] for r in rows),
        "confusion": Counter((r["expected"][0], r["got"]) for r in rows),
    }


def report(rows: list[dict], s: dict, job: dict, usage: dict, elapsed: float, model_note: str) -> str:
    def pct(x: float) -> str:
        return f"{x:.0%}"

    lines = [
        "# AI answer quality on 50 CAIQ-style questions",
        "",
        f"_Generated by `eval/answer_eval.py` on {date.today().isoformat()}{model_note}._",
        "",
        "Questions are written in the style of the CSA CAIQ and graded against the Acme Software sample policies",
        f"(`eval/answer_cases.json`): {s['answerable']} questions the policies answer and {s['uncovered']} they do not",
        "cover, where the only correct answer is \"not enough information\". The whole questionnaire is drafted by",
        "one background job, exactly as a user would run it.",
        "",
        "## Summary",
        "",
        "| Metric | Result |",
        "|---|---|",
        f"| Answer accuracy (all {s['total']}) | **{pct(s['answer_accuracy'])}** |",
        f"| Answer accuracy (covered by policies, {s['answerable']}) | {pct(s['answerable_accuracy'])} |",
        f"| Cites the right policy (covered questions) | {pct(s['citation_accuracy'])} |",
        f"| Says \"not enough information\" when policies are silent ({s['uncovered']}) | {pct(s['abstention_recall'])} |",
        f"| \"Not enough information\" answers that were right ({s['said_nei']}) | {pct(s['abstention_precision'])} |",
        f"| Yes/No answers with no verified citation | {s['unsupported']} |",
        f"| LLM calls / tokens | {usage['llmCalls']} / {usage['promptTokens'] + usage['outputTokens']:,} |",
        f"| Job run time | {elapsed / 60:.1f} min ({job['failed']} failed) |",
        "",
        "## Expected vs. got",
        "",
        "| Expected | Got | Count |",
        "|---|---|---|",
    ]
    for (expected, got), n in sorted(s["confusion"].items()):
        lines.append(f"| {expected} | {got} | {n} |")
    misses = [r for r in rows if not r["answer_ok"] or r["citation_ok"] is False]
    lines += ["", f"## Misses ({len(misses)})", ""]
    if not misses:
        lines.append("None.")
    else:
        lines += ["| ID | Question | Expected | Got | Expected source | Cited |", "|---|---|---|---|---|---|"]
        for r in misses:
            lines.append(f"| {r['id']} | {r['question']} | {'/'.join(r['expected'])} | {r['got']} | "
                         f"{r['expected_doc'] or '–'} | {', '.join(r['cited']) or '–'} |")
    return "\n".join(lines) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--out", help="write a Markdown report to this file")
    parser.add_argument("--json", help="write per-question results as JSON to this file")
    parser.add_argument("--min-accuracy", type=float, default=0.0,
                        help="exit with code 1 if answer accuracy is below this (0-1)")
    parser.add_argument("--timeout", type=float, default=1200, help="seconds to wait for the draft job")
    parser.add_argument("--model-note", default="", help="text appended to the report header, e.g. the model")
    args = parser.parse_args()

    cases = json.loads(CASES.read_text(encoding="utf-8"))["cases"]
    api = Api(args.base)
    api.token = api.json("POST", "/api/auth/register", {
        "email": f"answer-eval-{uuid.uuid4().hex[:8]}@example.com",
        "password": "answer-eval-password-1",
        "tenantName": "Answer Eval",
    })["accessToken"]

    for policy in sorted((ROOT / "samples" / "policies").glob("0*.md")):
        api.upload("/api/documents", policy, "text/markdown")
    print("Uploaded sample policies")

    created = api.upload("/api/questionnaires/upload", QUESTIONNAIRE, XLSX)
    api.json("PUT", f"/api/questionnaires/{created['id']}/mapping", MAPPING)

    print(f"Drafting {len(cases)} questions in a background job (paced for the LLM rate limit)...")
    started = time.monotonic()
    job = run_job(api, created["id"], args.timeout)
    elapsed = time.monotonic() - started

    questions = api.json("GET", f"/api/questionnaires/{created['id']}/questions")
    usage = api.json("GET", f"/api/questionnaires/{created['id']}/usage")
    rows = grade(cases, questions)
    s = summarize(rows)

    print(f"\nAnswer accuracy      : {s['answer_accuracy']:.0%} ({sum(r['answer_ok'] for r in rows)}/{s['total']})")
    print(f"Right policy cited   : {s['citation_accuracy']:.0%} of {s['answerable']} covered questions")
    print(f"Abstains when silent : {s['abstention_recall']:.0%} of {s['uncovered']} uncovered questions")
    print(f"Unsupported Yes/No   : {s['unsupported']}")
    for r in rows:
        if not r["answer_ok"]:
            print(f"  MISS {r['id']}: expected {'/'.join(r['expected'])}, got {r['got']} - {r['question']}")

    if args.out:
        note = f" · {args.model_note}" if args.model_note else ""
        Path(args.out).write_text(report(rows, s, job, usage, elapsed, note), encoding="utf-8")
        print(f"Report written to {args.out}")
    if args.json:
        Path(args.json).write_text(json.dumps(rows, indent=2, ensure_ascii=False), encoding="utf-8")

    if job["failed"]:
        sys.exit(f"{job['failed']} question(s) failed to draft: {job['lastError']}")
    if s["answer_accuracy"] < args.min_accuracy:
        sys.exit(f"Answer accuracy {s['answer_accuracy']:.0%} is below the required {args.min_accuracy:.0%}")


if __name__ == "__main__":
    main()
