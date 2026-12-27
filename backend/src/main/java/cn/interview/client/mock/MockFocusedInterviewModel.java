package cn.interview.client.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** 仅在显式 LLM_PROVIDER=mock 时启用，验证简历押题编排与界面，不代表真实模型质量。 */
public final class MockFocusedInterviewModel {
    final ObjectMapper json;
    public MockFocusedInterviewModel(ObjectMapper json) { this.json = json; }

    public ObjectNode generate(String task, ObjectNode input) {
        if ("predictor".equals(task)) return predict(input);
        throw new IllegalArgumentException("未知测试任务");
    }

    ObjectNode predict(ObjectNode in) {
        ObjectNode out = json.createObjectNode();
        ArrayNode questions = out.putArray("questions");
        String context = in.path("context").asText();
        String evidence = context.substring(0, Math.min(120, context.length()));
        String[] topics = {"项目职责", "整体架构", "技术选型", "核心流程", "数据一致性", "异常处理", "性能指标", "测试验证", "方案权衡", "项目改进"};
        for (String topic : topics) {
            ObjectNode q = questions.addObject()
                .put("question", "请结合简历中你的实际工作，说明" + topic + "，并提供可以核实的细节？")
                .put("evidence", evidence)
                .put("knowledgePoint", topic)
                .put("priority", "高")
                .put("answerOutline", "测试示意：说明背景、个人职责、实现过程、证据与局限；未记录的信息标记需要补充。");
            q.putArray("followUps").add("你的具体职责是什么？").add("如何验证该结论？");
        }
        out.putArray("risks").add("测试模式不进行真实风险分析；项目指标、职责与成果需要本人确认。");
        return out;
    }
}
