package com.trustdesk.api.questionnaire;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trustdesk.api.tenant.TenantContext;

@Service
public class QuestionnaireService {

    private final QuestionnaireRepository questionnaires;

    public QuestionnaireService(QuestionnaireRepository questionnaires) {
        this.questionnaires = questionnaires;
    }

    @Transactional
    public QuestionnaireResponse create(CreateQuestionnaireRequest request) {
        return QuestionnaireResponse.from(questionnaires.save(new Questionnaire(request.name().trim())));
    }

    @Transactional(readOnly = true)
    public List<QuestionnaireResponse> list() {
        return questionnaires.findAllByOrderByIdDesc().stream().map(QuestionnaireResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public QuestionnaireResponse get(Long id) {
        Questionnaire questionnaire = questionnaires.findVisibleById(id)
            // Lớp bảo vệ thứ hai: kể cả khi filter bị tắt nhầm, vẫn không trả dữ liệu tenant khác
            .filter(q -> q.getTenantId().equals(TenantContext.requireTenantId()))
            // 404 thay vì 403: không tiết lộ rằng id này có tồn tại ở tenant khác
            .orElseThrow(() -> new QuestionnaireNotFoundException(id));
        return QuestionnaireResponse.from(questionnaire);
    }
}
