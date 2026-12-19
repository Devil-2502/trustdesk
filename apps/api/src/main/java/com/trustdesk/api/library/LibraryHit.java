package com.trustdesk.api.library;

import java.util.List;

public record LibraryHit(Long id, String answer, String answerType, List<CitationSnapshot> citations) {
}
