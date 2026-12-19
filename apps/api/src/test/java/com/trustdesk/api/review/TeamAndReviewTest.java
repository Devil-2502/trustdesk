package com.trustdesk.api.review;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.trustdesk.api.support.AbstractIntegrationTest;
import com.trustdesk.api.support.TestWorkbooks;

/** Thêm thành viên, phân quyền theo vai trò, giao câu hỏi và hàng đợi review. */
class TeamAndReviewTest extends AbstractIntegrationTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Test
    void ownerAddsAnAnswererWhoCanAnswerButNotApprove() throws Exception {
        String owner = register("Team Corp");
        String email = "answerer-" + UUID.randomUUID() + "@example.com";
        long answererId = addMember(owner, email, "ANSWERER", "answerer-pass-1")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("ANSWERER"))
            .andReturn().getResponse().getContentAsString().transform(this::userId);
        String answerer = login(email, "answerer-pass-1");

        mvc.perform(get("/api/team/members").header(HttpHeaders.AUTHORIZATION, bearer(answerer)))
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[1].you").value(true));

        long id = questionnaire(owner);
        long questionId = questions(owner, id).get(0).get("id").asLong();

        // ANSWERER sửa được câu trả lời của công ty mình...
        answer(answerer, id, questionId, "Yes, MFA is enforced.").andExpect(status().isOk());
        // ...nhưng không được duyệt, không được giao việc, không được quản lý thành viên
        setStatus(answerer, id, questionId, "APPROVED")
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value("Your role (ANSWERER) cannot approve answers or assign questions"));
        assign(answerer, questionId, answererId).andExpect(status().isForbidden());
        addMember(answerer, "x-" + UUID.randomUUID() + "@example.com", "VIEWER", "viewer-pass-1")
            .andExpect(status().isForbidden());

        setStatus(owner, id, questionId, "APPROVED").andExpect(status().isOk());
    }

    @Test
    void viewersCannotEditAnswers() throws Exception {
        String owner = register("Viewer Corp");
        String email = "viewer-" + UUID.randomUUID() + "@example.com";
        addMember(owner, email, "VIEWER", "viewer-pass-1").andExpect(status().isCreated());
        String viewer = login(email, "viewer-pass-1");
        long id = questionnaire(owner);
        long questionId = questions(owner, id).get(0).get("id").asLong();

        answer(viewer, id, questionId, "Yes").andExpect(status().isForbidden());
        mvc.perform(post("/api/questionnaires/{id}/questions/{qid}/draft", id, questionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(viewer)))
            .andExpect(status().isForbidden());
        // Vẫn xem được
        mvc.perform(get("/api/questionnaires/{id}/questions", id).header(HttpHeaders.AUTHORIZATION, bearer(viewer)))
            .andExpect(status().isOk());
    }

    @Test
    void reviewQueueFiltersByStatusAndAssignee() throws Exception {
        String owner = register("Queue Corp");
        String email = "queue-" + UUID.randomUUID() + "@example.com";
        long answererId = addMember(owner, email, "ANSWERER", "answerer-pass-1")
            .andReturn().getResponse().getContentAsString().transform(this::userId);
        String answerer = login(email, "answerer-pass-1");
        long id = questionnaire(owner);
        JsonNode qs = questions(owner, id);

        assign(owner, qs.get(0).get("id").asLong(), answererId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.assigneeId").value(answererId))
            .andExpect(jsonPath("$.questionnaireName").value("q"));
        assign(owner, qs.get(1).get("id").asLong(), answererId).andExpect(status().isOk());
        answer(owner, id, qs.get(2).get("id").asLong(), "Yes, AES-256.").andExpect(status().isOk());

        queue(answerer, "assignee", "me")
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items[0].location").value("Security!C4"));
        queue(owner, "assignee", "unassigned").andExpect(jsonPath("$.total").value(2));
        queue(owner, "status", "DRAFT")
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].answer").value("Yes, AES-256."));
        queue(owner, "assignee", String.valueOf(answererId)).andExpect(jsonPath("$.total").value(2));
        // Mặc định: mọi câu chưa duyệt
        queue(owner, "page", "0").andExpect(jsonPath("$.total").value(4));
        queue(owner, "assignee", "nobody").andExpect(status().isBadRequest());
    }

    @Test
    void questionsCanOnlyBeAssignedToMembersOfTheSameCompany() throws Exception {
        String owner = register("Assign Corp");
        String stranger = register("Stranger Corp");
        long strangerId = json.readTree(mvc.perform(get("/api/team/members")
                .header(HttpHeaders.AUTHORIZATION, bearer(stranger)))
            .andReturn().getResponse().getContentAsString()).get(0).get("userId").asLong();
        long id = questionnaire(owner);
        long questionId = questions(owner, id).get(0).get("id").asLong();

        assign(owner, questionId, strangerId).andExpect(status().isBadRequest());
        // Không thấy, không giao được câu hỏi của công ty khác
        assign(stranger, questionId, strangerId).andExpect(status().isNotFound());
        queue(stranger, "page", "0").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void removingAMemberUnassignsTheirQuestionsAndTheLastOwnerStays() throws Exception {
        String owner = register("Leave Corp");
        String email = "leaver-" + UUID.randomUUID() + "@example.com";
        long leaverId = addMember(owner, email, "REVIEWER", "reviewer-pass-1")
            .andReturn().getResponse().getContentAsString().transform(this::userId);
        long id = questionnaire(owner);
        assign(owner, questions(owner, id).get(0).get("id").asLong(), leaverId).andExpect(status().isOk());

        mvc.perform(delete("/api/team/members/{userId}", leaverId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(status().isNoContent());
        queue(owner, "assignee", "unassigned").andExpect(jsonPath("$.total").value(4));

        long ownerId = json.readTree(mvc.perform(get("/api/team/members")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andReturn().getResponse().getContentAsString()).get(0).get("userId").asLong();
        mvc.perform(put("/api/team/members/{userId}", ownerId).header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"VIEWER\"}"))
            .andExpect(status().isConflict());
        mvc.perform(delete("/api/team/members/{userId}", ownerId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(status().isConflict());
    }

    @Test
    void addingAnExistingMemberTwiceIsAConflictAndNewAccountsNeedAPassword() throws Exception {
        String owner = register("Dup Corp");
        String email = "dup-" + UUID.randomUUID() + "@example.com";
        addMember(owner, email, "ANSWERER", "answerer-pass-1").andExpect(status().isCreated());
        addMember(owner, email, "REVIEWER", null).andExpect(status().isConflict());
        addMember(owner, "new-" + UUID.randomUUID() + "@example.com", "REVIEWER", null)
            .andExpect(status().isBadRequest());
    }

    private long userId(String memberJson) {
        try {
            return json.readTree(memberJson).get("userId").asLong();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions addMember(String token, String email, String role, String password) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email);
        body.put("role", role);
        if (password != null) {
            body.put("password", password);
        }
        return mvc.perform(post("/api/team/members").header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private String login(String email, String password) throws Exception {
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("accessToken").asText();
    }

    private long questionnaire(String token) throws Exception {
        String created = mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "q.xlsx", XLSX, TestWorkbooks.securityQuestionnaire()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("id").asLong();
        var mapping = Map.of("sheetName", TestWorkbooks.SHEET, "questionColumn", "B", "answerColumn", "C",
            "startRow", 3);
        mvc.perform(put("/api/questionnaires/{id}/mapping", id).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(mapping)))
            .andExpect(status().isOk());
        return id;
    }

    private JsonNode questions(String token, long id) throws Exception {
        return json.readTree(mvc.perform(get("/api/questionnaires/{id}/questions", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andReturn().getResponse().getContentAsString());
    }

    private ResultActions answer(String token, long id, long questionId, String text) throws Exception {
        return mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/answer", id, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("answer", text))));
    }

    private ResultActions setStatus(String token, long id, long questionId, String value) throws Exception {
        return mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/status", id, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + value + "\"}"));
    }

    private ResultActions assign(String token, long questionId, long userId) throws Exception {
        return mvc.perform(put("/api/questions/{qid}/assignee", questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + userId + "}"));
    }

    private ResultActions queue(String token, String param, String value) throws Exception {
        return mvc.perform(get("/api/review").param(param, value).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }
}
