"""Đo lượng lượt gọi LLM tiết kiệm được nhờ kho câu trả lời đã duyệt.

Kịch bản giống thực tế:
1. Khách hàng thứ nhất gửi bảng hỏi mẫu (42 câu). AI soạn từng câu, người duyệt duyệt các câu có câu trả lời.
2. Khách hàng thứ hai gửi bảng hỏi khác: bố cục khác, mã control dính vào câu hỏi, chữ hoa, dấu câu khác,
   cộng thêm 5 câu mới (samples/questionnaires/second-customer-questionnaire.xlsx).
3. AI soạn lại toàn bộ bảng hỏi thứ hai. Câu đã duyệt được lấy từ kho, chỉ câu mới mới gọi LLM.

Script tự tạo tenant mới, chỉ dùng thư viện chuẩn của Python. Gemini free tier giới hạn số request mỗi phút,
nên script nghỉ giữa các lần gọi và tự thử lại khi bị giới hạn (mất khoảng 4-5 phút).

    python eval/library_savings.py --out docs/library-savings.md
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
import uuid
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

FIRST = {
    "file": ROOT / "samples" / "questionnaires" / "sample-vendor-security-questionnaire.xlsx",
    "mapping": {"sheetName": "Questionnaire", "questionColumn": "B", "answerColumn": "C", "startRow": 4},
}
SECOND = {
    "file": ROOT / "samples" / "questionnaires" / "second-customer-questionnaire.xlsx",
    "mapping": {"sheetName": "Security Assessment", "questionColumn": "C", "answerColumn": "D", "startRow": 4},
}


class Api:
    def __init__(self, base: str):
        self.base = base
        self.token: str | None = None

    def call(self, method: str, path: str, body: bytes | None = None, content_type: str | None = None,
             expect_error: bool = False):
        headers = {"Accept": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        if content_type:
            headers["Content-Type"] = content_type
        request = urllib.request.Request(self.base + path, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=180) as response:
                raw = response.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            detail = e.read().decode("utf-8", "replace")
            if expect_error:
                return {"_status": e.code, "_detail": detail}
            sys.exit(f"{method} {path} failed with {e.code}: {detail[:300]}")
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


def import_questionnaire(api: Api, spec: dict) -> tuple[int, list[dict]]:
    created = api.upload("/api/questionnaires/upload", spec["file"], XLSX)
    api.json("PUT", f"/api/questionnaires/{created['id']}/mapping", spec["mapping"])
    return created["id"], api.json("GET", f"/api/questionnaires/{created['id']}/questions")


def is_transient(detail: str) -> bool:
    text = detail.lower()
    return any(marker in text for marker in ("429", "quota", "returned 503", "high demand", "overloaded"))


def draft_all(api: Api, questionnaire_id: int, questions: list[dict], delay: float) -> dict[str, int]:
    """Soạn từng câu. Câu lấy từ kho trả về ngay nên không cần nghỉ; câu gọi LLM thì nghỉ `delay` giây."""
    sources = {"llm": 0, "library": 0, "none": 0}
    for i, question in enumerate(questions, start=1):
        for attempt in range(8):
            result = api.call("POST", f"/api/questionnaires/{questionnaire_id}/questions/{question['id']}/draft",
                              expect_error=True)
            if "_status" not in result:
                break
            if result["_status"] == 503 and is_transient(result["_detail"]):
                # 429: hết quota theo phút; 503/"high demand": Gemini đang quá tải. Cả hai đều tạm thời.
                wait = 20 * (attempt + 1)
                print(f"    Gemini busy or rate limited, waiting {wait}s...", flush=True)
                time.sleep(wait)
                continue
            sys.exit(f"Draft failed for {question['location']}: {result['_status']} {result['_detail'][:300]}")
        else:
            sys.exit("Gemini still busy after several retries; try again later or raise --delay")

        model = result.get("model")
        kind = "library" if model == "approved-answer-library" else ("none" if model is None else "llm")
        sources[kind] += 1
        print(f"  [{i:>2}/{len(questions)}] {kind:<7} {result['answerType']:<22} {question['text'][:60]}", flush=True)
        if kind == "llm":
            time.sleep(delay)
    return sources


def approve_answered(api: Api, questionnaire_id: int) -> int:
    """Người duyệt duyệt mọi câu có câu trả lời thật (bỏ qua câu AI nói không đủ thông tin)."""
    approved = 0
    for q in api.json("GET", f"/api/questionnaires/{questionnaire_id}/questions"):
        if q["answer"] and q["answerType"] != "NOT_ENOUGH_INFORMATION":
            api.json("PUT", f"/api/questionnaires/{questionnaire_id}/questions/{q['id']}/status",
                     {"status": "APPROVED", "version": q["version"]})
            approved += 1
    return approved


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--delay", type=float, default=4.5, help="seconds between LLM calls (free tier limits)")
    parser.add_argument("--out", help="write a Markdown report to this file")
    args = parser.parse_args()

    api = Api(args.base)
    api.token = api.json("POST", "/api/auth/register", {
        "email": f"savings-{uuid.uuid4().hex[:8]}@example.com",
        "password": "savings-password-1",
        "tenantName": "Library Savings Eval",
    })["accessToken"]

    for policy in sorted((ROOT / "samples" / "policies").glob("0*.md")):
        api.upload("/api/documents", policy, "text/markdown")
    print("Uploaded sample policies")

    started = time.monotonic()
    print("\n1) First customer: AI drafts every question")
    first_id, first_questions = import_questionnaire(api, FIRST)
    first = draft_all(api, first_id, first_questions, args.delay)
    approved = approve_answered(api, first_id)
    print(f"   approved {approved} answers into the library")

    print("\n2) Second customer: different layout and wording, 5 new questions")
    second_id, second_questions = import_questionnaire(api, SECOND)
    second = draft_all(api, second_id, second_questions, args.delay)

    usage_first = api.json("GET", f"/api/questionnaires/{first_id}/usage")
    usage_second = api.json("GET", f"/api/questionnaires/{second_id}/usage")
    without_library = len(second_questions)
    saved = 1 - usage_second["llmCalls"] / without_library if without_library else 0
    elapsed = time.monotonic() - started

    print(f"\nFirst questionnaire : {len(first_questions)} questions, {usage_first['llmCalls']} LLM calls, "
          f"{usage_first['promptTokens'] + usage_first['outputTokens']:,} tokens")
    print(f"Second questionnaire: {len(second_questions)} questions, {usage_second['llmCalls']} LLM calls, "
          f"{usage_second['libraryHits']} from the library, "
          f"{usage_second['promptTokens'] + usage_second['outputTokens']:,} tokens")
    print(f"LLM calls saved on the second questionnaire: {saved:.0%} (target > 80%)")

    if args.out:
        Path(args.out).write_text(report(first_questions, second_questions, first, second, approved,
                                         usage_first, usage_second, saved, elapsed), encoding="utf-8")
        print(f"Report written to {args.out}")


def report(first_q, second_q, first, second, approved, u1, u2, saved, elapsed) -> str:
    t1 = u1["promptTokens"] + u1["outputTokens"]
    t2 = u2["promptTokens"] + u2["outputTokens"]
    per_call = t1 / u1["llmCalls"] if u1["llmCalls"] else 0
    lines = [
        "# Answer library: LLM calls saved on a repeat questionnaire",
        "",
        f"_Generated by `eval/library_savings.py` on {date.today().isoformat()}._",
        "",
        "Security questionnaires from different customers ask largely the same questions. Approved answers are",
        "stored by the SHA-256 of the normalized question (numbering, control IDs, case, spacing and trailing",
        "punctuation removed), so a repeat question is answered from the library without calling the LLM.",
        "",
        "**Scenario**",
        "",
        f"1. First customer: the sample questionnaire ({len(first_q)} questions). The AI drafts every question,",
        f"   then a reviewer approves the {approved} answers that are not \"not enough information\".",
        f"2. Second customer: a different workbook ({len(second_q)} questions): other sheet and columns, control IDs",
        "   glued to the question (`IAM-02. Is multi-factor…`), some questions in upper case, different trailing",
        "   punctuation, plus 5 questions that were never asked before.",
        "",
        "## Result",
        "",
        "| | Questions | LLM calls | From library | Tokens |",
        "|---|---|---|---|---|",
        f"| First questionnaire | {len(first_q)} | {u1['llmCalls']} | {u1['libraryHits']} | {t1:,} |",
        f"| Second questionnaire | {len(second_q)} | {u2['llmCalls']} | {u2['libraryHits']} | {t2:,} |",
        "",
        f"**LLM calls saved on the second questionnaire: {saved:.0%}** (target: more than 80%). "
        f"About {per_call:,.0f} tokens per LLM answer.",
        "",
        "The LLM calls left on the second questionnaire are exactly the new questions and the questions that were",
        "not approved the first time (answers the AI could not support from the policies). Library answers are",
        "still checked against certification claims, so an expired SOC 2 report blocks a reused \"Yes\" too.",
        "",
        f"Run time: {elapsed / 60:.1f} minutes, mostly pauses for the Gemini free tier rate limit.",
    ]
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    main()
