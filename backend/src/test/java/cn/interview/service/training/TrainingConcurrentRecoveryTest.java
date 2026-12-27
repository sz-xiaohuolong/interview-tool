package cn.interview.service.training;

import cn.interview.Application;
import cn.interview.common.Models;
import cn.interview.exception.RecoveryException;
import cn.interview.mapper.SqliteStoreTestAccess;
import cn.interview.mapper.TrainingStore;
import cn.interview.task.ModelTaskRunner;
import cn.interview.testsupport.SyntheticTrainingData;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.*;

class TrainingConcurrentRecoveryTest {
    ConfigurableApplicationContext start(java.nio.file.Path data, String url) {
        return new SpringApplicationBuilder(Application.class).web(WebApplicationType.NONE).run(
            "--app.data-dir="+data,"--app.training.enabled=true","--app.llm.provider=openai",
            "--app.llm.base-url="+url,"--app.llm.api-key=synthetic-key","--app.llm.model=synthetic-model",
            "--app.llm.reasoning-effort=high","--app.llm.timeout-seconds=20",
            "--spring.main.banner-mode=off","--logging.level.root=ERROR");
    }

    @ParameterizedTest @CsvSource({"200","429"})
    void delayedHttpResultCannotReplaceRunningRetryAfterContextRestart(int oldStatus) throws Exception {
        var firstArrived=new CountDownLatch(1);var releaseFirst=new CountDownLatch(1);var secondArrived=new CountDownLatch(1);var releaseSecond=new CountDownLatch(1);var calls=new AtomicInteger();
        var json=new ObjectMapper();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        try(var workers=Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(workers);
            server.createContext("/v1/chat/completions",exchange->{
                try(exchange) {
                    exchange.getRequestBody().readAllBytes();int ordinal=calls.incrementAndGet();
                    var arrived=ordinal==1?firstArrived:secondArrived;var release=ordinal==1?releaseFirst:releaseSecond;
                    arrived.countDown();if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException("合成响应未被释放");
                    var feedback=json.createObjectNode();String marker=ordinal==1?"第一代旧反馈":"第二代有效反馈";
                    var checks=feedback.putArray("checks");
                    for(String check:new String[]{"SCOPE","REASONING","COVERAGE","EXPRESSION"})checks.addObject().put("checkId",check).put("status","UNCERTAIN").put("explanation",marker).putArray("evidenceRefs");
                    for(String field:new String[]{"correct","incorrect","missing","uncertain","suggestions"})feedback.putArray(field);
                    byte[] body=json.writeValueAsBytes(Map.of("model","synthetic-model","choices",new Object[]{Map.of("finish_reason","stop","message",Map.of("content",feedback.toString()))}));
                    exchange.sendResponseHeaders(ordinal==1?oldStatus:200,body.length);exchange.getResponseBody().write(body);
                } catch(InterruptedException interrupted) {Thread.currentThread().interrupt();}
            });
            server.start();String url="http://127.0.0.1:"+server.getAddress().getPort()+"/v1";
            var data=SyntheticTrainingData.migrated();var firstApp=start(data,url);
            try {
                var db=firstApp.getBean(TrainingStore.class);var practice=firstApp.getBean(PracticeService.class);
                var c=db.object().put("familyId",Models.id()).put("caseVersion",1).put("sourceKind","SESSION").put("sourceId","synthetic").put("question","合成问题：解释事务边界").put("context","").put("mock",false).put("analysisExposure","UNKNOWN");c.set("rubric",practice.rubric());c.putArray("priorDialogue");db.atomic(()->db.insert("v2_practice_cases",c));
                ObjectNode session=practice.attempt(c.path("id").asText(),db.object().put("requestId",Models.id()).put("exposureDeclaration","UNKNOWN")).body();
                ObjectNode request=db.object().put("requestId",Models.id()).put("expectedVersion",0).put("answer","不可覆盖的合成独立回答");
                String table="v2_practice_attempts";
                String sid=session.path("id").asText();
                Future<ObjectNode> oldRequest=workers.submit(()->practice.submit(sid,request));
                assertThat(firstArrived.await(5,TimeUnit.SECONDS)).isTrue();
                var pending=db.get(table,sid);String gid=pending.path("primaryGroupId").asText();
                String operation=db.get("v2_practice_evaluation_groups",gid).path("operationId").asText();
                assertThatThrownBy(()->practice.submit(sid,request)).isInstanceOfSatisfying(RecoveryException.class,e->assertThat(e.code).isEqualTo("V2_RESOURCE_BUSY"));
                var competing=request.deepCopy().put("requestId",Models.id());
                assertThatThrownBy(()->practice.submit(sid,competing)).isInstanceOfSatisfying(RecoveryException.class,e->assertThat(e.code).isEqualTo("MODEL_CAPACITY_BUSY"));
                assertThat(calls).hasValue(1);
                firstApp.close();
                try(var secondApp=start(data,url)) {
                    var currentDb=secondApp.getBean(TrainingStore.class);var runner=secondApp.getBean(ModelTaskRunner.class);
                    assertThat(currentDb.get("v2_operations",operation).path("state").asText()).isEqualTo("INTERRUPTED");
                    var recovered=currentDb.get(table,sid);
                    assertThat(recovered.path("status").asText()).isEqualTo("INTERRUPTED");
                    assertThat(currentDb.get("v2_practice_evaluation_groups",gid).path("status").asText()).isEqualTo("INTERRUPTED");
                    Future<ObjectNode> retry=workers.submit(()->runner.retry(operation,currentDb.object().put("requestId",Models.id()).put("expectedGeneration",0)));
                    assertThat(secondArrived.await(5,TimeUnit.SECONDS)).isTrue();
                    var running=currentDb.get("v2_operations",operation);var before=currentDb.get(table,sid);var groupBefore=currentDb.get("v2_practice_evaluation_groups",gid);
                    assertThat(running.path("state").asText()).isEqualTo("RUNNING");assertThat(running.path("generation").asInt()).isEqualTo(1);
                    releaseFirst.countDown();
                    assertThatThrownBy(()->oldRequest.get(5,TimeUnit.SECONDS)).isInstanceOfSatisfying(ExecutionException.class,e->assertThat(e.getCause()).isInstanceOfSatisfying(RecoveryException.class,cause->assertThat(cause.code).isEqualTo("V2_OPERATION_SUPERSEDED")));
                    assertThat(currentDb.get("v2_operations",operation)).isEqualTo(running);
                    assertThat(currentDb.get(table,sid)).isEqualTo(before);
                    assertThat(currentDb.get("v2_practice_evaluation_groups",gid)).isEqualTo(groupBefore);
                    releaseSecond.countDown();retry.get(5,TimeUnit.SECONDS);
                    var accepted=currentDb.get(table,sid);
                    assertThat(accepted.path("status").asText()).isEqualTo("READY");assertThat(accepted.path("answerText").asText()).isEqualTo("不可覆盖的合成独立回答");assertThat(accepted.path("primaryGroupId").asText()).isEqualTo(gid);
                    accepted=currentDb.get("v2_practice_evaluation_groups",gid);
                    for(String t:new String[]{"v2_practice_attempts","v2_practice_evaluation_groups"})assertThat(SqliteStoreTestAccess.jdbc(currentDb.database()).queryForObject("SELECT count(*) FROM "+t,Integer.class)).isEqualTo(1);
                    assertThat(accepted.toString()).contains("第二代有效反馈").doesNotContain("第一代旧反馈");
                    assertThat(currentDb.get("v2_operations",operation).path("generation").asInt()).isEqualTo(1);
                    assertThat(currentDb.get("v2_operations",operation).path("state").asText()).isEqualTo("SUCCEEDED");
                    assertThat(calls).hasValue(2);
                }
            } finally {releaseFirst.countDown();releaseSecond.countDown();firstApp.close();server.stop(0);}
        } finally {releaseFirst.countDown();releaseSecond.countDown();server.stop(0);}
    }
}
