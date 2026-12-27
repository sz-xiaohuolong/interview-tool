package cn.interview.validation;

import cn.interview.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelValidationTest {
    final ObjectMapper json=new ObjectMapper();

    @Test void predictionPriorityIsNormalizedBeforeConsumption() {
        ObjectNode predictions=json.createObjectNode();predictions.putArray("risks");for(int n=0;n<10;n++) {var q=predictions.withArray("questions").addObject().put("question","如何解释事务？").put("evidence","需要补充").put("knowledgePoint","事务").put("priority"," 高 ").put("answerOutline","结合项目解释");q.putArray("followUps").add("如何验证？");}FocusedInterviewOutputValidator.prediction(predictions,"");assertThat(predictions.path("questions").get(0).path("priority").asText()).isEqualTo("高");
    }

    @Test void predictionQuestionsCannotContainReferenceAnswers() {
        ObjectNode predictions=json.createObjectNode();predictions.putArray("risks");for(int n=0;n<10;n++) {var q=predictions.withArray("questions").addObject().put("question","请解释事务？参考答案：事务满足 ACID。").put("evidence","需要补充").put("knowledgePoint","事务").put("priority","高").put("answerOutline","结合项目解释");q.putArray("followUps").add("如何验证？");}
        assertThatThrownBy(()->FocusedInterviewOutputValidator.prediction(predictions,"")).isInstanceOf(ApiException.class);
    }

    @Test void singleQuestionValidatorRejectsAnswerLeak() {
        ObjectNode q=json.createObjectNode().put("question","请解释事务？标准答案：ACID。");
        assertThatThrownBy(()->FocusedInterviewOutputValidator.question(q,"question")).isInstanceOf(ApiException.class);
    }

}
