package com.trustdesk.api.common;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.trustdesk.api.auth.EmailAlreadyUsedException;
import com.trustdesk.api.auth.InvalidCredentialsException;
import com.trustdesk.api.auth.TenantAccessDeniedException;
import com.trustdesk.api.demo.DemoLimitException;
import com.trustdesk.api.demo.DemoUnavailableException;
import com.trustdesk.api.docservice.DocServiceUnavailableException;
import com.trustdesk.api.docservice.DocumentParseException;
import com.trustdesk.api.docservice.DraftUnavailableException;
import com.trustdesk.api.excel.InvalidSpreadsheetException;
import com.trustdesk.api.knowledge.UnsupportedDocumentException;
import com.trustdesk.api.questionnaire.AnswerConflictException;
import com.trustdesk.api.questionnaire.InvalidAnswerStateException;
import com.trustdesk.api.team.InvalidMemberException;

/**
 * Trả lỗi theo chuẩn RFC 9457 (Problem Details). Lớp cha đã xử lý sẵn lỗi validation (400).
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(DemoLimitException.class)
    ProblemDetail demoLimit(DemoLimitException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
    }

    @ExceptionHandler(DemoUnavailableException.class)
    ProblemDetail demoUnavailable(DemoUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    ProblemDetail handleEmailAlreadyUsed(EmailAlreadyUsedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** Hai request đăng ký cùng email chạy song song: UNIQUE trong DB chặn request thứ hai. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(DataIntegrityViolationException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Request conflicts with existing data");
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail handleInvalidCredentials(InvalidCredentialsException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(TenantAccessDeniedException.class)
    ProblemDetail handleTenantAccessDenied(TenantAccessDeniedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail handleNotFound(NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler({UnsupportedDocumentException.class, DocumentParseException.class})
    ProblemDetail handleBadDocument(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(DocServiceUnavailableException.class)
    ProblemDetail handleDocServiceUnavailable(DocServiceUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
            "Document processing is temporarily unavailable, please try again");
    }

    /** Lỗi từ LLM (hết quota, chưa có key...): báo rõ lý do để người dùng biết thử lại hay cấu hình. */
    @ExceptionHandler(DraftUnavailableException.class)
    ProblemDetail handleDraftUnavailable(DraftUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    /** Hai người sửa cùng một câu: người lưu sau nhận 409 thay vì âm thầm ghi đè người trước. */
    @ExceptionHandler({AnswerConflictException.class, ObjectOptimisticLockingFailureException.class})
    ProblemDetail handleConflict(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
            "This answer was changed by someone else. Reload to see the latest version.");
    }

    @ExceptionHandler(PermissionDeniedException.class)
    ProblemDetail handlePermissionDenied(PermissionDeniedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler(InvalidMemberException.class)
    ProblemDetail handleInvalidMember(InvalidMemberException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(InvalidAnswerStateException.class)
    ProblemDetail handleInvalidAnswerState(InvalidAnswerStateException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(InvalidSpreadsheetException.class)
    ProblemDetail handleInvalidSpreadsheet(InvalidSpreadsheetException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
