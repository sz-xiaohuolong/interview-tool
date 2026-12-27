package cn.interview.service.training;

import cn.interview.exception.RecoveryException;
import cn.interview.mapper.TrainingStore;
import cn.interview.service.material.ProjectEvidenceSource;
import cn.interview.task.ModelTaskRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.function.Function;
import java.util.function.Predicate;
import org.springframework.beans.factory.ObjectProvider;

/** 复盘补练与项目证据补练共用的查询、摘要视图与模式核对辅助。 */
final class GapPracticeSupport {
    private GapPracticeSupport() {}

    static ProjectEvidenceSource requireSource(ObjectProvider<ProjectEvidenceSource> sources, String kind, String missingMessage) {
        return sources.stream().filter(s -> s.supports(kind)).findFirst()
                .orElseThrow(() -> RecoveryException.invalid(missingMessage));
    }

    static void requireMockMatch(JsonNode source, ModelTaskRunner runner) {
        if (source.path("mock").asBoolean() != runner.isMock())
            throw RecoveryException.conflict("V2_MODEL_MODE_CHANGED", "来源与当前模型模式不同，请切回原模式");
    }

    static ObjectNode findCase(TrainingStore db, String sourceId, String origin, String kind, Predicate<ObjectNode> predicate) {
        for (String id : db.ids("v2_practice_cases", "source_id", sourceId)) {
            var row = db.get("v2_practice_cases", id);
            if (row.path("contextOrigin").asText().equals(origin)
                    && row.path("sourceSessionKind").asText().equals(kind)
                    && predicate.test(row)) return row;
        }
        return null;
    }

    static ObjectNode listCases(TrainingStore db, String sourceId, String origin, String kind, Function<ObjectNode, ObjectNode> mapper) {
        var out = db.object();
        var items = out.putArray("items");
        for (String id : db.ids("v2_practice_cases", "source_id", sourceId)) {
            var row = db.get("v2_practice_cases", id);
            if (row.path("contextOrigin").asText().equals(origin)
                    && row.path("sourceSessionKind").asText().equals(kind)) items.add(mapper.apply(row));
        }
        return out;
    }

    static ObjectNode baseView(TrainingStore db, ObjectNode row) {
        var out = db.object().put("caseId", row.path("id").asText())
                .put("sourceId", row.path("sourceId").asText())
                .put("status", row.path("status").asText());
        if (row.hasNonNull("operationId")) out.set("operationId", row.path("operationId"));
        var attempts = db.recentAttemptIds(row.path("id").asText());
        if (!attempts.isEmpty()) {
            var attempt = db.get("v2_practice_attempts", attempts.getFirst());
            out.putObject("latestAttempt").put("id", attempt.path("id").asText()).put("status", attempt.path("status").asText());
        }
        return out;
    }
}
