package com.trustdesk.api.library;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trustdesk.api.tenant.TenantContext;

/**
 * Kho câu trả lời đã duyệt. Bảng hỏi bảo mật lặp lại rất nhiều câu giữa các khách hàng:
 * câu nào đã có người duyệt thì dùng lại, không gọi LLM nữa (nhanh hơn, rẻ hơn, nhất quán hơn).
 */
@Service
public class AnswerLibrary {

    private static final TypeReference<List<CitationSnapshot>> CITATIONS = new TypeReference<>() {
    };

    private final ApprovedAnswerRepository answers;
    private final ObjectMapper json;
    private final Clock clock;

    public AnswerLibrary(ApprovedAnswerRepository answers, ObjectMapper json, Clock clock) {
        this.answers = answers;
        this.json = json;
        this.clock = clock;
    }

    /** Gọi khi một câu trả lời được duyệt. Phải chạy trong transaction của người gọi. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remember(Long questionId, String questionText, String answer, String answerType,
                         List<CitationSnapshot> citations) {
        String hash = QuestionNormalizer.hash(questionText);
        ApprovedAnswer entry = answers.findVisibleByHash(hash).orElseGet(() -> new ApprovedAnswer(hash));
        entry.update(questionText, answer, answerType, write(citations), questionId, LocalDateTime.now(clock));
        answers.save(entry);
    }

    @Transactional(readOnly = true)
    public Optional<LibraryHit> find(String questionText) {
        return answers.findVisibleByHash(QuestionNormalizer.hash(questionText))
            .filter(a -> a.getTenantId().equals(TenantContext.requireTenantId()))
            .map(a -> new LibraryHit(a.getId(), a.getAnswer(), a.getAnswerType(), read(a.getCitationsJson())));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void markReused(Long id) {
        answers.findVisibleById(id).ifPresent(ApprovedAnswer::markReused);
    }

    @Transactional(readOnly = true)
    public List<LibraryEntryResponse> list() {
        return answers.findAllByOrderByApprovedAtDesc().stream()
            .map(a -> new LibraryEntryResponse(a.getId(), a.getQuestionText(), a.getAnswer(), a.getAnswerType(),
                read(a.getCitationsJson()), a.getApprovedAt(), a.getTimesReused()))
            .toList();
    }

    @Transactional
    public void delete(Long id) {
        ApprovedAnswer entry = answers.findVisibleById(id)
            .filter(a -> a.getTenantId().equals(TenantContext.requireTenantId()))
            .orElseThrow(() -> new LibraryEntryNotFoundException(id));
        answers.delete(entry);
    }

    private String write(List<CitationSnapshot> citations) {
        try {
            return json.writeValueAsString(citations == null ? List.of() : citations);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<CitationSnapshot> read(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(value, CITATIONS);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}
