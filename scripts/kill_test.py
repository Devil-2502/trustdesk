"""Thử kill container API giữa lúc job soạn nháp đang chạy, rồi chứng minh job chạy tiếp mà không trùng dòng.

Các bước:
1. Tenant mới, upload policy mẫu và bảng hỏi 50 câu (samples/questionnaires/caiq-eval-questionnaire.xlsx).
2. Bấm "AI soạn tất cả"; chờ tới khi khoảng 1/4 số câu đã xong.
3. `docker compose kill api` (SIGKILL, không cho dọn dẹp), rồi `docker compose up -d api`.
4. Chờ job tự chạy tiếp tới hết. Câu đang soạn dở lúc bị kill có lease hết hạn sau 2 phút và quay lại hàng đợi.
5. Kiểm tra trong MySQL: mỗi câu đúng một dòng job, đúng một lần lưu kết quả, không câu nào bị bỏ sót.

Cần stack đang chạy (`docker compose up -d`) và GEMINI_API_KEY trong .env. Mất khoảng 6-8 phút.

    python scripts/kill_test.py --out docs/kill-test.md
"""

from __future__ import annotations

import argparse
import subprocess
import sys
import time
import urllib.request
import uuid
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "eval"))
from answer_eval import MAPPING, QUESTIONNAIRE, XLSX, Api  # noqa: E402


