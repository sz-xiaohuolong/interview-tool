package cn.interview.service.training;

import cn.interview.mapper.SqliteStore;
import cn.interview.mapper.SqliteStoreTestAccess;
import cn.interview.testsupport.LegacySessionFixtures;
import cn.interview.testsupport.SyntheticTrainingData;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.llm.provider=mock", "app.training.enabled=true"})
@AutoConfigureMockMvc
class TrainingReviewIntegrationTest {
    static final Path DATA = SyntheticTrainingData.migrated();
    @DynamicPropertySource static void config(DynamicPropertyRegistry r) { r.add("app.data-dir", DATA::toString); }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SqliteStore legacy;

    JsonNode post(String path, Object body) throws Exception {
        return json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .contentType("application/json").content(json.writeValueAsBytes(body)))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }
    JsonNode getJson(String path) throws Exception {
        return json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    String session() {
        return LegacySessionFixtures.saveCompleted(legacy, json).path("id").asText();
    }
    JsonNode importReport(String id, String key) throws Exception {
        var preview=getJson("/api/v2/review-import-preview?sessionId="+id);
        return post("/api/v2/review-imports", Map.of("sessionId",id,"expectedReportHash",preview.path("reportHash").asText(),"requestId",key));
    }

    @Test void importIsIdempotentAndNeverRewritesOriginalEvidence() throws Exception {
        String id=session(); String before=legacy.report(id).toString();
        var first=importReport(id,"import-one");
        String reviewId=first.path("items").get(0).path("id").asText();
        assertThat(first.path("items").get(0).path("sourcePrecision").asText()).isEqualTo("QUESTION_ONLY");
        assertThat(importReport(id,"import-one").path("items").get(0).path("id").asText()).isEqualTo(reviewId);
        assertThat(importReport(id,"import-two").path("items").get(0).path("id").asText()).isEqualTo(reviewId);
        assertThat(legacy.report(id).toString()).isEqualTo(before);
        var item=getJson("/api/v2/review-items/"+reviewId);
        assertThat(item.path("findings")).hasSize(2);
        assertThat(item.path("status").asText()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(getJson("/api/training/review-item-for-source?sessionId="+id+"&questionIndex=0").path("id").asText()).isEqualTo(reviewId);
    }

    @Test void queueOrdersByDueTimeRatherThanNewRecordTime() throws Exception {
        var early=importReport(session(),"early").path("items").get(0);
        var late=importReport(session(),"late").path("items").get(0);
        SqliteStoreTestAccess.jdbc(legacy).update("UPDATE v2_review_items SET status='DUE',next_review_at='1999-01-01T00:00:00Z' WHERE id=?",early.path("id").asText());
        SqliteStoreTestAccess.jdbc(legacy).update("UPDATE v2_review_items SET status='DUE',next_review_at='2000-01-01T00:00:00Z' WHERE id=?",late.path("id").asText());
        var page=getJson("/api/v2/review-items?status=DUE&limit=1");
        assertThat(page.path("items").get(0).path("id").asText()).isEqualTo(early.path("id").asText());
        var next=getJson("/api/v2/review-items?status=DUE&limit=1&cursor="+page.path("nextCursor").asText());
        assertThat(next.path("items").get(0).path("id").asText()).isEqualTo(late.path("id").asText());
    }

    @Test void operationStatusDoesNotExposeEvidence() throws Exception {
        String id=session();importReport(id,"private-status");
        String op=SqliteStoreTestAccess.jdbc(legacy).queryForObject("SELECT id FROM v2_operations WHERE kind='REVIEW_IMPORT' AND request_id='private-status'",String.class);
        var status=getJson("/api/v2/operations/"+op);
        assertThat(status.has("result")).isFalse();
        assertThat(status.toString()).doesNotContain("事务保存订单");
    }

    @Test void changedReportKeepsOldVersionAndDoesNotOverwriteOriginal() throws Exception {
        String sid=session();var report=legacy.report(sid);var question=(ObjectNode)report.path("questions").get(0);
        question.putArray("incorrect").add("合成错误：把本地事务当作外部调用恰好一次保证");
        question.putArray("missing").add("合成遗漏：没有说明唯一约束");
        question.putArray("uncertain").add("合成未知：没有容量证据");legacy.saveReport(sid,report);
        var old=importReport(sid,"mixed-"+UUID.randomUUID()).path("items").get(0);String id=old.path("id").asText();
        assertThat(old.path("findings").findValuesAsText("kind")).containsExactly("incorrect","missing","uncertain");
        question.putArray("missing").add("合成新版遗漏：需要说明超时后的状态核对");
        legacy.saveReport(sid,report);
        var imported=importReport(sid,"changed-"+UUID.randomUUID());
        assertThat(imported.path("items")).hasSize(1);
        var updated=imported.path("items").get(0);
        assertThat(updated.path("id").asText()).isEqualTo(id);assertThat(updated.path("sourceVersions")).hasSize(1);
        assertThat(updated.path("sourceVersions").get(0).path("reportHash")).isEqualTo(old.path("reportHash"));
        assertThat(updated.path("sourceVersions").get(0).path("findings")).isEqualTo(old.path("findings"));
        assertThat(updated.path("findings").findValuesAsText("text")).contains("合成新版遗漏：需要说明超时后的状态核对");
        assertThat(legacy.report(sid)).isEqualTo(report);
    }

    @Test void trainingWritesRetainLoopbackAndOriginGuards() throws Exception {
        for(String path:new String[]{"/review-imports","/practice-cases","/practice-attempts/example/submit","/stories","/operations/example/retry"}) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v2"+path).header("Origin","https://evil.example").header("Sec-Fetch-Site","cross-site").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ORIGIN_REJECTED"));
        }
        mvc.perform(put("/api/v2/practice-attempts/example/draft").header("Origin","http://127.0.0.1:9999").contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("http://evil.example/api/v2/stories").contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v2/stories").header("Origin","http://127.0.0.1:5173").contentType("application/json").content(json.writeValueAsBytes(Map.of("requestId",UUID.randomUUID().toString(),"templateKind","INTRO"))))
            .andExpect(status().isCreated());
    }
}
