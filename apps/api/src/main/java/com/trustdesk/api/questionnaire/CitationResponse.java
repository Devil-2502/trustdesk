package com.trustdesk.api.questionnaire;

/** @param chunkId null nếu tài liệu nguồn đã bị xoá; trích dẫn vẫn được giữ để đối chiếu */
public record CitationResponse(Long chunkId, String documentTitle, String heading, String quote,
                               Integer pageStart, Integer pageEnd) {

    static CitationResponse from(AnswerCitation c) {
        return new CitationResponse(c.getChunkId(), c.getDocumentTitle(), c.getHeading(), c.getQuote(),
            c.getPageStart(), c.getPageEnd());
    }
}
