# Eval

Đo chất lượng AI bằng bộ câu hỏi có đáp án chuẩn, để mỗi thay đổi (chunking, cách tìm, prompt) đều có số liệu trước/sau.

## Retrieval (v0.3)

`retrieval_cases.json`: 20 câu trong bảng hỏi mẫu, mỗi câu kèm mục policy trả lời được nó.
`retrieval_eval.py`: tạo tenant mới, upload 7 policy mẫu, hỏi từng câu ở 3 chế độ (full-text, vector, hybrid),
đo hit@1, hit@3, hit@6 và MRR. Một câu **đạt** nếu mục đúng nằm trong 6 đoạn đưa cho AI.

Cần stack đang chạy (`docker compose up`) và `GEMINI_API_KEY` trong `.env`:

```bash
python eval/retrieval_eval.py --out docs/retrieval-eval.md
```

Không có Python trên máy thì chạy bằng Docker:

```bash
docker run --rm -v "${PWD}:/w" -w /w python:3.12-slim python eval/retrieval_eval.py --base http://host.docker.internal:8080 --out docs/retrieval-eval.md
```

Kết quả mới nhất: [docs/retrieval-eval.md](../docs/retrieval-eval.md).

## Kho câu trả lời: tiết kiệm lượt gọi LLM (v0.5)

`library_savings.py` mô phỏng hai khách hàng gửi bảng hỏi gần giống nhau. Bảng thứ nhất là file mẫu 42 câu:
AI soạn từng câu, người duyệt duyệt các câu có câu trả lời. Bảng thứ hai
(`samples/questionnaires/second-customer-questionnaire.xlsx`, 47 câu) có bố cục khác, mã control dính vào
câu hỏi, chữ hoa, dấu câu khác, và 5 câu mới. Script đếm bao nhiêu câu ở bảng thứ hai được lấy từ kho thay vì
gọi LLM (mục tiêu > 80%). Cần đã thêm `GEMINI_API_KEY` vào `.env`; script tự nghỉ giữa các lần gọi nên mất
khoảng 5 phút.

```bash
python eval/library_savings.py --out docs/library-savings.md
```

## Câu trả lời của AI (v0.6)

Bộ câu hỏi kèm đáp án chuẩn và script chấm câu trả lời, chạy trong CI.
