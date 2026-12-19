package com.trustdesk.api.review;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trustdesk.api.questionnaire.Question;
import com.trustdesk.api.questionnaire.QuestionNotFoundException;
import com.trustdesk.api.questionnaire.QuestionRepository;
import com.trustdesk.api.questionnaire.QuestionStatus;
import com.trustdesk.api.team.Permissions;
import com.trustdesk.api.team.TeamService;
import com.trustdesk.api.tenant.TenantContext;

/** Hàng đợi review: câu hỏi của mọi bảng hỏi, lọc theo trạng thái và người được giao. */
@Service
public class ReviewService {

    /** Mặc định: những câu còn việc phải làm. */
    static final Set<QuestionStatus> OPEN = EnumSet.of(QuestionStatus.EMPTY, QuestionStatus.DRAFT,
        QuestionStatus.NEEDS_REVIEW);

    private final QuestionRepository questions;
    private final Permissions permissions;
    private final TeamService team;

    public ReviewService(QuestionRepository questions, Permissions permissions, TeamService team) {
        this.questions = questions;
        this.permissions = permissions;
        this.team = team;
    }

    /**
     * @param assignee "all", "me", "unassigned" hoặc id của một thành viên
     */
    @Transactional(readOnly = true)
    public ReviewPage queue(Set<QuestionStatus> statuses, String assignee, int page, int size) {
        Set<QuestionStatus> filter = statuses == null || statuses.isEmpty() ? OPEN : statuses;
        PageRequest pageable = PageRequest.of(page, size);
        Page<Question> result = switch (assignee == null ? "all" : assignee) {
            case "all" -> questions.findQueue(filter, pageable);
            case "unassigned" -> questions.findQueueUnassigned(filter, pageable);
            case "me" -> questions.findQueueAssignedTo(permissions.principal().userId(), filter, pageable);
            default -> questions.findQueueAssignedTo(parseUserId(assignee), filter, pageable);
        };
        List<ReviewItem> items = result.getContent().stream().map(ReviewItem::from).toList();
        return new ReviewPage(items, result.getTotalElements(), page, size);
    }

    @Transactional
    public ReviewItem assign(Long questionId, AssignRequest request) {
        permissions.requireCanReview();
        Question question = questions.findVisibleById(questionId)
            .filter(q -> q.getTenantId().equals(TenantContext.requireTenantId()))
            .orElseThrow(() -> new QuestionNotFoundException(questionId));
        question.requireVersion(request.version());
        if (request.userId() != null) {
            team.requireAssignable(request.userId());
        }
        question.assignTo(request.userId());
        return ReviewItem.from(question);
    }

    private static Long parseUserId(String value) {
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("assignee must be all, me, unassigned or a user id");
        }
    }
}
