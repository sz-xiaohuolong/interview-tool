package cn.interview.service.training;

import cn.interview.client.training.ModelTask;
import cn.interview.common.Models;
import cn.interview.exception.RecoveryException;
import cn.interview.mapper.TrainingStore;
import cn.interview.testsupport.SyntheticTrainingData;
import cn.interview.validation.TrainingOutputValidator;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"app.llm.provider=mock","app.training.enabled=true"})
class TrainingEvidenceBoundaryTest {
    static final Path DATA=SyntheticTrainingData.migrated();
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){r.add("app.data-dir",DATA::toString);}
    @Autowired TrainingStore db;
    @Autowired TrainingOutputValidator validator;
    @Autowired StoryService stories;
    @Test void modelDraftIsNotConvertedIntoUserFactOnRegeneration(){
        var raw=db.object();raw.putObject("result").put("text","团队达成未确认成果").put("originType","MODEL_DRAFT");
        var b=db.object().put("requestId",Models.id()).put("templateKind","STAR");b.set("fields",raw);
        var s=stories.create(b).body();var manifest=stories.prepare(s.path("id").asText(),db.object().put("requestId",Models.id()).put("expectedVersion",0)).body();
        for(var snapshot:manifest.path("snapshots"))assertThat(snapshot.path("text").asText()).doesNotContain("团队达成未确认成果");
        var confirmations=db.object();for(String key:StoryService.FIELDS.get("STAR"))confirmations.putObject(key).put("notApplicable",true).put("reason","暂缺");
        var confirm=db.object().put("requestId",Models.id()).put("expectedVersion",0).put("storyVersion",1);confirm.set("confirmations",confirmations);
        assertThatThrownBy(()->stories.confirm(s.path("id").asText(),confirm)).isInstanceOf(RecoveryException.class);
    }
    @Test void malformedStoryFieldReturnsValidationError(){
        var in=db.object();in.putArray("templateFields").add("action");in.putArray("snapshots");var raw=db.object().put("expressionDraft","");raw.putArray("pendingFacts");raw.putObject("fields").put("action","非法字符串字段");
        assertThatThrownBy(()->validator.validate(ModelTask.STORY_DRAFTER,in,raw)).isInstanceOf(RecoveryException.class);
    }
}
