package cn.interview.task;

import cn.interview.Application;
import cn.interview.common.Models;
import cn.interview.exception.RecoveryException;
import cn.interview.mapper.SqliteStoreTestAccess;
import cn.interview.mapper.TrainingStore;
import cn.interview.service.training.PracticeService;
import cn.interview.testsupport.SyntheticTrainingData;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.*;

class TrainingRestartTest {
    ConfigurableApplicationContext start(java.nio.file.Path data){return new SpringApplicationBuilder(Application.class).web(org.springframework.boot.WebApplicationType.NONE).run("--app.data-dir="+data,"--app.llm.provider=mock","--app.training.enabled=true","--spring.main.banner-mode=off","--logging.level.root=ERROR");}
    @Test void restartMarksPersistedPendingFeedbackInterruptedAndRejectsOldGeneration(){
        var data=SyntheticTrainingData.migrated();String aid,gid,opid;ObjectNode oldOperation;
        try(var app=start(data)){
            var db=app.getBean(TrainingStore.class);var practice=app.getBean(PracticeService.class);
            var c=db.object().put("familyId",Models.id()).put("caseVersion",1).put("sourceKind","SESSION").put("sourceId","synthetic").put("question","合成重启问题：解释事务边界").put("context","").put("mock",true).put("analysisExposure","UNKNOWN");
            var rules=c.putArray("rubric");for(String r:new String[]{"SCOPE","REASONING","COVERAGE","EXPRESSION"})rules.addObject().put("checkId",r).put("description","检查点 "+r);
            c.putArray("priorDialogue");db.atomic(()->db.insert("v2_practice_cases",c));
            var attempt=practice.attempt(c.path("id").asText(),db.object().put("requestId",Models.id()).put("exposureDeclaration","UNKNOWN")).body();
            aid=attempt.path("id").asText();
            var submitted=practice.submit(aid,db.object().put("requestId",Models.id()).put("expectedVersion",0).put("answer","合成重启回答：事务确保原子性。"));
            gid=submitted.path("primaryGroupId").asText();
            var group=db.get("v2_practice_evaluation_groups",gid);opid=group.path("operationId").asText();
            group.put("status","RUNNING");group.remove("result");
            var a=db.get("v2_practice_attempts",aid);a.put("status","EVALUATING");
            db.atomic(()->{db.save("v2_practice_evaluation_groups",group,group.path("revision").asInt());db.save("v2_practice_attempts",a,a.path("revision").asInt());return null;});
            oldOperation=db.get("v2_operations",opid).put("state","RUNNING").put("expectedRevision",group.path("revision").asInt());
            SqliteStoreTestAccess.jdbc(db.database()).update("UPDATE v2_operations SET state='RUNNING',expected_revision=?,payload=? WHERE id=?",group.path("revision").asInt(),db.encode(oldOperation),opid);
        }
        try(var app=start(data)){
            var db=app.getBean(TrainingStore.class);var runner=app.getBean(ModelTaskRunner.class);
            assertThat(db.get("v2_practice_evaluation_groups",gid).path("status").asText()).isEqualTo("INTERRUPTED");
            assertThat(db.get("v2_practice_attempts",aid).path("status").asText()).isEqualTo("INTERRUPTED");
            assertThat(db.get("v2_operations",opid).path("state").asText()).isEqualTo("INTERRUPTED");
            runner.retry(opid,db.object().put("requestId",Models.id()).put("expectedGeneration",0));
            var recovered=db.get("v2_practice_evaluation_groups",gid);
            assertThat(recovered.path("status").asText()).isEqualTo("READY");
            assertThat(db.get("v2_practice_attempts",aid).path("status").asText()).isEqualTo("READY");
            assertThatThrownBy(()->runner.execute(oldOperation)).isInstanceOfSatisfying(RecoveryException.class,e->assertThat(e.code).isEqualTo("V2_OPERATION_SUPERSEDED"));
            assertThat(db.get("v2_practice_evaluation_groups",gid)).isEqualTo(recovered);
        }
    }
}
