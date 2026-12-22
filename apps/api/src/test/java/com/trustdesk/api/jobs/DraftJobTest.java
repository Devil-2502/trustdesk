package com.trustdesk.api.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DraftCitation;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.docservice.DraftSource;
import com.trustdesk.api.docservice.DraftUnavailableException;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.support.AbstractIntegrationTest;
import com.trustdesk.api.support.TestWorkbooks;

/**
 * Job soạn nháp chạy nền trên MySQL thật. Worker được gọi tay ({@link DraftJobWorker#runOnce}) thay vì thread
 * nền, để mỗi bước chạy tuần tự và kiểm chứng được.
 */
class DraftJobTest extends AbstractIntegrationTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String POLICY = "Multi-factor authentication is required for all administrative access.";

    @MockitoBean
    private DocServiceClient docService;

    @Autowired
    private DraftJobWorker worker;

    @Autowired
    private DraftJobStore store;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        reset(docService);
        when(docService.parse(anyString(), any())).thenReturn(new ParsedDocument("markdown", List.of(
            new ParsedChunk(0, "Access Control Policy > Authentication", POLICY, 12, null, null))));
        when(docService.embed(anyList(), anyString(), any())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return new Embeddings("fake", 2, texts.stream().map(t -> new float[] {1f, 0f}).toList());
        });
        when(docService.draft(anyString(), anyList())).thenAnswer(call -> answerFromFirstSource(call.getArgument(1)));
        drain(); // không để việc dở của test trước ảnh hưởng
        clearInvocations(docService);
    }

    @Test
    void jobDraftsEveryUnansweredQuestionExactlyOnce() throws Exception {
        String token = register("Job Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);
        JsonNode questions = questions(token, questionnaireId);
        int count = questions.size();
        // Một câu đã có người trả lời tay: job không được đụng vào
        JsonNode manual = questions.get(0);
        answer(token, questionnaireId, manual, "Answered by a human");

        JsonNode job = startJob(token, questionnaireId, 202);
        assertThat(job.get("status").asText()).isEqualTo("RUNNING");
        assertThat(job.get("total").asInt()).isEqualTo(count - 1);
        assertThat(job.get("pending").asInt()).isEqualTo(count - 1);

        drain();

        JsonNode done = getJob(token, job.get("id").asLong());
        assertThat(done.get("status").asText()).isEqualTo("DONE");
        assertThat(done.get("done").asInt()).isEqualTo(count - 1);
        assertThat(done.get("llmCalls").asInt()).isEqualTo(count - 1);
        assertThat(done.get("failed").asInt()).isZero();
        assertThat(done.get("finishedAt").isNull()).isFalse();
        verify(docService, times(count - 1)).draft(anyString(), anyList());

        JsonNode after = questions(token, questionnaireId);
        assertThat(after.get(0).get("answer").asText()).isEqualTo("Answered by a human");
        for (int i = 1; i < count; i++) {
            assertThat(after.get(i).get("answeredBy").asText()).isEqualTo("AI");
        }
        assertThat(usageRows(questionnaireId)).isEqualTo(count - 1);

        // Chạy lại khi mọi câu đã có câu trả lời: job rỗng, kết thúc ngay
        JsonNode empty = startJob(token, questionnaireId, 202);
        assertThat(empty.get("total").asInt()).isZero();
        assertThat(empty.get("status").asText()).isEqualTo("DONE");
    }

    @Test
    void startingTwiceReturnsTheSameRunningJob() throws Exception {
        String token = register("Twice Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);

        // Hai request cùng lúc: unique index cho đúng một job được tạo
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<MvcResult> start = () -> {
            go.await();
            return mvc.perform(post("/api/questionnaires/{id}/draft-jobs", questionnaireId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))).andReturn();
        };
        Future<MvcResult> first = pool.submit(start);
        Future<MvcResult> second = pool.submit(start);
        go.countDown();
        MvcResult a = first.get();
        MvcResult b = second.get();
        pool.shutdown();

        assertThat(List.of(a.getResponse().getStatus(), b.getResponse().getStatus())).containsExactlyInAnyOrder(202, 200);
        long idA = json.readTree(a.getResponse().getContentAsString()).get("id").asLong();
        long idB = json.readTree(b.getResponse().getContentAsString()).get("id").asLong();
        assertThat(idA).isEqualTo(idB);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM draft_jobs WHERE questionnaire_id = ?", Integer.class,
            questionnaireId)).isEqualTo(1);

        drain();
    }

    @Test
    void rateLimitedCallsAreRetriedWithBackoff() throws Exception {
        String token = register("Retry Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);
        int count = questions(token, questionnaireId).size();
        AtomicInteger calls = new AtomicInteger();
        // doAnswer(...).when(...): when(mock.draft(...)) sẽ gọi luôn stub cũ trong setUp với danh sách rỗng
        doAnswer(call -> {
            if (calls.incrementAndGet() == 1) {
                throw new DraftUnavailableException("Drafting failed (429): quota exceeded", 429);
            }
            return answerFromFirstSource(call.getArgument(1));
        }).when(docService).draft(anyString(), anyList());

        long jobId = startJob(token, questionnaireId, 202).get("id").asLong();
        drain();

        JsonNode done = getJob(token, jobId);
        assertThat(done.get("status").asText()).isEqualTo("DONE");
        assertThat(done.get("done").asInt()).isEqualTo(count);
        assertThat(calls.get()).isEqualTo(count + 1);
        assertThat(jdbc.queryForObject("SELECT MAX(attempts) FROM draft_job_items WHERE job_id = ?", Integer.class,
            jobId)).isEqualTo(2);
    }

    @Test
    void permanentErrorsFailWithoutRetrying() throws Exception {
        String token = register("No Key Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);
        int count = questions(token, questionnaireId).size();
        doThrow(new DraftUnavailableException("Drafting failed (503): LLM is not configured", 503))
            .when(docService).draft(anyString(), anyList());

        long jobId = startJob(token, questionnaireId, 202).get("id").asLong();
        drain();

        JsonNode done = getJob(token, jobId);
        assertThat(done.get("status").asText()).isEqualTo("DONE");
        assertThat(done.get("failed").asInt()).isEqualTo(count);
        assertThat(done.get("lastError").asText()).contains("not configured");
        verify(docService, times(count)).draft(anyString(), anyList());
    }

    /**
     * Giả lập container bị kill: một worker nhận câu rồi chết, không bao giờ lưu.
     * Hết lease, câu quay lại hàng đợi; worker khác làm tiếp; worker cũ có sống lại cũng không ghi được nữa.
     */
    @Test
    void workKilledMidJobIsResumedWithoutDuplicates() throws Exception {
        String token = register("Crash Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);
        int count = questions(token, questionnaireId).size();
        long jobId = startJob(token, questionnaireId, 202).get("id").asLong();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        // Worker "chết" giữ câu đầu tiên với lease đã hết hạn
        ClaimedItem dead = tx.execute(s -> store.claimNext(Duration.ZERO)).orElseThrow();
        Thread.sleep(20);
        assertThat(worker.runOnce()).isTrue(); // các câu còn lại vẫn chạy bình thường
        assertThat(worker.reclaimExpired()).isEqualTo(1);
        drain();

        JsonNode done = getJob(token, jobId);
        assertThat(done.get("status").asText()).isEqualTo("DONE");
        assertThat(done.get("done").asInt()).isEqualTo(count);
        // Mỗi câu đúng một dòng job và đúng một lượt gọi LLM được ghi nhận
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM draft_job_items WHERE job_id = ?", Integer.class, jobId))
            .isEqualTo(count);
        assertThat(usageRows(questionnaireId)).isEqualTo(count);
        verify(docService, times(count)).draft(anyString(), anyList());

        // Worker cũ sống lại và cố lưu: lease không còn khớp
        Boolean staleWrite = tx.execute(s -> store.finishItem(dead, DraftJobStore.ITEM_DONE, "LLM", null));
        assertThat(staleWrite).isFalse();
    }

    @Test
    void cancellingStopsTheRemainingQuestions() throws Exception {
        String token = register("Cancel Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);
        int count = questions(token, questionnaireId).size();
        long jobId = startJob(token, questionnaireId, 202).get("id").asLong();

        assertThat(worker.runOnce()).isTrue();
        mvc.perform(delete("/api/draft-jobs/{id}", jobId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"))
            .andExpect(jsonPath("$.done").value(1))
            .andExpect(jsonPath("$.cancelled").value(count - 1));
        assertThat(worker.runOnce()).isFalse();

        // Dừng rồi thì được tạo job mới
        startJob(token, questionnaireId, 202);
        drain();
    }

    @Test
    void progressIsStreamedAsServerSentEvents() throws Exception {
        String token = register("Stream Corp");
        uploadPolicy(token);
        long questionnaireId = questionnaire(token);
        long jobId = startJob(token, questionnaireId, 202).get("id").asLong();
        drain();

        MvcResult started = mvc.perform(get("/api/draft-jobs/{id}/events", jobId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .accept(MediaType.TEXT_EVENT_STREAM))
            .andExpect(request().asyncStarted())
            .andReturn();
        String body = mvc.perform(asyncDispatch(started))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("event:progress");
        assertThat(body).contains("\"status\":\"DONE\"");

        mvc.perform(get("/api/questionnaires/{id}/draft-jobs/latest", questionnaireId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(jobId));
    }

    @Test
    void otherTenantsCannotSeeOrStopTheJob() throws Exception {
        String owner = register("Owner Job Corp");
        String other = register("Other Job Corp");
        uploadPolicy(owner);
        long questionnaireId = questionnaire(owner);
        long jobId = startJob(owner, questionnaireId, 202).get("id").asLong();

        mvc.perform(get("/api/draft-jobs/{id}", jobId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
        mvc.perform(delete("/api/draft-jobs/{id}", jobId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/draft-jobs/{id}/events", jobId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
        mvc.perform(post("/api/questionnaires/{id}/draft-jobs", questionnaireId)
                .header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());

        drain();
    }

    @Test
    void backoffGrowsExponentiallyWithJitterAndACap() {
        DraftJobWorker sample = new DraftJobWorker(null, null, null, null, null, transactionManager, false, 1,
            Duration.ofSeconds(1), Duration.ofMinutes(2), 5, Duration.ofSeconds(5), Duration.ofMinutes(2));
        for (int i = 0; i < 50; i++) {
            assertThat(sample.backoff(1)).isBetween(Duration.ofMillis(2500), Duration.ofSeconds(5));
            assertThat(sample.backoff(3)).isBetween(Duration.ofSeconds(10), Duration.ofSeconds(20));
            assertThat(sample.backoff(10)).isBetween(Duration.ofSeconds(60), Duration.ofMinutes(2));
        }
    }

    // ---- Hỗ trợ ---------------------------------------------------------------------------------------------

    private static DraftResult answerFromFirstSource(List<DraftSource> sources) {
        DraftSource source = sources.get(0);
        return new DraftResult("fake-llm", "Yes. MFA is required for all administrative access.", "YES",
            List.of(new DraftCitation(source.id(), source.text())));
    }

    /** Chạy worker cho tới khi không còn câu nào đến lượt. */
    private void drain() {
        for (int i = 0; i < 200 && worker.runOnce(); i++) {
            // tiếp tục
        }
    }

    private int usageRows(long questionnaireId) {
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM answer_usage WHERE questionnaire_id = ?",
            Integer.class, questionnaireId);
        return Optional.ofNullable(rows).orElse(0);
    }

    private JsonNode startJob(String token, long questionnaireId, int expectedStatus) throws Exception {
        String body = mvc.perform(post("/api/questionnaires/{id}/draft-jobs", questionnaireId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().is(expectedStatus))
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private JsonNode getJob(String token, long jobId) throws Exception {
        String body = mvc.perform(get("/api/draft-jobs/{id}", jobId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private void uploadPolicy(String token) throws Exception {
        mvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "access.md", "text/markdown", "# Access".getBytes()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated());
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
        mvc.perform(put("/api/questionnaires/{id}/mapping", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(mapping)))
            .andExpect(status().isOk());
        return id;
    }

    private JsonNode questions(String token, long questionnaireId) throws Exception {
        String body = mvc.perform(get("/api/questionnaires/{id}/questions", questionnaireId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        assertThat(node.size()).isGreaterThan(1);
        return node;
    }

    private void answer(String token, long questionnaireId, JsonNode question, String text) throws Exception {
        var body = new HashMap<String, Object>();
        body.put("answer", text);
        body.put("version", question.get("version").asLong());
        mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/answer", questionnaireId, question.get("id").asLong())
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)))
            .andExpect(status().isOk());
    }

}
