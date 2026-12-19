from app.chunking import Block, chunk_blocks, estimate_tokens


def test_paragraphs_under_same_heading_are_merged():
    blocks = [Block("First paragraph.", ("Policy", "Scope")), Block("Second paragraph.", ("Policy", "Scope"))]

    chunks = chunk_blocks(blocks)

    assert len(chunks) == 1
    assert chunks[0].heading == "Policy > Scope"
    assert chunks[0].text == "First paragraph.\n\nSecond paragraph."


def test_new_heading_starts_a_new_chunk():
    blocks = [Block("About scope.", ("Policy", "Scope")), Block("About MFA.", ("Policy", "MFA"))]

    chunks = chunk_blocks(blocks)

    assert [c.heading for c in chunks] == ["Policy > Scope", "Policy > MFA"]
    assert [c.index for c in chunks] == [0, 1]


def test_chunks_respect_the_token_budget():
    sentence = "Customer data is encrypted at rest using AES-256 and keys are rotated yearly. "
    blocks = [Block(sentence * 20, ("Encryption",)) for _ in range(5)]

    chunks = chunk_blocks(blocks, max_tokens=200)

    assert len(chunks) > 5
    assert all(c.tokens <= 200 for c in chunks)
    # Không làm mất chữ nào khi cắt
    assert sum(c.text.count("AES-256") for c in chunks) == 100


def test_a_single_huge_sentence_is_split_by_words():
    blocks = [Block("word " * 2000)]

    chunks = chunk_blocks(blocks, max_tokens=100)

    assert all(c.tokens <= 100 for c in chunks)
    assert sum(c.text.count("word") for c in chunks) == 2000


def test_empty_blocks_are_ignored_and_pages_are_tracked():
    blocks = [Block("  "), Block("Page one text.", page=1), Block("Page two text.", page=2)]

    chunks = chunk_blocks(blocks)

    assert len(chunks) == 1
    assert (chunks[0].page_start, chunks[0].page_end) == (1, 2)


def test_estimate_tokens_is_about_four_characters_per_token():
    assert estimate_tokens("a" * 400) == 100
    assert estimate_tokens("") == 1
