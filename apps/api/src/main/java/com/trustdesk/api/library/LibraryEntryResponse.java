package com.trustdesk.api.library;

import java.time.LocalDateTime;
import java.util.List;

public record LibraryEntryResponse(Long id, String question, String answer, String answerType,
                                   List<CitationSnapshot> citations, LocalDateTime approvedAt, int timesReused) {
}
