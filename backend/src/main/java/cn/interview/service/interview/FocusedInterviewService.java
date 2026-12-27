package cn.interview.service.interview;

import cn.interview.client.interview.FocusedInterviewModelClient;
import cn.interview.dto.Context;
import cn.interview.entity.Material;
import cn.interview.exception.ApiException;
import cn.interview.mapper.SqliteStore;
import cn.interview.service.material.MaterialService;
import cn.interview.service.source.CodeExplorationService;
import cn.interview.validation.FocusedInterviewOutputValidator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

import static cn.interview.common.Models.*;

/** 旧场次只读/删除兼容与简历押题清单服务；新建面试已统一收敛到 InterviewService。 */
@Service
public class FocusedInterviewService {
    final SqliteStore store;
    final MaterialService materials;
    final FocusedInterviewModelClient llm;
    final ObjectMapper json;

    static final List<String> PUBLIC_FIELDS = List.of(
        "id", "status", "mode", "role", "level", "durationMinutes", "style",
        "createdAt", "updatedAt", "endedAt", "questionIndex", "followUpCount",
        "totalQuestions", "currentTopic", "messages", "mock", "error",
        "pendingAction", "reportStatus", "contextTruncated", "experienceVersion", "mainProject"
    );

    public FocusedInterviewService(SqliteStore store, MaterialService materials, FocusedInterviewModelClient llm, ObjectMapper json) {
        this.store = store;
        this.materials = materials;
        this.llm = llm;
        this.json = json;
    }

    public Map<String, Object> health() { return llm.health(); }
    public boolean isMock() { return llm.isMock(); }

    public ObjectNode publicView(ObjectNode s) {
        ObjectNode out = json.createObjectNode();
        for (String field : PUBLIC_FIELDS) if (s.has(field)) out.set(field, s.get(field).deepCopy());
        if (s.path("sourceCode").isObject()) out.set("sourceCode", CodeExplorationService.summary(s.path("sourceCode")));
        for (var message : out.path("messages"))
            if (message instanceof ObjectNode m) {
                m.put("hasCodeEvidence", !m.path("codeEvidenceIds").isEmpty());
                m.remove("codeEvidenceIds");
            }
        return out;
    }

    public List<ObjectNode> list() {
        return store.sessions().stream().filter(s -> !s.hasNonNull("deletedAt")).map(this::publicView).toList();
    }

    public ObjectNode get(String id) { return publicView(activeSession(id)); }

    ObjectNode activeSession(String id) {
        ObjectNode s = store.session(id);
        if (s.hasNonNull("deletedAt")) throw ApiException.missing("面试不存在或已删除");
        return s;
    }

    public synchronized void delete(String id) {
        ObjectNode s = store.session(id);
        if (s.hasNonNull("deletedAt")) return;
        // 保留来源快照，避免破坏已整理的复习项与原题重练。
        s.put("deletedAt", now());
        store.saveSession(s);
    }

    public synchronized ObjectNode report(String id) {
        ObjectNode s = activeSession(id);
        if (!s.path("status").asText().equals("COMPLETED") || !s.path("reportStatus").asText().equals("READY"))
            throw ApiException.conflict("该历史场次暂无可查看的复盘报告");
        return store.report(id);
    }

    void ensureContent(Material m) {
        if (m.content().isBlank() && m.documents().isEmpty())
            throw ApiException.bad("资料没有可用正文，请先填写项目内容或上传文档");
    }

    public synchronized ObjectNode predict(JsonNode body) {
        String resumeId = required(body, "resumeId", 100);
        String role = optional(body, "role", "大模型应用 / Agent 开发工程师", 120);
        String jd = optional(body, "jd", "", 10000);
        Material m = store.material(resumeId);
        if (!m.kind().equals("RESUME")) throw ApiException.bad("请选择简历资料");
        ensureContent(m);
        Context context = materials.context(m, jd);
        ObjectNode input = json.createObjectNode().put("context", context.text()).put("role", role).put("jd", jd);
        ObjectNode p = llm.call("predictor", input);
        FocusedInterviewOutputValidator.prediction(p, context.text());
        p.put("id", id()).put("resumeId", resumeId).put("role", role).put("createdAt", now())
            .put("mock", llm.isMock()).put("context", context.text()).put("contextTruncated", context.truncated());
        for (JsonNode q : p.path("questions")) ((ObjectNode) q).put("id", id());
        store.savePrediction(p);
        return publicPrediction(p);
    }

    ObjectNode publicPrediction(ObjectNode p) {
        ObjectNode result = p.deepCopy();
        result.remove("context");
        return result;
    }

    public List<ObjectNode> predictions(String resumeId) {
        return store.predictions(resumeId).stream().map(this::publicPrediction).toList();
    }
}
