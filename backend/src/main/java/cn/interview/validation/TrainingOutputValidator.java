package cn.interview.validation;

import cn.interview.client.training.TrainingModelClient;
import cn.interview.client.training.ModelTask;
import cn.interview.common.ContentHash;
import cn.interview.exception.RecoveryException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.*;

import org.springframework.stereotype.Component;

/**
 * 引用只能定位本次固定快照；不按模型返回的路径读取文件。
 */
@Component
public class TrainingOutputValidator {
    final ObjectMapper json;

    public TrainingOutputValidator(ObjectMapper json) {
        this.json = json;
    }

    RecoveryException invalid() {
        return TrainingModelClient.failed("MODEL_INVALID_OUTPUT", "模型输出结构或来源引用不合法，没有保存为有效结果。");
    }

    void keys(JsonNode object, String... allowed) {
        if (!object.isObject()) throw invalid();
        var set = Set.of(allowed);
        object.fieldNames().forEachRemaining(k -> {
            if (!set.contains(k)) throw invalid();
        });
    }

    void strings(JsonNode value) {
        if (!value.isArray() || value.size() > 30) throw invalid();
        for (JsonNode s : value)
            if (!s.isTextual() || s.asText().isBlank() || s.asText().length() > 4000) throw invalid();
    }

    Set<String> rules(JsonNode input) {
        var result = new HashSet<String>();
        for (JsonNode rule : input.path("rubric")) result.add(rule.path("checkId").asText());
        return result;
    }

    ObjectNode ref(JsonNode ref, JsonNode input, String onlySnapshot, Set<String> checkIds) {
        keys(ref, "kind", "snapshotId", "sha256", "start", "end", "quote", "checkId");
        String sid = ref.path("snapshotId").asText();
        JsonNode source = null;
        for (JsonNode s : input.path("snapshots")) if (s.path("id").asText().equals(sid)) source = s;
        if (source == null || (onlySnapshot != null && !sid.equals(onlySnapshot))) throw invalid();
        String text = source.path("text").asText(), hash = ContentHash.sha(text);
        if (ref.has("sha256") && !ref.path("sha256").asText().equals(hash)) throw invalid();
        var out = ((ObjectNode) ref).deepCopy().put("sha256", hash);
        int start, end;
        if (ref.path("kind").asText().equals("QUOTE")) {
            String quote = ref.path("quote").asText();
            start = text.indexOf(quote);
            end = start + quote.length();
            if (quote.isBlank() || start < 0 || text.indexOf(quote, start + 1) >= 0) throw invalid();
            if (ref.has("start") && (!ref.path("start").isIntegralNumber() || ref.path("start").asInt() != start) || ref.has("end") && (!ref.path("end").isIntegralNumber() || ref.path("end").asInt() != end))
                throw invalid();
        } else if (ref.path("kind").asText().equals("ABSENCE_CHECK")) {
            if (ref.has("quote") || !checkIds.contains(ref.path("checkId").asText()) || !ref.path("start").isIntegralNumber() || ref.path("start").asInt() != 0 || !ref.path("end").isIntegralNumber() || ref.path("end").asInt() != text.length())
                throw invalid();
            start = 0;
            end = text.length();
        } else throw invalid();
        if (start > 0 && Character.isLowSurrogate(text.charAt(start)) || end < text.length() && Character.isLowSurrogate(text.charAt(end)))
            throw invalid();
        return out.put("start", start).put("end", end);
    }

    JsonNode refs(JsonNode refs, JsonNode input, String onlySnapshot, Set<String> ids) {
        if (!refs.isArray() || refs.size() > 30) throw invalid();
        var out = json.createArrayNode();
        for (JsonNode r : refs) out.add(ref(r, input, onlySnapshot, ids));
        return out;
    }

