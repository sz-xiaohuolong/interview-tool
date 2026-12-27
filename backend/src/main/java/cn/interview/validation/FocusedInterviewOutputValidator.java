package cn.interview.validation;

import cn.interview.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;

/** 简历押题输出与问题文本校验。 */
public final class FocusedInterviewOutputValidator {
    static String text(JsonNode n, String key, int max) {
        JsonNode v = n.path(key);
        if (!v.isTextual() || v.asText().isBlank() || v.asText().length() > max) throw invalid("缺少或无效的 " + key);
        String value = v.asText().strip();
        ((ObjectNode) n).put(key, value);
        return value;
    }

    static void array(JsonNode n, String key, int min, int max) {
        JsonNode a = n.path(key);
        if (!a.isArray() || a.size() < min || a.size() > max) throw invalid(key + " 数量不符合约束");
    }

    static void strings(JsonNode n, String key, int min, int max) {
        array(n, key, min, max);
        for (JsonNode v : n.path(key))
            if (!v.isTextual() || v.asText().isBlank() || v.asText().length() > 4000)
                throw invalid(key + " 必须为非空文本数组");
    }

    public static String question(JsonNode q, String field) {
        String text = text(q, field, 1800);
        if (text.matches("(?s).*(标准答案|参考答案|正确答案是|回答思路[:：]).*"))
            throw invalid("正式面试问题包含答案提示");
        return text;
    }

    static void evidence(String evidence, String context) {
        if (!evidence.equals("需要补充") && !context.contains(evidence))
            throw invalid("依据不在提供的资料或原始回答中");
    }

    public static void prediction(ObjectNode p, String context) {
        array(p, "questions", 10, 10);
        strings(p, "risks", 0, 20);
        for (JsonNode q : p.path("questions")) {
            question(q, "question");
            evidence(text(q, "evidence", 2000), context);
            text(q, "knowledgePoint", 300);
            String priority = text(q, "priority", 20);
            if (!List.of("高", "中", "低", "HIGH", "MEDIUM", "LOW").contains(priority)) throw invalid("押题优先级无效");
            text(q, "answerOutline", 4000);
            strings(q, "followUps", 1, 5);
        }
    }

    static ApiException invalid(String detail) {
        return ApiException.model("模型输出未通过结构或事实边界校验（" + detail + "），请重试");
    }
}
