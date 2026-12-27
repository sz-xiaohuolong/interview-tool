package cn.interview.service.interview;

import cn.interview.testsupport.SyntheticTrainingData;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.llm.provider=mock", "app.training.enabled=true", "app.knowledge.network-enabled=false"})
@AutoConfigureMockMvc
class UnifiedInterviewFlowIntegrationTest {
    static final Path DATA = SyntheticTrainingData.migrated();
    @DynamicPropertySource static void config(DynamicPropertyRegistry r) { r.add("app.data-dir", DATA::toString); }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    ObjectNode req() { return json.createObjectNode().put("requestId", UUID.randomUUID().toString()); }
    ObjectNode action(JsonNode s) { return req().put("expectedRevision", s.path("revision").asInt()); }
    JsonNode postJson(String path, Object body) throws Exception {
        return json.readTree(mvc.perform(post(path).contentType("application/json").content(json.writeValueAsBytes(body)))
            .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }
    JsonNode getJson(String path) throws Exception {
        return json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    JsonNode await(String id, String state) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            var s = getJson("/api/interviews/" + id);
            if (s.path("status").asText().equals(state)) return s;
            if (s.path("status").asText().equals("FAILED")) {
                throw new AssertionError("场次意外失败：" + s);
            }
            Thread.sleep(20);
        }
        throw new AssertionError("等待场次状态超时：" + state);
    }

    @Test void projectDeepDiveAutoStartsProducesSevenDimensionMatrixAndSupportsV3Retrain() throws Exception {
        var material = postJson("/api/materials", Map.of(
            "kind", "PROJECT",
            "name", "合成订单幂等项目",
            "content", "我负责订单幂等接口设计与唯一键冲突恢复，使用本地事务保存订单状态。"
        ));
        var created = postJson("/api/interviews", req()
            .put("sessionType", "PROJECT")
            .put("role", "Java 后端工程师")
            .put("projectId", material.path("id").asText())
            .put("plannedQuestionCount", 3));
        String sid = created.path("id").asText();
        assertThat(created.path("sessionType").asText()).isEqualTo("PROJECT");
        assertThat(created.path("plannedQuestionCount").asInt()).isEqualTo(3);

        var started = await(sid, "IN_PROGRESS");
        assertThat(started.path("mainProject").path("name").asText()).isEqualTo("合成订单幂等项目");
        assertThat(started.path("messages")).isNotEmpty();

        String questionMessageId = started.path("messages").get(0).path("id").asText();
        String questionId = started.path("messages").get(0).path("questionId").asText();
        String originalAnswer = "我使用订单号唯一键避免重复下单，并在事务失败后回滚。";
        var answered = postJson("/api/interviews/" + sid + "/answers", action(started)
            .put("expectedQuestionId", questionId)
            .put("content", originalAnswer));
        answered = await(sid, "IN_PROGRESS");

        postJson("/api/interviews/" + sid + "/finish", action(answered));
        var ready = await(sid, "REPORT_READY");
        var matrix = ready.path("report").path("matrix");
        assertThat(matrix.path("items")).hasSize(7);
        assertThat(matrix.path("items").get(0).path("checkpointId").asText()).isEqualTo("BUSINESS");

        // 新引擎原题重练（V3）
        var practice = postJson("/api/training/practice-cases", req()
            .put("sourceKind", "SESSION")
            .put("sourceSessionKind", "V3")
            .put("sourceId", sid)
            .put("messageId", questionMessageId));
        String caseId = practice.path("id").asText();
        assertThat(practice.path("contextOrigin").asText()).isEqualTo("INTERVIEW_QUESTION");
        assertThat(practice.path("sourceSessionKind").asText()).isEqualTo("V3");

        // 幂等：再次同 messageId 不重复建第二份
        var duplicate = postJson("/api/training/practice-cases", req()
            .put("sourceKind", "SESSION")
            .put("sourceSessionKind", "V3")
            .put("sourceId", sid)
            .put("messageId", questionMessageId));
        assertThat(duplicate.path("id").asText()).isEqualTo(caseId);

        var attempts = getJson("/api/training/practice-cases/" + caseId + "/attempts");
        assertThat(attempts.path("items").get(0).path("ordinal").asInt()).isZero();
        assertThat(attempts.path("items").get(0).path("kind").asText()).isEqualTo("ORIGINAL_SNAPSHOT");
        assertThat(attempts.path("items").get(0).path("answerText").asText()).isEqualTo(originalAnswer);

        var draft = postJson("/api/training/practice-cases/" + caseId + "/attempts", req().put("exposureDeclaration", "NOT_SEEN"));
        var evaluated = postJson("/api/training/practice-attempts/" + draft.path("id").asText() + "/submit",
            req().put("expectedVersion", draft.path("revision").asInt()).put("answer", "新答：补充唯一键冲突后的幂等查询与对账恢复。"));
        assertThat(evaluated.path("status").asText()).isEqualTo("READY");
    }

    @Test void singlePredictionInterviewStartsSynchronouslyAndSupportsV3Retrain() throws Exception {
        var resume = postJson("/api/materials", Map.of(
            "kind", "RESUME",
            "name", "合成简历",
            "content", "使用 Spring Boot 与 SQLite 开发订单接口，负责事务一致性与异常恢复。"
        ));
        var prediction = postJson("/api/predictions", Map.of(
            "resumeId", resume.path("id").asText(),
            "role", "Java 后端",
            "jd", "后端开发"
        ));
        var selected = prediction.path("questions").get(0);

        var started = postJson("/api/interviews", req()
            .put("sessionType", "SINGLE")
            .put("predictionId", prediction.path("id").asText())
            .put("questionId", selected.path("id").asText()));
        String sid = started.path("id").asText();
        assertThat(started.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(started.path("sessionType").asText()).isEqualTo("SINGLE");
        assertThat(started.path("plannedQuestionCount").asInt()).isEqualTo(1);
        assertThat(started.path("messages").get(0).path("content").asText()).isEqualTo(selected.path("question").asText());

        String questionMessageId = started.path("messages").get(0).path("id").asText();
        String questionId = started.path("messages").get(0).path("questionId").asText();
        String originalAnswer = "我负责订单事务边界与异常回滚验证。";
        var answered = postJson("/api/interviews/" + sid + "/answers", action(started)
            .put("expectedQuestionId", questionId)
            .put("content", originalAnswer));
        answered = await(sid, "IN_PROGRESS");

        postJson("/api/interviews/" + sid + "/finish", action(answered));
        var ready = await(sid, "REPORT_READY");
        assertThat(ready.path("report").path("findings")).isNotEmpty();

        var practice = postJson("/api/training/practice-cases", req()
            .put("sourceKind", "SESSION")
            .put("sourceSessionKind", "V3")
            .put("sourceId", sid)
            .put("messageId", questionMessageId));
        assertThat(practice.path("contextOrigin").asText()).isEqualTo("INTERVIEW_QUESTION");
        var baseline = getJson("/api/training/practice-cases/" + practice.path("id").asText() + "/attempts").path("items").get(0);
        assertThat(baseline.path("ordinal").asInt()).isZero();
        assertThat(baseline.path("answerText").asText()).isEqualTo(originalAnswer);
    }
}
