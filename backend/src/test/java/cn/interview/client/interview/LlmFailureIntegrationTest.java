package cn.interview.client.interview;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.llm.provider=openai","app.llm.api-key=test-only-key","app.llm.model=test-model","app.llm.timeout-seconds=1","app.llm.reasoning-effort=high"})
@AutoConfigureMockMvc
class LlmFailureIntegrationTest {
    static final AtomicReference<String> BODY=new AtomicReference<>();
    static final AtomicReference<String> REQUEST=new AtomicReference<>();
    static volatile int code=200;
    static volatile boolean delayed=false;
    static HttpServer server;
    static String data;
    static {
        try {
            data=Files.createTempDirectory("llm-test-").toString();
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/v1/chat/completions",exchange->{
                REQUEST.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
                if(delayed) { try { Thread.sleep(1500); } catch(InterruptedException ignored) { Thread.currentThread().interrupt(); } }
                byte[] response=BODY.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(code,response.length);exchange.getResponseBody().write(response);exchange.close();
            });server.start();
        } catch(Exception e) {throw new RuntimeException(e);}
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("app.data-dir",()->data);r.add("app.llm.base-url",()->"http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
    }
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired FocusedInterviewModelClient llm;
    @BeforeEach void reset(){code=200;delayed=false;}
    void output(String content) throws Exception { BODY.set(json.writeValueAsString(Map.of("choices",new Object[]{Map.of("message",Map.of("content",content))}))); }
    @Test void configuredReasoningEffortReachesPredictorTask() throws Exception {
        output("{}");
        llm.call("predictor",json.createObjectNode());
        assertThat(json.readTree(REQUEST.get()).path("reasoning_effort").asText()).isEqualTo("high");
    }
    @Test void blankReasoningEffortPreservesProviderDefault() throws Exception {
        output("{}");
        FocusedInterviewModelClient defaultClient=new FocusedInterviewModelClient(json,"openai","http://127.0.0.1:"+server.getAddress().getPort()+"/v1","test-only-key","test-model",1,"");
        defaultClient.call("predictor",json.createObjectNode());
        assertThat(json.readTree(REQUEST.get()).has("reasoning_effort")).isFalse();
    }
    @Test void unsupportedLegacyTasksAreRejected() {
        for(String task:new String[]{"planner","interviewer","evaluator"}) {
            assertThatThrownBy(()->llm.call(task,json.createObjectNode()))
                .isInstanceOf(cn.interview.exception.ApiException.class);
        }
    }
    @Test void malformedPredictorJsonDoesNotLeakUpstream() throws Exception {
        output("not json test-only-key");
        assertThatThrownBy(()->llm.call("predictor",json.createObjectNode()))
            .isInstanceOf(cn.interview.exception.ApiException.class)
            .hasMessageNotContaining("test-only-key");
    }
    @Test void trailingModelContentCannotPassAsValidJson() throws Exception {
        output("{\"questions\":[],\"risks\":[]} 非法尾部内容");
        assertThatThrownBy(()->llm.call("predictor",json.createObjectNode()))
            .isInstanceOf(cn.interview.exception.ApiException.class);
    }
    @Test void timeoutIsExplicitWithoutFakeResults() throws Exception {
        output("{}");delayed=true;
        assertThatThrownBy(()->llm.call("predictor",json.createObjectNode()))
            .isInstanceOf(cn.interview.exception.ApiException.class);
    }
    @Test void rateLimitErrorDoesNotLeakUpstream() {
        code=429;BODY.set("secret upstream diagnostic test-only-key");
        assertThatThrownBy(()->llm.call("predictor",json.createObjectNode()))
            .isInstanceOf(cn.interview.exception.ApiException.class)
            .hasMessageNotContaining("test-only-key");
    }

}