def compose(*args: str, stdin: str | None = None) -> str:
    result = subprocess.run(["docker", "compose", *args], cwd=ROOT, input=stdin, capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(f"docker compose {' '.join(args)} failed:\n{result.stderr.strip()}")
    return result.stdout


def sql(query: str) -> list[list[str]]:
    """Chạy SQL trong container MySQL. Câu lệnh đi qua stdin nên không vướng chuyện dấu nháy của shell."""
    out = compose("exec", "-T", "mysql", "sh", "-c", 'mysql -N -B -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"',
                  stdin=query + "\n")
    return [line.split("\t") for line in out.splitlines() if line.strip()]


def scalar(query: str) -> int:
    rows = sql(query)
    return int(rows[0][0]) if rows else 0


def wait_for_api(api: Api, timeout: float = 180) -> float:
    started = time.monotonic()
    while time.monotonic() - started < timeout:
        try:
            with urllib.request.urlopen(api.base + "/api/health", timeout=5):
                return time.monotonic() - started
        except Exception:
            time.sleep(2)
    sys.exit("API did not come back after the restart")


def processed(job: dict) -> int:
    return job["done"] + job["skipped"] + job["failed"] + job["cancelled"]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--kill-at", type=float, default=0.25, help="kill when this share of questions is done")
    parser.add_argument("--timeout", type=float, default=1200)
    parser.add_argument("--out", help="write a Markdown report to this file")
    args = parser.parse_args()

    api = Api(args.base)
    api.token = api.json("POST", "/api/auth/register", {
        "email": f"kill-test-{uuid.uuid4().hex[:8]}@example.com",
        "password": "kill-test-password-1",
        "tenantName": "Kill Test",
    })["accessToken"]
    for policy in sorted((ROOT / "samples" / "policies").glob("0*.md")):
        api.upload("/api/documents", policy, "text/markdown")
    created = api.upload("/api/questionnaires/upload", QUESTIONNAIRE, XLSX)
    questionnaire_id = created["id"]
    api.json("PUT", f"/api/questionnaires/{questionnaire_id}/mapping", MAPPING)

    job = api.call("POST", f"/api/questionnaires/{questionnaire_id}/draft-jobs")
    job_id, total = job["id"], job["total"]
    kill_at = max(1, int(total * args.kill_at))
    print(f"Job {job_id}: {total} questions. Killing the API once {kill_at} are done...")

    started = time.monotonic()
    while processed(job) < kill_at:
        time.sleep(1)
        job = api.call("GET", f"/api/draft-jobs/{job_id}")
    in_flight = scalar(f"SELECT COUNT(*) FROM draft_job_items WHERE job_id = {job_id} AND status = 'RUNNING'")
    before = processed(job)

    print(f"  {before}/{total} done, {in_flight} in progress -> docker compose kill api")
    compose("kill", "api")
    killed_at = time.monotonic()
    time.sleep(3)
    compose("up", "-d", "api")
    downtime = wait_for_api(api) + 3
    print(f"  API back after {downtime:.0f}s; waiting for the job to finish (stale leases expire after 2 minutes)...")

    last = -1
    while job["status"] == "RUNNING":
        if time.monotonic() - started > args.timeout:
            sys.exit(f"Job did not finish within {args.timeout:.0f}s")
        time.sleep(3)
        job = api.call("GET", f"/api/draft-jobs/{job_id}")
        if processed(job) != last:
            last = processed(job)
            print(f"  {last}/{total} done", flush=True)
    resumed_after = time.monotonic() - killed_at

    # ---- Kiểm tra trực tiếp trong database ----
    items = scalar(f"SELECT COUNT(*) FROM draft_job_items WHERE job_id = {job_id}")
    distinct_items = scalar(f"SELECT COUNT(DISTINCT question_id) FROM draft_job_items WHERE job_id = {job_id}")
    retried = sql(f"SELECT question_id, attempts FROM draft_job_items WHERE job_id = {job_id} AND attempts > 1")
    saved_twice = sql(f"""
        SELECT question_id, COUNT(*) FROM answer_usage
        WHERE questionnaire_id = {questionnaire_id} GROUP BY question_id HAVING COUNT(*) > 1""")
    usage_rows = scalar(f"SELECT COUNT(*) FROM answer_usage WHERE questionnaire_id = {questionnaire_id}")
    unanswered = scalar(f"""
        SELECT COUNT(*) FROM questions
        WHERE questionnaire_id = {questionnaire_id} AND (answer IS NULL OR TRIM(answer) = '')""")
    stuck = scalar(f"SELECT COUNT(*) FROM draft_job_items WHERE job_id = {job_id} AND status IN ('PENDING','RUNNING')")

    checks = [
        ("Job finished", job["status"] == "DONE", job["status"]),
        ("Every question processed", job["done"] == total and job["failed"] == 0,
         f"{job['done']}/{total} done, {job['failed']} failed"),
        ("One job row per question", items == total == distinct_items, f"{items} rows, {distinct_items} questions"),
        ("No question saved twice", not saved_twice, f"{len(saved_twice)} duplicates, {usage_rows} usage rows"),
        ("No question left unanswered", unanswered == 0, f"{unanswered} empty"),
        ("Nothing stuck in the queue", stuck == 0, f"{stuck} pending/running"),
    ]
    print()
    for name, ok, detail in checks:
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}: {detail}")
    print(f"  {len(retried)} question(s) picked up again after the kill (attempts > 1)")

    if args.out:
        lines = [
            "# Killing the API in the middle of a draft job",
            "",
            f"_Generated by `scripts/kill_test.py` on {date.today().isoformat()}._",
            "",
            f"A background job drafted a {total}-question questionnaire. After {before} questions were done, with "
            f"{in_flight} being drafted at that moment, the API container was killed with `docker compose kill api` "
            "(SIGKILL: no shutdown hooks, open transactions cut off) and started again.",
            "",
            "The job then finished on its own: questions that were being drafted when the process died kept their "
            "lease until it expired (2 minutes), went back to the queue and were drafted again. Because saving an "
            "answer and marking the question done happen in one transaction, guarded by the lease token, a question "
            "is either saved once or not at all.",
            "",
            "| Check | Result | Detail |",
            "|---|---|---|",
        ]
        lines += [f"| {name} | {'✅' if ok else '❌'} | {detail} |" for name, ok, detail in checks]
        lines += [
            "",
            f"- API downtime: about {downtime:.0f} s; job finished {resumed_after / 60:.1f} min after the kill.",
            f"- Questions picked up again after the kill: {len(retried)} "
            f"({', '.join('question ' + q + ' (' + a + ' attempts)' for q, a in retried) or 'none'}).",
            "- Database checks query `draft_job_items`, `answer_usage` and `questions` directly in MySQL.",
        ]
        Path(args.out).write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"Report written to {args.out}")

    if not all(ok for _, ok, _ in checks):
        sys.exit("Kill test FAILED")


if __name__ == "__main__":
    main()
