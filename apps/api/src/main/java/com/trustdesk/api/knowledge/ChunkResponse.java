package com.trustdesk.api.knowledge;

public record ChunkResponse(Long id, int index, String heading, String text, int tokens,
                            Integer pageStart, Integer pageEnd, boolean embedded) {

    static ChunkResponse from(DocumentChunk c) {
        return new ChunkResponse(c.getId(), c.getChunkIndex(), c.getHeading(), c.getContent(), c.getTokenCount(),
            c.getPageStart(), c.getPageEnd(), c.getEmbedding() != null);
    }
}
