package com.trustdesk.api.claims;

import java.util.Optional;
import java.util.regex.Pattern;

/** Các chứng nhận/báo cáo mà câu trả lời "Yes" phải có bằng chứng còn hạn. */
public enum Framework {
    SOC2("SOC 2", "\\bsoc\\s*-?\\s*2\\b"),
    ISO27001("ISO/IEC 27001", "\\biso(?:\\s*/\\s*iec)?\\s*-?\\s*27001\\b"),
    PCI_DSS("PCI DSS", "\\bpci(?:[\\s-]*dss)?\\b");

    private final String displayName;
    private final Pattern pattern;

    Framework(String displayName, String regex) {
        this.displayName = displayName;
        this.pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    public String displayName() {
        return displayName;
    }

    /** Câu hỏi nhắc tới chứng nhận nào (nếu nhắc nhiều cái thì lấy cái đầu tiên theo thứ tự khai báo). */
    public static Optional<Framework> detect(String question) {
        if (question == null) {
            return Optional.empty();
        }
        for (Framework framework : values()) {
            if (framework.pattern.matcher(question).find()) {
                return Optional.of(framework);
            }
        }
        return Optional.empty();
    }
}
