package com.trustdesk.api.library;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Chuẩn hoá câu hỏi để nhận ra cùng một câu trong các bảng hỏi khác nhau.
 *
 * "1.1  Is MFA required for admin access?" và "Q12: is MFA required for admin access" cho cùng một hash.
 * Cố ý KHÔNG làm gì "thông minh" hơn (bỏ từ, đồng nghĩa): khớp sai ở đây nghĩa là dùng câu trả lời
 * của câu hỏi khác, nên chỉ coi là trùng khi chắc chắn.
 */
public final class QuestionNormalizer {

    private QuestionNormalizer() {
    }

    public static String normalize(String question) {
        String s = Normalizer.normalize(question == null ? "" : question, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT)
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"');
        s = s.replaceAll("\\s+", " ").trim();
        // Bỏ số thứ tự / mã câu ở đầu: "1.1", "2.3.4)", "Q12:", "#5 -", "No. 3", "AC-2.1", "TPRM-04.", "1)".
        // Số đơn không có dấu chấm/ngoặc ("24 hours...") được giữ lại vì có thể là nội dung câu hỏi.
        s = s.replaceFirst("^(?:(?:q|#|no\\.?)\\s*\\d+(?:[.-]\\d+)*\\s*[.):-]?"
            + "|(?:[a-z]{1,5}[.-])?\\d+(?:\\.\\d+)+[.):]?"
            + "|(?:[a-z]{1,5}[.-])?\\d+[.):])\\s+", "");
        // Bỏ dấu câu ở cuối
        s = s.replaceAll("[\\s?.!:;]+$", "");
        return s;
    }

    public static String hash(String question) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(normalize(question).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