    ObjectNode evaluation(JsonNode raw, JsonNode input, String answerId) {
        keys(raw, "checks", "correct", "incorrect", "missing", "uncertain", "suggestions");
        var out = ((ObjectNode) raw).deepCopy();
        var valid = rules(input);
        var seen = new HashSet<String>();
        if (!raw.path("checks").isArray() || raw.path("checks").size() != valid.size()) throw invalid();
        for (JsonNode check : out.path("checks")) {
            keys(check, "checkId", "status", "explanation", "evidenceRefs");
            String id = check.path("checkId").asText(), status = check.path("status").asText();
            if (!valid.contains(id) || !seen.add(id) || !Set.of("MET", "GAP", "UNCERTAIN").contains(status) || !check.path("explanation").isTextual() || check.path("explanation").asText().isBlank() || check.path("explanation").asText().length() > 4000)
                throw invalid();
            var evidence = refs(check.path("evidenceRefs"), input, answerId, valid);
            ((ObjectNode) check).set("evidenceRefs", evidence);
            if (!status.equals("UNCERTAIN") && evidence.isEmpty()) throw invalid();
            if (status.equals("MET")) {
                boolean quote = false;
                for (JsonNode r : evidence) if (r.path("kind").asText().equals("QUOTE")) quote = true;
                if (!quote) throw invalid();
            }
            for (JsonNode r : evidence)
                if (r.path("kind").asText().equals("ABSENCE_CHECK") && !r.path("checkId").asText().equals(id))
                    throw invalid();
        }
        for (String key : List.of("correct", "incorrect", "missing", "uncertain", "suggestions"))
            strings(out.path(key));
        return out;
    }

    ObjectNode comparison(JsonNode raw, ObjectNode input) {
        keys(raw, "fixed", "remaining", "newIssues", "suggestions");
        var out = ((ObjectNode) raw).deepCopy();
        var valid = rules(input);
        for (String category : List.of("fixed", "remaining", "newIssues")) {
            if (!out.path(category).isArray() || out.path(category).size() > valid.size()) throw invalid();
            var seen = new HashSet<String>();
            for (JsonNode issue : out.path(category)) {
                keys(issue, "checkId", "description", "leftEvidenceRefs", "rightEvidenceRefs");
                String id = issue.path("checkId").asText();
                if (!valid.contains(id) || !seen.add(id) || !issue.path("description").isTextual() || issue.path("description").asText().isBlank())
                    throw invalid();
                String left = checkStatus(input.path("leftEvaluation"), id), right = checkStatus(input.path("rightEvaluation"), id);
                if (category.equals("fixed") && (!left.equals("GAP") || !right.equals("MET")) || category.equals("newIssues") && (!left.equals("MET") || !right.equals("GAP")))
                    throw invalid();
                var l = refs(issue.path("leftEvidenceRefs"), input, input.path("leftSnapshotId").asText(), valid);
                var r = refs(issue.path("rightEvidenceRefs"), input, input.path("rightSnapshotId").asText(), valid);
                if (l.isEmpty() || r.isEmpty()) throw invalid();
                ((ObjectNode) issue).set("leftEvidenceRefs", l);
                ((ObjectNode) issue).set("rightEvidenceRefs", r);
                for (JsonNode refs : List.of(l, r))
                    for (JsonNode ref : refs)
                        if (ref.path("kind").asText().equals("ABSENCE_CHECK") && !ref.path("checkId").asText().equals(id))
                            throw invalid();
                boolean leftQuote = false, rightQuote = false;
                for (JsonNode ref : l) leftQuote |= ref.path("kind").asText().equals("QUOTE");
                for (JsonNode ref : r) rightQuote |= ref.path("kind").asText().equals("QUOTE");
                if (category.equals("fixed") && !rightQuote || category.equals("newIssues") && !leftQuote || category.equals("remaining") && left.equals("MET") && right.equals("MET"))
                    throw invalid();
                if (!category.equals("remaining") && input.path("leftAnswer").asText().equals(input.path("rightAnswer").asText()))
                    throw invalid();
            }
        }
        strings(out.path("suggestions"));
        return out;
    }

