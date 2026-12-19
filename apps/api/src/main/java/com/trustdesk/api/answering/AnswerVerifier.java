package com.trustdesk.api.answering;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.trustdesk.api.docservice.DraftCitation;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.questionnaire.QuestionStatus;
import com.trustdesk.api.retrieval.RetrievedChunk;

/**
 * Không tin LLM: kiểm tra từng trích dẫn trước khi người dùng thấy câu trả lời.
 *
 * Quy tắc:
 * 1. Trích dẫn phải trỏ tới một đoạn nằm trong tập đã truy xuất cho câu hỏi này (chặn id bịa).
 * 2. Câu trích phải xuất hiện nguyên văn trong đoạn đó (chặn trích dẫn bịa hoặc diễn giải lại).
 *    Chỉ bỏ qua khác biệt vô hại: hoa/thường, khoảng trắng, dấu nháy cong, dấu chấm cuối câu.
 * 3. Câu trả lời khẳng định (YES/NO/PARTIAL) mà không còn trích dẫn hợp lệ nào thì phải có người xem lại.
 */
@Component
public class AnswerVerifier {

    /** Ngắn hơn mức này thì gần như chuỗi nào cũng khớp ("Yes", "we"), không chứng minh được gì. */
    static final int MIN_QUOTE_LENGTH = 12;

    public VerifiedDraft verify(DraftResult draft, List<RetrievedChunk> retrieved) {
        Map<Long, RetrievedChunk> byId = new LinkedHashMap<>();
        retrieved.forEach(chunk -> byId.put(chunk.chunkId(), chunk));

        List<VerifiedCitation> verified = new ArrayList<>();
        List<RejectedCitation> rejected = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<DraftCitation> citations = draft.citations() == null ? List.of() : draft.citations();

        for (DraftCitation citation : citations) {
            String quote = citation.quote() == null ? "" : citation.quote().trim();
            if (!seen.add(citation.sourceId() + "|" + normalize(quote))) {
                continue; // trích dẫn trùng lặp
            }
            RetrievedChunk chunk = byId.get(citation.sourceId());
            String reason = null;
            if (chunk == null) {
                reason = "Source " + citation.sourceId() + " was not among the retrieved sources";
            } else if (normalize(quote).length() < MIN_QUOTE_LENGTH) {
                reason = "Quote is too short to prove anything";
            } else if (!normalize(chunk.text()).contains(normalize(quote))) {
                reason = "Quote does not appear in the source text";
            }
            if (reason == null) {
                verified.add(new VerifiedCitation(chunk.chunkId(), chunk.documentId(), chunk.documentTitle(),
                    chunk.heading(), quote, chunk.pageStart(), chunk.pageEnd()));
            } else {
                rejected.add(new RejectedCitation(citation.sourceId(), quote, reason));
            }
        }

        AnswerType type = AnswerType.parse(draft.answerType());
        List<String> warnings = new ArrayList<>();
        if (!rejected.isEmpty()) {
            warnings.add(rejected.size() + " citation(s) could not be verified and were removed");
        }
        if (type == AnswerType.NOT_ENOUGH_INFORMATION) {
            warnings.add("The knowledge base does not answer this question");
        } else if (verified.isEmpty()) {
            warnings.add("The answer has no verified citation");
        }
        if (type == AnswerType.PARTIAL) {
            warnings.add("The sources only partly answer the question");
        }

        Confidence confidence = confidence(type, verified, rejected);
        QuestionStatus status = confidence == Confidence.HIGH ? QuestionStatus.DRAFT : QuestionStatus.NEEDS_REVIEW;
        String answer = draft.answer() == null ? "" : draft.answer().trim();
        return new VerifiedDraft(answer, type, confidence, status, verified, rejected, warnings, draft.model());
    }

    private static Confidence confidence(AnswerType type, List<VerifiedCitation> verified,
                                         List<RejectedCitation> rejected) {
        if (type == AnswerType.NOT_ENOUGH_INFORMATION || verified.isEmpty()) {
            return Confidence.LOW;
        }
        if (type == AnswerType.PARTIAL || !rejected.isEmpty()) {
            return Confidence.MEDIUM;
        }
        return Confidence.HIGH;
    }

    /**
     * Chuẩn hoá để so sánh: Unicode NFKC, nháy/gạch cong thành thẳng, bỏ ký hiệu đầu dòng,
     * gộp khoảng trắng, chữ thường, bỏ dấu chấm câu ở cuối.
     */
    static String normalize(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .replace('\u2018', '\'').replace('\u2019', '\'')
            .replace('\u201C', '"').replace('\u201D', '"')
            .replace('\u2013', '-').replace('\u2014', '-');
        s = s.replaceAll("(?m)^\\s*[-*\u2022]\\s+", " ");
        s = s.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        while (!s.isEmpty() && ".;:,".indexOf(s.charAt(s.length() - 1)) >= 0) {
            s = s.substring(0, s.length() - 1).trim();
        }
        return s;
    }
}
