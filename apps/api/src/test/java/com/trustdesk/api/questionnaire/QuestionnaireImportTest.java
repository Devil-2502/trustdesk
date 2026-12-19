package com.trustdesk.api.questionnaire;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import com.trustdesk.api.support.AbstractIntegrationTest;
import com.trustdesk.api.support.TestWorkbooks;

/** Luồng import: upload -> xem trước -> chọn cột -> danh sách câu hỏi. */
class QuestionnaireImportTest extends AbstractIntegrationTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Test
    void uploadPreviewMapAndListQuestions() throws Exception {
        String token = register("Import Corp");
        long id = upload(token, "security.xlsx", TestWorkbooks.securityQuestionnaire());

        mvc.perform(get("/api/questionnaires/{id}/preview", id).param("sheet", "Security")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sheets.length()").value(2))
            .andExpect(jsonPath("$.columns[1]").value("B"))
            .andExpect(jsonPath("$.rows[1].cells[1]").value("Question"));

        map(token, id)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.questionCount").value(4));

        mvc.perform(get("/api/questionnaires/{id}/questions", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4))
            .andExpect(jsonPath("$[0].rowNumber").value(4))
            .andExpect(jsonPath("$[0].location").value("Security!C4"))
            .andExpect(jsonPath("$[3].text").value("Is TLS 1.2 or higher used?"));

        mvc.perform(get("/api/questionnaires/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$.status").value("MAPPED"))
            .andExpect(jsonPath("$.answerColumn").value("C"));
    }

    @Test
    void mappingAgainReplacesQuestionsInsteadOfDuplicating() throws Exception {
        String token = register("Remap Corp");
        long id = upload(token, "security.xlsx", TestWorkbooks.securityQuestionnaire());

        map(token, id).andExpect(status().isOk());
        map(token, id).andExpect(status().isOk());

        mvc.perform(get("/api/questionnaires/{id}/questions", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    void otherTenantsCannotReadOrMapTheFile() throws Exception {
        String owner = register("Owner Corp");
        String other = register("Other Corp");
        long id = upload(owner, "security.xlsx", TestWorkbooks.securityQuestionnaire());

        mvc.perform(get("/api/questionnaires/{id}/preview", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
        map(other, id).andExpect(status().isNotFound());
        mvc.perform(get("/api/questionnaires/{id}/questions", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
    }

    @Test
    void rejectsFilesThatAreNotXlsx() throws Exception {
        String token = register("Bad File Corp");
        byte[] text = "id,question\n1,hello".getBytes(StandardCharsets.UTF_8);

        mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "questions.csv", "text/csv", text))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isBadRequest());

        // Đổi đuôi thành .xlsx cũng không lừa được: nội dung phải mở được bằng Excel
        mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "fake.xlsx", XLSX, text))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isBadRequest());
    }

    private long upload(String token, String filename, byte[] content) throws Exception {
        String response = mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", filename, XLSX, content))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("UPLOADED"))
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions map(String token, long id) throws Exception {
        var body = Map.of("sheetName", "Security", "questionColumn", "B", "answerColumn", "C", "startRow", 3);
        return mvc.perform(put("/api/questionnaires/{id}/mapping", id)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }
}
