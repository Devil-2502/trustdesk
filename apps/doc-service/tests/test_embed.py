import json
import math

import httpx
import pytest
from fastapi.testclient import TestClient

from app.embeddings import BATCH_SIZE, GeminiEmbedder
from app.main import app, get_embedder


class FakeGemini:
    """Giả lập batchEmbedContents: ghi lại request, trả về vector [i+1, 0, 0, ...] chưa chuẩn hoá."""

    def __init__(self, status: int = 200, error: str = "boom"):
        self.status = status
        self.error = error
        self.calls: list[dict] = []

    def __call__(self, request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content)
        self.calls.append({"url": str(request.url), "headers": dict(request.headers), "body": body})
        if self.status != 200:
            return httpx.Response(self.status, json={"error": {"message": self.error}})
        embeddings = [{"values": [float(i + 1), 0.0, 3.0]} for i in range(len(body["requests"]))]
        return httpx.Response(200, json={"embeddings": embeddings})


@pytest.fixture
def fake():
    fake = FakeGemini()
    app.dependency_overrides[get_embedder] = lambda: GeminiEmbedder(
        api_key="test-key", dimensions=3, transport=httpx.MockTransport(fake)
    )
    yield fake
    app.dependency_overrides.clear()


client = TestClient(app)


def test_document_embeddings_are_normalized_and_in_order(fake):
    response = client.post("/embed", json={"texts": ["a", "b"], "titles": ["Policy A", ""]})

    assert response.status_code == 200
    body = response.json()
    assert body["model"] == "gemini-embedding-001"
    assert body["dimensions"] == 3
    first, second = body["vectors"]
    assert math.isclose(sum(v * v for v in first), 1.0)
    assert first[0] < second[0]  # vector của "b" có thành phần đầu lớn hơn: thứ tự được giữ

    sent = fake.calls[0]
    assert sent["url"].endswith("/models/gemini-embedding-001:batchEmbedContents")
    assert sent["headers"]["x-goog-api-key"] == "test-key"
    requests = sent["body"]["requests"]
    assert requests[0]["taskType"] == "RETRIEVAL_DOCUMENT"
    assert requests[0]["outputDimensionality"] == 3
    assert requests[0]["title"] == "Policy A"
    assert "title" not in requests[1]


def test_query_task_uses_retrieval_query_and_no_title(fake):
    client.post("/embed", json={"texts": ["Is MFA required?"], "task": "query"})

    request = fake.calls[0]["body"]["requests"][0]
    assert request["taskType"] == "RETRIEVAL_QUERY"
    assert "title" not in request


def test_large_inputs_are_sent_in_batches(fake):
    texts = [f"chunk {i}" for i in range(BATCH_SIZE * 2 + 5)]

    response = client.post("/embed", json={"texts": texts})

    assert response.status_code == 200
    assert len(response.json()["vectors"]) == len(texts)
    assert [len(c["body"]["requests"]) for c in fake.calls] == [BATCH_SIZE, BATCH_SIZE, 5]


def test_missing_api_key_is_503():
    app.dependency_overrides[get_embedder] = lambda: GeminiEmbedder(api_key=None)
    try:
        response = client.post("/embed", json={"texts": ["a"]})
    finally:
        app.dependency_overrides.clear()

    assert response.status_code == 503
    assert "GEMINI_API_KEY" in response.json()["detail"]


@pytest.mark.parametrize(("upstream", "expected"), [(429, 429), (400, 502), (500, 502)])
def test_provider_errors_are_mapped_without_leaking_the_key(upstream, expected):
    fake = FakeGemini(status=upstream, error="quota exceeded")
    app.dependency_overrides[get_embedder] = lambda: GeminiEmbedder(
        api_key="secret-key", dimensions=3, transport=httpx.MockTransport(fake)
    )
    try:
        response = client.post("/embed", json={"texts": ["a"]})
    finally:
        app.dependency_overrides.clear()

    assert response.status_code == expected
    assert "quota exceeded" in response.json()["detail"]
    assert "secret-key" not in response.text


@pytest.mark.parametrize(
    "body",
    [
        {"texts": []},
        {"texts": [""]},
        {"texts": ["a"], "task": "other"},
        {"texts": ["a", "b"], "titles": ["only one"]},
    ],
)
def test_invalid_requests_are_422(fake, body):
    assert client.post("/embed", json=body).status_code == 422
    assert fake.calls == []