    String checkStatus(JsonNode evaluation, String id) {
        for (JsonNode check : evaluation.path("checks"))
            if (check.path("checkId").asText().equals(id)) return check.path("status").asText();
        return "UNKNOWN";
    }

    ObjectNode story(ObjectNode raw, ObjectNode input) {
        keys(raw, "fields", "expressionDraft", "pendingFacts");
        strings(raw.path("pendingFacts"));
        if (!raw.path("fields").isObject() || !raw.path("expressionDraft").isTextual() || raw.path("expressionDraft").asText().length() > 6000)
            throw invalid();
        var out = raw.deepCopy();
        var expected = new HashSet<String>();
        input.path("templateFields").forEach(f -> expected.add(f.asText()));
        var actual = new HashSet<String>();
        raw.path("fields").fieldNames().forEachRemaining(actual::add);
        if (!expected.equals(actual)) throw invalid();
        int total = 0;
        for (String key : expected) {
            keys(out.path("fields").path(key), "text", "originType", "sourceRefs");
            var field = (ObjectNode) out.path("fields").path(key);
            if (!field.path("text").isTextual()) throw invalid();
            String text = field.path("text").asText(), origin = field.path("originType").asText();
            total += text.length();
            var refs = refs(field.path("sourceRefs"), input, null, Set.of());
            field.set("sourceRefs", refs);
            if (origin.equals("MISSING")) {
                if (!text.isEmpty() || !refs.isEmpty()) throw invalid();
            } else if (Set.of("MATERIAL_QUOTE", "USER_ASSERTION").contains(origin)) {
                if (text.isBlank() || refs.isEmpty()) throw invalid();
                boolean exact = false;
                for (JsonNode ref : refs) {
                    if (!ref.path("kind").asText().equals("QUOTE")) throw invalid();
                    for (JsonNode snapshot : input.path("snapshots"))
                        if (snapshot.path("id").asText().equals(ref.path("snapshotId").asText())) {
                            String purpose = snapshot.path("purpose").asText();
                            if (origin.equals("MATERIAL_QUOTE") && !purpose.equals("MATERIAL") || origin.equals("USER_ASSERTION") && !purpose.equals("USER_ASSERTION"))
                                throw invalid();
                        }
                    exact |= text.equals(ref.path("quote").asText());
                }
                if (!exact) throw invalid();
            } else throw invalid();
        }
        if (total > 6000) throw invalid();
        var numbers = new HashSet<String>();
        var p = java.util.regex.Pattern.compile("[0-9０-９]+(?:[.,][0-9０-９]+)?");
        for (JsonNode snapshot : input.path("snapshots")) {
            var m = p.matcher(snapshot.path("text").asText());
            while (m.find()) numbers.add(m.group());
        }
        var m = p.matcher(raw.path("expressionDraft").asText());
        while (m.find()) if (!numbers.contains(m.group())) throw invalid();
        return out;
    }

    public ObjectNode validate(ModelTask task, ObjectNode input, ObjectNode raw) {
        return switch (task) {
            case PRACTICE_EVALUATOR -> evaluation(raw, input, input.path("answerSnapshotId").asText());
            case PRACTICE_PAIR_EVALUATOR -> {
                keys(raw, "leftEvaluation", "rightEvaluation", "comparison");
                var out = json.createObjectNode();
                var l = evaluation(raw.path("leftEvaluation"), input, input.path("leftSnapshotId").asText());
                var r = evaluation(raw.path("rightEvaluation"), input, input.path("rightSnapshotId").asText());
                var both = input.deepCopy();
                both.set("leftEvaluation", l);
                both.set("rightEvaluation", r);
                out.set("leftEvaluation", l);
                out.set("rightEvaluation", r);
                out.set("comparison", comparison(raw.path("comparison"), both));
                yield out;
            }
            case STORY_DRAFTER -> story(raw, input);
            case REVIEW_GAP_QUESTION -> ReviewGapOutputValidator.validate(raw, input);
            case PROJECT_GAP_QUESTION -> ProjectGapOutputValidator.validate(raw, input);
        };
    }
}
