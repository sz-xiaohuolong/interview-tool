package cn.interview.testsupport;

import cn.interview.mapper.SqliteStore;
import cn.interview.service.material.ProjectEvidenceService;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;

/** 测试专用：向 SqliteStore 直接写入只读历史旧场次与报告快照。 */
public final class LegacySessionFixtures {
    private LegacySessionFixtures() {}

    public static ObjectNode saveCompleted(SqliteStore store, ObjectMapper json) {
        return saveCompleted(store, json, "QUICK", "Java 后端", "通用岗位知识",
            "请说明你在项目中如何保证数据一致性？",
            "我用事务保存订单，并在失败时回滚。",
            null, null, null, false);
    }

    public static ObjectNode saveCompletedWithFollowUp(SqliteStore store, ObjectMapper json,
            String mainQuestion, String mainAnswer, String followUpQuestion, String followUpAnswer) {
        return saveCompleted(store, json, "QUICK", "Java 后端", "通用岗位知识",
            mainQuestion, mainAnswer, followUpQuestion, followUpAnswer, null, false);
    }

    public static ObjectNode saveCompletedProject(SqliteStore store, ObjectMapper json,
            String projectId, String projectName, String brief,
            String question, String answer, boolean withMatrix) {
        ObjectNode mainProject = json.createObjectNode()
            .put("id", projectId)
            .put("name", projectName)
            .put("brief", brief)
            .put("hypothetical", false);
        return saveCompleted(store, json, "PROJECT", "Java 后端", brief,
            question, answer, null, null, mainProject, withMatrix);
    }

    public static ObjectNode saveUnansweredProject(SqliteStore store, ObjectMapper json,
            String projectId, String projectName, String brief, String question) {
        ObjectNode mainProject = json.createObjectNode()
            .put("id", projectId)
            .put("name", projectName)
            .put("brief", brief)
            .put("hypothetical", false);
        return saveCompleted(store, json, "PROJECT", "Java 后端", brief,
            question, null, null, null, mainProject, true);
    }

    public static ObjectNode saveCompleted(SqliteStore store, ObjectMapper json,
            String mode, String role, String context,
            String mainQuestion, String mainAnswer,
            String followUpQuestion, String followUpAnswer,
            ObjectNode mainProject, boolean withMatrix) {
        String id = UUID.randomUUID().toString();
        String now = Instant.now().toString();
        ArrayNode messages = json.createArrayNode();
        messages.addObject()
            .put("id", id + "-q0")
            .put("role", "ASSISTANT")
            .put("content", mainQuestion)
            .put("questionIndex", 0)
            .put("topic", "数据一致性")
            .put("createdAt", now);
        boolean answered = mainAnswer != null && !mainAnswer.isBlank();
        if (answered) {
            messages.addObject()
                .put("id", id + "-a0")
                .put("role", "USER")
                .put("content", mainAnswer)
                .put("questionIndex", 0)
                .put("createdAt", now);
        }
        int followUpCount = 0;
        if (answered && followUpQuestion != null && followUpAnswer != null) {
            followUpCount = 1;
            messages.addObject()
                .put("id", id + "-q1")
                .put("role", "ASSISTANT")
                .put("content", followUpQuestion)
                .put("questionIndex", 0)
                .put("topic", "数据一致性")
                .put("createdAt", now);
            messages.addObject()
                .put("id", id + "-a1")
                .put("role", "USER")
                .put("content", followUpAnswer)
                .put("questionIndex", 0)
                .put("createdAt", now);
        }

        ObjectNode session = json.createObjectNode()
            .put("id", id)
            .put("status", "COMPLETED")
            .put("mode", mode)
            .put("role", role)
            .put("level", "JUNIOR")
            .put("durationMinutes", 5)
            .put("style", "NORMAL")
            .put("createdAt", now)
            .put("updatedAt", now)
            .put("endedAt", now)
            .put("questionIndex", 0)
            .put("followUpCount", followUpCount)
            .put("totalQuestions", 1)
            .put("currentTopic", "数据一致性")
            .put("context", context == null ? "" : context)
            .put("contextTruncated", false)
            .put("mock", true)
            .put("pendingAction", "")
            .put("error", "")
            .put("reportStatus", "READY");
        session.set("messages", messages);
        if (mainProject != null) {
            session.put("experienceVersion", 1);
            session.set("mainProject", mainProject.deepCopy());
        }
        store.saveSession(session);

        ObjectNode report = buildReport(json, mainQuestion, mainAnswer, mainProject, messages, withMatrix);
        store.saveReport(id, report);
        return session;
    }

    public static ObjectNode buildReport(ObjectMapper json, String mainQuestion, String mainAnswer,
            ObjectNode mainProject, ArrayNode messages, boolean withMatrix) {
        boolean answered = mainAnswer != null && !mainAnswer.isBlank();
        ObjectNode report = json.createObjectNode()
            .put("summary", answered ? "合成旧场次复盘：已保存原始回答与四维评价。" : "本场尚无已提交回答，无法评价能力。");
        ArrayNode dims = report.putArray("dimensions");
        for (String name : new String[]{"技术准确性", "理解深度", "表达清晰度", "追问应对能力"}) {
            dims.addObject()
                .put("name", name)
                .put("score", answered ? 2 : 0)
                .put("reason", answered ? "测试数据：基于已有回答记录。" : "尚无回答，不生成虚构评分。");
        }
        ArrayNode questions = report.putArray("questions");
        ObjectNode q = questions.addObject()
            .put("questionIndex", 0)
            .put("question", mainQuestion)
            .put("answerOutline", "说明背景、实现细节、边界与验证方法。")
            .put("knowledgeExplanation", "事务用于保证一致性与回滚语义。");
        q.putArray("correct").add(answered ? "提到了核心处理思路" : "无");
        q.putArray("incorrect");
        ArrayNode missing = q.putArray("missing");
        ArrayNode uncertain = q.putArray("uncertain");
        ArrayNode evidence = q.putArray("evidence");
        if (answered) {
            missing.add("缺少具体验证方式与异常边界");
            uncertain.add("实际生产容量与指标未知");
            evidence.add(mainAnswer);
        }
        report.putArray("weaknesses").add("异常边界");
        report.putArray("suggestions").add("补充测试验证与监控指标");

        if (withMatrix && mainProject != null) {
            ObjectNode matrix = report.putObject("matrix")
                .put("version", 1)
                .put("notice", "仅反映本场已提交文字中的经历证据；未覆盖不代表能力不足。");
            matrix.putObject("project")
                .put("id", mainProject.path("id").asText())
                .put("name", mainProject.path("name").asText("本场主项目"));
            ArrayNode items = matrix.putArray("items");
            for (int i = 0; i < ProjectEvidenceService.CHECKPOINT_IDS.size(); i++) {
                String cid = ProjectEvidenceService.CHECKPOINT_IDS.get(i);
                String title = ProjectEvidenceService.TITLES.get(i);
                ObjectNode item = items.addObject().put("checkpointId", cid).put("title", title);
                ArrayNode itemEvidence = item.putArray("evidence");
                if (answered && "RESPONSIBILITY".equals(cid) && messages.size() >= 2) {
                    item.put("status", "CLEAR").put("reason", "已说明个人职责。");
                    itemEvidence.addObject()
                        .put("questionMessageId", messages.get(0).path("id").asText())
                        .put("answerMessageId", messages.get(1).path("id").asText())
                        .put("questionQuote", mainQuestion)
                        .put("answerQuote", mainAnswer);
                } else {
                    item.put("status", "UNCOVERED").put("reason", "本场未覆盖该项经历证据。");
                }
            }
        }
        return report;
    }
}
