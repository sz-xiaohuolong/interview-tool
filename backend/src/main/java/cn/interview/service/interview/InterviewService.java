package cn.interview.service.interview;

import cn.interview.client.interview.InterviewModelGateway;
import cn.interview.domain.interview.InterviewFlowPolicy;
import cn.interview.domain.interview.InterviewInputBudget;
import cn.interview.domain.interview.InterviewProgress;
import cn.interview.entity.Material;
import cn.interview.exception.ApiException;
import cn.interview.mapper.InterviewSessionStore;
import cn.interview.mapper.SqliteStore;
import cn.interview.service.knowledge.KnowledgeService;
import cn.interview.service.material.MaterialService;
import cn.interview.service.material.ProjectEvidenceService;
import cn.interview.service.material.ProjectEvidenceSource;
import cn.interview.service.model.ModelConfigurationService;
import cn.interview.validation.FocusedInterviewOutputValidator;
import cn.interview.validation.InterviewOutputValidator;
import cn.interview.service.source.CodeExplorationService;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 编排本场准备、检索、限时追问与终审；网络等待不占用存储锁。 */
@Service
public class InterviewService implements ProjectEvidenceSource {
  private final InterviewSessionStore store;
  private final ObjectMapper json;
  private final MaterialService materials;
  private final InterviewModelGateway model;
  private final KnowledgeService knowledge;
  private final InterviewOutputValidator validator;
  private final Environment env;
  private cn.interview.service.model.ModelConfigurationService modelSettings;

  @Autowired
  void modelSettings(cn.interview.service.model.ModelConfigurationService settings) { this.modelSettings = settings; }
  private CodeExplorationService source;
  @Autowired void source(CodeExplorationService service){this.source=service;}
  private SqliteStore sqlite;
  @Autowired void sqlite(SqliteStore store){this.sqlite=store;}
  private final long fastDeadline;
  private final Clock clock;
  private final InterviewProgress progress;
  private final ProjectEvidenceService evidence;
  private final AgentPracticePlanner agentPractice;
  private final ExecutorService slow =
      new ThreadPoolExecutor(
          1,
          1,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(8),
          new ThreadPoolExecutor.AbortPolicy());
  private final ExecutorService fast =
      new ThreadPoolExecutor(
          2,
          2,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(8),
          new ThreadPoolExecutor.AbortPolicy());
  private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();
  private final Map<String, Future<?>> jobs = new ConcurrentHashMap<>();
  private static final Set<String> BUSY = Set.of("QUEUED", "PREPARING", "ANSWERING", "REPORTING");
  private static final int MAX_CALLS = 128;
  private static final int MAX_DECLARED_OUTPUT = 400_000;
  private static final Map<String, Integer> TOKENS =
      Map.of("ANALYZE", 2500, "PLAN", 6500, "FOLLOWUP", 800, "REVIEW", 10000);

  public InterviewService(
      InterviewSessionStore store,
      ObjectMapper json,
      MaterialService materials,
      InterviewModelGateway model,
      KnowledgeService knowledge,
      InterviewOutputValidator validator,
      Environment env,
      @Value("${app.interview.followup-deadline-ms:31000}") long fastDeadline) {
    this(store, json, materials, model, knowledge, validator, env, fastDeadline, Clock.systemUTC());
  }

  @Autowired
  public InterviewService(InterviewSessionStore store, ObjectMapper json, MaterialService materials,
      InterviewModelGateway model, KnowledgeService knowledge, InterviewOutputValidator validator, Environment env,
      @Value("${app.interview.followup-deadline-ms:31000}") long fastDeadline, ObjectProvider<Clock> clocks) {
    this(store, json, materials, model, knowledge, validator, env, fastDeadline, clocks.getIfAvailable(Clock::systemUTC));
  }

  private InterviewService(InterviewSessionStore store, ObjectMapper json, MaterialService materials,
      InterviewModelGateway model, KnowledgeService knowledge, InterviewOutputValidator validator, Environment env,
      long fastDeadline, Clock clock) {
    this.clock = clock;
    this.progress = new InterviewProgress(json, clock);
    this.evidence = new ProjectEvidenceService(json);
    this.agentPractice = new AgentPracticePlanner(json, store);
    this.store = store;
    this.json = json;
    this.materials = materials;
    this.model = model;
    this.knowledge = knowledge;
    this.validator = validator;
    this.env = env;
    this.fastDeadline = Math.max(100, Math.min(fastDeadline, 121000));
  }

  public Map<String, Object> health() {
    if (modelSettings != null) {
      var connection = modelSettings.connection();
      return Map.of("enabled", true, "provider", connection.provider(), "configured", connection.configured(), "model", connection.model());
    }
    String provider = env.getProperty("app.llm.provider", "openai");
    return Map.of(
        "enabled",
        true,
        "provider",
        provider,
        "configured",
        provider.equals("mock") || !env.getProperty("app.llm.api-key", "").isBlank(),
        "model",
        env.getProperty("app.llm.model", ""));
  }

  private String now() {
    return clock.instant().toString();
  }

  private String text(JsonNode b, String field, int max, boolean required) {
    var n = b.path(field);
    if (n.isMissingNode() || n.isNull()) {
      if (required) throw ApiException.bad("请填写" + field);
      return "";
    }
    if (!n.isTextual() || n.asText().length() > max) throw ApiException.bad("字段格式或长度无效：" + field);
    String s = n.asText().strip();
    if (required && s.isBlank()) throw ApiException.bad("请填写" + field);
    return s;
  }

  private String hash(String input) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void save(ObjectNode s) {
    s.put("revision", s.path("revision").asInt() + 1).put("updatedAt", now());
    store.save(s);
  }

  public ObjectNode get(String id) {
    return publicView(store.get(id));
  }

  public synchronized ObjectNode agentPracticeOptions(JsonNode request) {
    if (!request.isObject()) throw ApiException.bad("练习配置必须为对象");
    // 此入口检查复习池，前端只需提交岗位、职级、题量与主题。
    var reviewRequest = ((ObjectNode) request).deepCopy().put("practicePreference", "REVIEW");
    return agentPractice.preview(reviewRequest);
  }

  public synchronized ObjectNode agentCoverage(String level) {
    return agentPractice.coverageSummary(level);
  }

  private void requireVisible(ObjectNode session) {
    if (session.hasNonNull("deletedAt")) throw ApiException.missing("面试不存在或已删除");
  }

  public synchronized void delete(String id) {
    var session = store.get(id);
    if (session.hasNonNull("deletedAt")) return;
    progress.stop(session);
    session.put("deletedAt", now()).put("generation", session.path("generation").asInt() + 1);
    save(session);
    var job = jobs.remove(id);
    if (job != null) job.cancel(true);
  }

  public ArrayNode list() {
    var out = json.createArrayNode();
    for (var s : store.list()) {
      if (s.hasNonNull("deletedAt")) continue;
      var row = json.createObjectNode();
      for (String k :
          List.of(
              "id",
              "status",
              "phase",
              "role",
              "level",
              "createdAt",
              "updatedAt",
              "mock",
              "resumeId",
              "jdId")) row.set(k, s.path(k));
      row.put("sessionType", InterviewFlowPolicy.forSession(s).name());
      int answered=0;
      for(var message:s.path("messages"))if(message.path("role").asText().equals("USER"))answered++;
      row.put("answerCount", answered);
      out.add(row);
    }
    return out;
  }

  private ObjectNode publicView(ObjectNode s) {
    requireVisible(s);
    var out = s.deepCopy();
    if(s.path("sourceCode").isObject())out.set("sourceCode",CodeExplorationService.summary(s.path("sourceCode")));
    for(var message:out.path("messages"))if(message instanceof ObjectNode m){m.put("hasCodeEvidence",!m.path("codeEvidenceIds").isEmpty());m.remove("codeEvidenceIds");}
    out.put("sessionType", InterviewFlowPolicy.forSession(s).name());
    if(!s.path("status").asText().equals("REPORT_READY"))out.remove("diagnostics");
    if (!s.path("status").asText().equals("REPORT_READY")) {
      for (var message : out.path("messages")) if (message instanceof ObjectNode object)
        object.remove(List.of("pointId", "pointTheme", "pointTitle", "pointReview", "seedQuestionId", "seedQuestionTitle", "seedQuestionUrl", "seedQuestionDifficulty"));
    }
    var usage = out.withObject("/usage");
    usage.put("maxCalls", MAX_CALLS);
    usage.put("usageIncomplete", usage.path("calls").asInt() > usage.path("reportedCalls").asInt());
    if (usage.hasNonNull("promptTokens") && usage.hasNonNull("completionTokens"))
      usage.put("totalTokens", usage.path("promptTokens").asLong() + usage.path("completionTokens").asLong());
    var actions = out.putArray("allowedActions");
    String state = s.path("status").asText(), pending = s.path("pendingStage").asText();
    if (state.equals("READY")) {
      actions.add("confirm").add("corrections").add("refresh");
    }
    if (state.equals("IN_PROGRESS")) {
      actions.add("answers").add("finish");
      if (InterviewProgress.enabled(s) && s.path("interviewMode").asText().equals("TIMED") && !progress.expired(s))
        actions.add("transcription-wait").add("transcription-resume");
    }
    if (state.equals("COMPLETED")) actions.add("finish");
    if (Set.of("FAILED", "INTERRUPTED").contains(state)) {
      String pendingCall = pending.equals("PREPARE") ? "ANALYZE" : pending;
      boolean reached = s.path("budgetReached").asBoolean() && !hasModelBudget(s, pendingCall);
      if (s.has("budgetReached")) out.put("budgetReached", reached);
      if (!reached) actions.add("retry");
      if(s.path("sourceCode").path("status").asText().equals("FAILED")&&s.path("messages").isEmpty())actions.add("continue-without-source");
      if (pending.equals("FOLLOWUP")) {
        actions.add("next").add("finish");
      }
      if (s.path("messages").isEmpty()) actions.add("corrections").add("refresh");
    }
    if (!Set.of("REPORT_READY", "CANCELLED").contains(state)) actions.add("cancel");
    if (canSkipStage(s)) actions.add("skip-stage");
    if (InterviewProgress.enabled(s)) {
      out.set("timing", progress.timing(s));
      out.set("stages", progress.stages(s));
    }
    out.remove("timingState");
    out.remove(
        List.of(
            "input",
            "agentPractice",
            "questions",
            "requests",
            "createHash",
            "createRequestId",
            "generation",
            "pendingStage",
            "questionIndex",
            "followUpCount",
            "backupsUsed",
            "currentQuestion",
            "answerSubmittedAt",
            "forceRefresh"));
    return out;
  }

  private boolean canSkipStage(JsonNode s) {
    String state = s.path("status").asText();
    return InterviewProgress.enabled(s) && InterviewProgress.STAGES.contains(s.path("stage").asText())
        && !progress.expired(s)
        && (Set.of("IN_PROGRESS", "ANSWERING").contains(state)
            || (Set.of("FAILED", "INTERRUPTED").contains(state) && s.path("pendingStage").asText().equals("FOLLOWUP")));
  }

  private boolean hasModelBudget(JsonNode s, String stage) {
    Integer outputLimit = TOKENS.get(stage);
    if (outputLimit == null) return false;
    boolean review = stage.equals("REVIEW");
    return s.path("usage").path("calls").asInt() < (review ? MAX_CALLS : MAX_CALLS - 1)
        && s.path("usage").path("declaredOutputLimit").asInt() + outputLimit
            <= MAX_DECLARED_OUTPUT - (review ? 0 : TOKENS.get("REVIEW"));
  }

  private record MaterialSnapshot(String text, boolean truncated, String name, String updatedAt) {}

  private MaterialSnapshot snapshot(String id, String kind) {
    if (id.isBlank()) return new MaterialSnapshot("", false, "", "");
    Material found =
        materials.list(kind).stream()
            .filter(m -> m.id().equals(id))
            .findFirst()
            .orElseThrow(() -> ApiException.bad("所选资料不存在或类型不匹配"));
    if (found.content().isBlank() && found.documents().stream().allMatch(d -> d.text().isBlank()))
      throw ApiException.bad("所选资料没有有效内容");
    var context = materials.context(found, "");
    return new MaterialSnapshot(
        context.text(), context.truncated(), found.name(), found.updatedAt());
  }

  private void configure(ObjectNode s, JsonNode b) {
    b = InterviewFlowPolicy.forSession(s).normalize((ObjectNode)b);
    String role = text(b, "role", 120, true), level = text(b, "level", 20, true);
    if (!Set.of("INTERN", "JUNIOR", "SENIOR").contains(level)) throw ApiException.bad("请选择有效职级");
    String resumeId = text(b, "resumeId", 100, false),
        jdId = text(b, "jdId", 100, false),
        jd = text(b, "jd", 10000, false);
    var resume = snapshot(resumeId, "RESUME");
    var jdSnapshot = snapshot(jdId, "JD");
    if (!jdId.isBlank()) jd = jdSnapshot.text();
    s.put("contextTruncated", resume.truncated() || jdSnapshot.truncated());
    int duration = b.path("durationMinutes").asInt(10);
    if (!Set.of(5, 10, 20).contains(duration)) throw ApiException.bad("目标时长请选择5、10或20分钟");
    s.put("role", role)
        .put("level", level)
        .put("resumeId", resumeId)
        .put("jdId", jdId)
        .put("durationMinutes", duration);
    var input =
        json.createObjectNode()
            .put("role", role)
            .put("level", level)
            .put("resume", resume.text())
            .put("jd", jd)
            .put("correction", s.path("input").path("correction").asText())
            .put("totalQuestions", duration == 5 ? 3 : duration == 20 ? 8 : 5);
    var snapshots = input.putObject("materialSnapshots");
    snapshots
        .putObject("resume")
        .put("id", resumeId)
        .put("name", resume.name())
        .put("updatedAt", resume.updatedAt())
        .put("sha256", hash(resume.text()))
        .put("truncated", resume.truncated());
    snapshots
        .putObject("jd")
        .put("id", jdId)
        .put("name", jdSnapshot.name())
        .put("updatedAt", jdSnapshot.updatedAt())
        .put("sha256", hash(jd))
        .put("truncated", jdSnapshot.truncated());
    input.put("sessionType", InterviewFlowPolicy.forSession(s).name());
    if(s.path("strategyVersion").asInt()==1)input.put("strategyVersion",1);
    var policy = InterviewFlowPolicy.forSession(s);
    if (InterviewProgress.enabled(s)) configureExperience(s, b, input);
    else if (policy == InterviewFlowPolicy.PROJECT) configureProject(s, b, input);
    else if (policy == InterviewFlowPolicy.SINGLE) configureSingle(s, b, input);
    else if (policy == InterviewFlowPolicy.QUICK) {
      int count=b.path("plannedQuestionCount").asInt(5);
      s.put("plannedQuestionCount",count).put("interviewMode","TRAINING");
      input.put("plannedQuestionCount",count).put("totalQuestions",count);
    }
    agentPractice.configure(s, b, input);
    input.put("snapshotHash", hash(input.toString()));
    s.set("input", input);
  }

  private boolean hasProjectEvidence(JsonNode s) {
    return InterviewProgress.enabled(s) || InterviewFlowPolicy.forSession(s) == InterviewFlowPolicy.PROJECT;
  }

  private void configureProject(ObjectNode s, JsonNode b, ObjectNode input) {
    String projectId = text(b, "projectId", 100, false), brief = text(b, "projectBrief", 6000, false);
    if(s.path("sourceCode").isObject()&&!s.path("projectId").asText().equals(projectId))throw ApiException.conflict("本场已保存仓库快照；更换主项目请新建面试");
    var project = snapshot(projectId, "PROJECT");
    if(!projectId.isBlank()&&!s.has("sourceCode")){
      var binding=materials.list("PROJECT").stream().filter(m->m.id().equals(projectId)).findFirst().orElseThrow().repository();
      var association=CodeExplorationService.association(binding);if(association!=null)s.set("sourceCode",association);
    }
    String content = projectId.isBlank() ? brief : project.text() + (brief.isBlank() ? "" : "\n本场补充：" + brief);
    if (content.isBlank()) throw ApiException.bad("项目深挖需要提供有效项目资料或项目简介");
    var main = json.createObjectNode().put("id", projectId.isBlank() ? "brief:" + s.path("id").asText() : projectId)
        .put("name", projectId.isBlank() ? "本场主项目" : project.name())
        .put("brief", content.substring(0, Math.min(content.length(), 6000)))
        .put("hypothetical", false);
    int count = b.path("plannedQuestionCount").asInt(5);
    s.put("interviewMode", "TRAINING").put("projectId", projectId).put("projectBrief", brief).put("plannedQuestionCount", count);
    s.set("mainProject", main);
    s.put("contextTruncated", s.path("contextTruncated").asBoolean() || project.truncated());
    input.put("experienceVersion", 1).put("project", content).put("plannedQuestionCount", count).put("totalQuestions", count);
    input.set("mainProject", main.deepCopy());
    var snapshot = ((ObjectNode) input.path("materialSnapshots")).putObject("project");
    snapshot.put("id", projectId).put("name", main.path("name").asText()).put("sha256", hash(content))
        .put("updatedAt", project.updatedAt()).put("truncated", project.truncated());
  }

  private void configureSingle(ObjectNode s, JsonNode b, ObjectNode input) {
    if (sqlite == null) throw ApiException.bad("当前运行环境不支持押题记录读取");
    String predictionId = text(b, "predictionId", 100, true), questionId = text(b, "questionId", 100, true);
    var prediction = sqlite.prediction(predictionId);
    if (prediction.path("mock").asBoolean() != s.path("mock").asBoolean())
      throw ApiException.bad("该押题结果与当前模型模式不同，请重新生成押题后练习");
    ObjectNode selected = null;
    for (JsonNode q : prediction.path("questions"))
      if (q.path("id").asText().equals(questionId)) selected = (ObjectNode) q;
    if (selected == null) throw ApiException.bad("所选问题不属于该押题列表");
    FocusedInterviewOutputValidator.question(selected, "question");
    String role = prediction.path("role").asText(s.path("role").asText());
    String context = prediction.path("context").asText("");
    s.put("role", role).put("predictionId", predictionId).put("predictionQuestionId", questionId)
        .put("plannedQuestionCount", 1).put("interviewMode", "TRAINING")
        .put("contextTruncated", prediction.path("contextTruncated").asBoolean());
    input.put("role", role).put("resume", context).put("plannedQuestionCount", 1).put("totalQuestions", 1);
    var summary = s.putObject("summary");
    summary.putArray("technicalStack").add(role);
    summary.putArray("responsibilities");
    summary.putArray("clarifications");
    summary.putArray("focus").add(selected.path("knowledgePoint").asText("简历押题单题深挖"));
    var q = json.createObjectNode()
        .put("id", UUID.randomUUID().toString())
        .put("question", selected.path("question").asText())
        .put("topic", selected.path("knowledgePoint").asText("简历押题"))
        .put("evidence", selected.path("evidence").asText("简历押题"))
        .put("personalized", true)
        .put("resumeBased", true);
    q.putArray("sourceIds");
    var backups = q.putArray("backups");
    for (JsonNode followUp : selected.path("followUps")) {
      if (followUp.isTextual() && !followUp.asText().isBlank() && backups.size() < 3)
        backups.addObject().put("question", followUp.asText().strip()).putArray("sourceIds");
    }
    if (backups.isEmpty()) backups.addObject().put("question", "能结合具体实现说明一个异常边界或验证方式吗？").putArray("sourceIds");
    s.putArray("questions").add(q);
  }

  private void configureExperience(ObjectNode s, JsonNode b, ObjectNode input) {
    String mode = b.has("interviewMode") ? text(b, "interviewMode", 20, true) : "TRAINING";
    if (!Set.of("TRAINING", "TIMED").contains(mode)) throw ApiException.bad("请选择训练或限时实战");
    int minutes = b.path("timeLimitMinutes").asInt(30);
    if ((b.has("timeLimitMinutes") && !b.path("timeLimitMinutes").isIntegralNumber())
        || !Set.of(20, 30, 45).contains(minutes)) throw ApiException.bad("实战时限请选择20、30或45分钟");
    String projectId = text(b, "projectId", 100, false), brief = text(b, "projectBrief", 6000, false);
    if(s.path("sourceCode").isObject()&&!s.path("projectId").asText().equals(projectId))throw ApiException.conflict("本场已保存仓库快照；更换主项目请新建面试");
    var project = snapshot(projectId, "PROJECT");
    if(!projectId.isBlank()&&!s.has("sourceCode")){
      var binding=materials.list("PROJECT").stream().filter(m->m.id().equals(projectId)).findFirst().orElseThrow().repository();
      var association=CodeExplorationService.association(binding);if(association!=null)s.set("sourceCode",association);
    }
    String content = projectId.isBlank() ? brief : project.text() + (brief.isBlank() ? "" : "\n本场补充：" + brief);
    var main = json.createObjectNode().put("id", projectId.isBlank() ? "brief:" + s.path("id").asText() : projectId)
        .put("name", projectId.isBlank() ? "本场主项目" : project.name())
        .put("brief", content.substring(0, Math.min(content.length(), 6000)))
        .put("hypothetical", content.isBlank());
    if (content.isBlank()) main.put("name", "假设场景，尚未提供真实项目");
    s.put("interviewMode", mode).put("timeLimitMinutes", minutes).put("projectId", projectId).put("projectBrief", brief);
    s.set("mainProject", main);
    s.put("contextTruncated", s.path("contextTruncated").asBoolean() || project.truncated());
    input.put("experienceVersion", 1).put("project", content);
    if (s.has("plannedQuestionCount") || b.has("plannedQuestionCount")) {
      JsonNode requested = b.path("plannedQuestionCount");
      int count = b.has("plannedQuestionCount") ? requested.asInt() : s.path("plannedQuestionCount").asInt(8);
      if ((b.has("plannedQuestionCount") && (!requested.isIntegralNumber() || !requested.canConvertToInt()))
          || !Set.of(8, 12).contains(count)) throw ApiException.bad("计划题量请选择8或12道主问题");
      s.put("plannedQuestionCount", count);
      input.put("plannedQuestionCount", count).put("totalQuestions", count);
    } else {
      // 旧场次重新准备时沿用原题量，不自动切换规划规则。
      input.put("totalQuestions", mode.equals("TIMED") ? 8 : Math.max(4, input.path("totalQuestions").asInt()));
    }
    input.set("mainProject", main.deepCopy());
    input.putArray("stageOrder").add("INTRO").add("PROJECT").add("TECHNICAL").add("QUESTIONS");
    var snapshot = ((ObjectNode) input.path("materialSnapshots")).putObject("project");
    snapshot.put("id", projectId).put("name", main.path("name").asText()).put("sha256", hash(content))
        .put("updatedAt", project.updatedAt()).put("truncated", project.truncated());
  }

  private void adoptResumeProject(ObjectNode s, ObjectNode input, JsonNode analysis) {
    if (!InterviewProgress.enabled(s) || !s.path("mainProject").path("hypothetical").asBoolean()) return;
    JsonNode candidate = analysis.path("mainProject");
    if (!candidate.isObject() || !candidate.path("brief").isTextual() || candidate.path("brief").asText().isBlank()) return;
    String brief = candidate.path("brief").asText(), resume = input.path("resume").asText();
    if (brief.length() > 6000 || !resume.contains(brief)) throw InterviewOutputValidator.invalid();
    String name = candidate.path("name").asText("简历中的主项目");
    if (name.isBlank() || name.length() > 120) throw InterviewOutputValidator.invalid();
    if (!resume.contains(name)) name = "简历中的主项目";
    var project = json.createObjectNode().put("id", "resume:" + s.path("resumeId").asText())
        .put("name", name).put("brief", brief).put("hypothetical", false).put("fromResume", true);
    s.set("mainProject", project); input.set("mainProject", project.deepCopy()); input.put("project", brief);
    snapshotSelectedProject(input, project, brief);
  }

  private void adoptConfirmationProject(ObjectNode s, JsonNode body) {
    if (!body.has("projectBrief")) return;
    if(s.has("sourceCode"))throw ApiException.conflict("本场已锁定主项目与源码；更换主项目请新建面试");
    String brief = text(body, "projectBrief", 6000, true);
    var main = json.createObjectNode().put("id", "brief:" + s.path("id").asText()).put("name", "本场主项目")
        .put("brief", brief).put("hypothetical", false);
    s.set("mainProject", main); s.put("projectBrief", brief).put("projectId", "");
    var input = (ObjectNode) s.path("input"); input.set("mainProject", main.deepCopy()); input.put("project", brief);
    snapshotSelectedProject(input, main, brief);
    // 开考前补述不额外调用模型。仅保留一道与原文绑定的项目主问题，旧假设场景题不混入新项目。
    var reusable = json.createArrayNode(); boolean projectKept = false;
    for (var question : s.path("questions")) {
      if (question.path("stage").asText().equals("PROJECT")) {
        if (projectKept) continue;
        projectKept = true;
        var q = (ObjectNode) question;
        q.put("question", "围绕你本场补充的真实项目（" + brief.substring(0, Math.min(brief.length(), 180))
            + "），请先说明业务背景、你实际负责的部分，以及请求经过的关键链路？");
        q.put("evidence", brief.substring(0, Math.min(brief.length(), 1000))).putArray("sourceIds");
        q.putArray("backups").addObject().put("question", "刚才这条链路中，你本人处理过什么异常？请说明触发条件与验证结果。")
            .putArray("sourceIds");
      }
      reusable.add(question);
    }
    s.set("questions", reusable);
    appendWarning(s, "临开考补充了主项目，本场项目题已收敛为澄清与定向追问；其他技术题沿用已准备内容。");
  }

  private void snapshotSelectedProject(ObjectNode input, JsonNode project, String brief) {
    ((ObjectNode) input.path("materialSnapshots")).putObject("project")
        .put("id", project.path("id").asText()).put("name", project.path("name").asText())
        .put("sha256", hash(brief)).put("updatedAt", now()).put("truncated", false);
    input.remove("snapshotHash"); input.put("snapshotHash", hash(input.toString()));
  }

  @Override public boolean supports(String kind) { return "V3".equals(kind); }
  @Override public ObjectNode source(String id) {
    var s = store.get(id);
    requireVisible(s);
    if (!s.path("status").asText().equals("REPORT_READY"))
      throw ApiException.conflict("请等待本场复盘完成后补练");
    s.set("matrix", s.path("report").path("matrix").deepCopy());
    s.put("mode", "PROJECT"); return s;
  }

  public synchronized ObjectNode create(JsonNode body) {
    if (!body.isObject()) throw ApiException.bad("请求应为JSON对象");
    var flow=InterviewFlowPolicy.requested(body);
    String requestId = text(body, "requestId", 100, true), digest = hash(body.toString());
    for (var s : store.list())
      if (s.path("createRequestId").asText().equals(requestId)) {
        if (!s.path("createHash").asText().equals(digest))
          throw ApiException.conflict("同一请求标识不能对应不同配置");
        return publicView(s);
      }
    var s =
        json.createObjectNode()
            .put("id", UUID.randomUUID().toString())
            .put("createdAt", now())
            .put("createRequestId", requestId)
            .put("createHash", digest)
            .put("generation", 1)
            .put("revision", 0)
            .put("experienceVersion", 1)
            .put("sessionType", flow.name())
            .put("strategyVersion", 1)
            .put("reviewVersion", 2)
            .put("assessmentVersion", 1)
            .put("plannedQuestionCount", flow.autoStart()?5:8)
            .put("mock", health().get("provider").equals("mock"));
    configure(s, body);
    s.put("status", "QUEUED").put("phase", "已进入准备队列").put("pendingStage", "PREPARE");
    if (!s.has("summary")) s.putObject("summary");
    s.putArray("messages");
    s.putArray("sources");
    if (!s.has("questions")) s.putArray("questions");
    s.putArray("warnings");
    s.putObject("requests");
    s.putObject("usage").put("calls", 0).put("declaredOutputLimit", 0).put("cost", "未知");
    s.putObject("metrics");
    s.putArray("backupsUsed");
    s.putArray("diagnostics");
    s.put("questionIndex", 0).put("followUpCount", 0);
    if (flow == InterviewFlowPolicy.SINGLE) {
      s.put("pendingStage", "");
      begin(s);
      save(s);
      return publicView(s);
    }
    save(s);
    enqueuePrepare(s, false);
    return publicView(s);
  }

  private void enqueuePrepare(ObjectNode s, boolean refresh) {
    String id = s.path("id").asText();
    int generation = s.path("generation").asInt();
    try {
      jobs.put(id, slow.submit(() -> prepare(id, generation, refresh)));
      deadlines.schedule(() -> timeoutSlow(id, generation, "PREPARE"), 300, TimeUnit.SECONDS);
    } catch (RejectedExecutionException e) {
      fail(id, generation, "准备任务已满，请稍后显式重试");
    }
  }

  private synchronized ObjectNode phase(String id, int generation, String phase, String state) {
    var s = store.get(id);
    if (s.path("generation").asInt() != generation || !BUSY.contains(s.path("status").asText()))
      throw new CancellationException();
    s.put("status", state).put("phase", phase);
    save(s);
    return s;
  }

  private ObjectNode invoke(
      String id, int generation, String stage, ObjectNode input, int timeout) {
    synchronized (this) {
      var s = store.get(id);
      if (s.path("generation").asInt() != generation || !BUSY.contains(s.path("status").asText()))
        throw new CancellationException();
      var usage = (ObjectNode) s.path("usage");
      int calls = usage.path("calls").asInt(), tokens = usage.path("declaredOutputLimit").asInt();
      if (!hasModelBudget(s, stage)) {
        s.put("budgetReached", true);
        save(s);
        throw new ApiException(429, "V3_BUDGET_REACHED", "本场模型调用预算已用完，请保留结果并结束本场");
      }
      s.remove("budgetReached");
      usage.put("calls", calls + 1).put("declaredOutputLimit", tokens + TOKENS.get(stage));
      save(s);
    }
    var bounded = InterviewInputBudget.bound(input, json);
    if (bounded.path("inputTruncated").asBoolean())
      synchronized (this) {
        var s = store.get(id);
        if (s.path("generation").asInt() == generation) {
          appendWarning(s, "本场部分模型输入按预算节选，原始资料与已提交回答仍完整保存；涉及未覆盖细节的结论需核对原文");
          save(s);
        }
      }
    return model.call(stage, bounded, timeout, usage -> recordUsage(id, usage));
  }

  /** 即使正文无效或阶段已跳过，已返回的真实用量仍属于本场；不改写对话。 */
  private synchronized void recordUsage(String id, JsonNode actual) {
    var s = store.get(id);
    var usage = (ObjectNode) s.path("usage");
    boolean complete = true, reported = false;
    for (String field : List.of("promptTokens", "completionTokens")) {
      var value = actual.path(field);
      if (value.isIntegralNumber() && value.canConvertToLong() && value.asLong() >= 0) {
        usage.put(field, usage.path(field).asLong() + value.asLong());
        reported = true;
      } else complete = false;
    }
    if (complete) usage.put("reportedCalls", usage.path("reportedCalls").asInt() + 1);
    if (reported) save(s);
  }

  private void prepare(String id, int generation, boolean refresh) {
    try {
      var s = phase(id, generation, "正在分析本场岗位与配置", "PREPARING");
      var input = ((ObjectNode) s.path("input")).deepCopy();
      if(s.path("sourceCode") instanceof ObjectNode code){
        phase(id,generation,"正在读取本场固定版本源码","PREPARING");
        var sourceContext=json.createObjectNode().put("role",s.path("role").asText()).put("project",input.path("project").asText());
        source.prepare(code,sourceContext,snapshot->saveSourceSnapshot(id,generation,snapshot));
        input.set("sourceCode",code.deepCopy());
      }
      agentPractice.configure(s.deepCopy(), s, input.deepCopy());
      var analysisInput=input.deepCopy();analysisInput.remove("sourceCode");
      var rawAnalysis = InterviewFlowPolicy.forSession(s).autoStart()?quickAnalysis(input):invoke(id, generation, "ANALYZE", analysisInput, 180);
      var analysis = validator.analysis(rawAnalysis);
      if (InterviewProgress.enabled(s)) adoptResumeProject(s, input, rawAnalysis);
      var practicePlan = agentPractice.plan(s, analysis);
      if (practicePlan != null && !practicePlan.path("points").isEmpty()) {
        input.set("agentPractice", practicePlan);
        var selectedTopics = analysis.putArray("topics");
        var uniqueTopics = new LinkedHashSet<String>();
        practicePlan.path("points").forEach(point -> uniqueTopics.add(point.path("theme").asText()));
        // 综合资料中的非Agent主题仍可作为依据，具体考点只绑定技术阶段。
        if (!InterviewFlowPolicy.forSession(s).autoStart())
          rawAnalysis.path("topics").forEach(topic -> uniqueTopics.add(topic.asText()));
        uniqueTopics.forEach(selectedTopics::add);
      }
      phase(id, generation, "正在获取本场公开技术依据", "PREPARING");
      var topics = new ArrayList<String>();
      analysis.path("topics").forEach(t -> topics.add(t.asText()));
      if (topics.isEmpty() && !InterviewFlowPolicy.forSession(s).autoStart())
        topics.add(
            input.path("role").asText().toLowerCase().matches(".*(agent|大模型).*")
                ? "AI_RAG"
                : "JAVA_CORE");
      var sources = knowledge.retrieve(topics, refresh, agentReferenceIds(practicePlan));
      var retrievalWarnings = knowledge.warnings();
      var retrievalDetails = knowledge.retrievalDetails();
      saveKnowledgeRetrieval(id, generation, retrievalDetails);
      input.set("summary", analysis.path("summary"));
      var selected = knowledge.select(sources, analysis.path("summary").toString()
          + " " + input.path("agentPractice").path("points").toString(), 6);
      input.set("sources", selected);
      phase(id, generation, "正在结合经历与岗位准备问题", "PREPARING");
      var rawPlan = invoke(id, generation, "PLAN", input, 180);
      var plan =
          validator.questions(
              rawPlan,
              sources,
              input.path("resume").asText(),
              input.path("jd").asText() + (hasProjectEvidence(s) ? "\n" + input.path("project").asText() : ""),
              input.path("totalQuestions").asInt());
      if (InterviewProgress.enabled(s)) plan = validator.stageQuestions(rawPlan, plan, input);
      else if(InterviewFlowPolicy.forSession(s).autoStart() && plan.size()!=input.path("totalQuestions").asInt())
        throw InterviewOutputValidator.invalid();
      plan = validator.agentQuestions(rawPlan, plan, input);
      agentPractice.rejectRepeatedQuestions(plan, s);
      CodeExplorationService.bindQuestions(rawPlan,plan,input.path("sourceCode"),InterviewProgress.enabled(s));
      synchronized (this) {
        s = store.get(id);
        if (s.path("generation").asInt() != generation
            || !s.path("status").asText().equals("PREPARING")) return;
        if (InterviewProgress.enabled(s)) {
          s.set("mainProject", input.path("mainProject").deepCopy());
        }
        s.set("input", input);
        if (practicePlan != null) s.set("agentPractice", practicePlan);
        s.set("summary", analysis.path("summary"));
        s.set("sources", knowledge.mergeSources(sources, selected));
        s.set("knowledgeRetrieval", retrievalDetails);
        s.set("questions", plan);
        s.set("topics", analysis.path("topics"));
        s.put("status", "READY").put("phase", "准备完成，请核对摘要").put("error", "");
        var warnings = ((ArrayNode) s.path("warnings")).deepCopy();
        retrievalWarnings.forEach(warnings::add);
        if (practicePlan != null) practicePlan.path("warnings").forEach(w -> warnings.add(w.asText()));
        if (s.path("contextTruncated").asBoolean())
          warnings.add("所选资料超出单场读取范围，已使用节选；未覆盖内容不能视为个人能力缺失");
        if (input.path("resume").asText().isBlank() && input.path("jd").asText().isBlank()
            && !evidence.applicable(input.path("mainProject")))
          warnings.add("本场为无资料的通用基准摸底，不代表已针对个人经历分析");
        if (selected.isEmpty()) warnings.add("未取得可用公开技术依据，本场技术判断需进一步核实");
        for (var source : sources)
          if (source.path("stale").asBoolean()) warnings.add("部分知识来源已过期且刷新失败，复盘不能据此直接判错");
        s.set("warnings", warnings);
        s.put("phase", "准备完成，请核对摘要");
        if(InterviewFlowPolicy.forSession(s).autoStart())begin(s);
        save(s);
      }
    } catch (CancellationException ignored) {
    } catch (Exception e) {
      fail(id, generation, message(e));
    }
  }

  /** 先保存查证状态，随后出题或复盘失败时仍可回查准确原因。 */
  private synchronized void saveKnowledgeRetrieval(String id, int generation, ArrayNode details) {
    var current = store.get(id);
    if (current.path("generation").asInt() != generation || !BUSY.contains(current.path("status").asText()))
      throw new CancellationException();
    current.set("knowledgeRetrieval", details.deepCopy());
    save(current);
  }

  private synchronized void saveSourceSnapshot(String id,int generation,ObjectNode snapshot){
    var current=store.get(id);
    if(current.path("generation").asInt()!=generation||!BUSY.contains(current.path("status").asText()))throw new CancellationException();
    current.set("sourceCode",snapshot);save(current);
  }

  private void appendWarning(ObjectNode s, String warning) {
    var warnings = (ArrayNode) s.path("warnings");
    for (var existing : warnings) if (existing.asText().equals(warning)) return;
    warnings.add(warning);
  }

  private List<String> agentReferenceIds(JsonNode plan) {
    var ids = new LinkedHashSet<String>();
    if (plan != null) for (var point : plan.path("points"))
      point.path("referenceIds").forEach(reference -> ids.add(reference.asText()));
    return List.copyOf(ids);
  }

  private ObjectNode quickAnalysis(ObjectNode input) {
    var result=json.createObjectNode();var summary=result.putObject("summary");
    summary.putArray("technicalStack").add(input.path("role").asText());
    var responsibilities = summary.putArray("responsibilities");
    if (!input.path("project").asText().isBlank()) {
      String proj = input.path("project").asText();
      responsibilities.add(proj.substring(0, Math.min(proj.length(), 240)));
    }
    summary.putArray("clarifications");
    summary.putArray("focus").add(input.path("sessionType").asText().equals("PROJECT") ? "围绕主项目的业务背景、个人职责、核心链路、技术选型、故障恢复与权衡深入追问" : "岗位知识与工程场景，根据本场回答调整追问");
    var topics=result.putArray("topics");
    String role=input.path("role").asText().toLowerCase(java.util.Locale.ROOT);
    if(AgentPracticePlanner.isAgentRole(role)) {
      if (!input.path("agentTopics").isEmpty()) input.path("agentTopics").forEach(topics::add);
      else for (String topic : List.of("AGENT_ARCHITECTURE", "AGENT_CONTEXT_MEMORY", "AGENT_HARNESS_TOOL",
          "AGENT_RAG", "AGENT_EVALUATION", "AGENT_FRAMEWORK")) topics.add(topic);
    }
    else if(role.contains("java"))topics.add("JAVA_CORE").add("JAVA_CONCURRENCY").add("DATABASE");
    return result;
  }

  private void begin(ObjectNode s) {
    s.put("questionIndex",0).put("followUpCount",0).put("status","IN_PROGRESS").put("phase","面试进行中");
    if(InterviewProgress.enabled(s)) {progress.start(s);s.put("stage",s.path("questions").get(0).path("stage").asText());}
    ask(s,s.path("questions").get(0).path("question").asText(),s.path("questions").get(0).path("sourceIds"),s.path("questions").get(0).path("codeEvidenceIds"),false);
  }

  private String message(Exception e) {
    return e instanceof ApiException ? e.getMessage() : "处理未完成，输入与已提交回答已保存；请显式重试";
  }

  private synchronized void fail(String id, int generation, String error) {
    var s = store.get(id);
    if (s.path("generation").asInt() != generation || !BUSY.contains(s.path("status").asText()))
      return;
    progress.stop(s);
    s.put("status", "FAILED")
        .put("phase", s.path("budgetReached").asBoolean() ? "本场模型预算已用完" : "处理失败，可显式重试")
        .put("error", error)
        .put("generation", generation + 1);
    save(s);
  }

  private synchronized void timeoutSlow(String id, int generation, String pending) {
    var s = store.get(id);
    if (s.path("generation").asInt() == generation
        && s.path("pendingStage").asText().equals(pending)
        && BUSY.contains(s.path("status").asText())) {
      fail(id, generation, "阶段处理超时，资料与进度已保存；可显式重试");
      var job = jobs.get(id);
      if (job != null) job.cancel(true);
    }
  }

  public synchronized ObjectNode action(String id, String action, JsonNode body) {
    if (!Set.of("corrections", "confirm", "answers", "next", "skip-stage", "finish", "retry", "cancel", "refresh", "transcription-wait", "transcription-resume", "continue-without-source")
        .contains(action)) throw ApiException.missing("操作不存在");
    String requestId = text(body, "requestId", 100, true);
    var s = store.get(id);
    requireVisible(s);
    String digest = hash(action + body.toString());
    var requests = (ObjectNode) s.path("requests");
    if (requests.has(requestId)) {
      if (!requests.path(requestId).asText().equals(digest))
        throw ApiException.conflict("同一请求标识不能提交不同内容");
      return publicView(s);
    }
    if (!body.path("expectedRevision").isIntegralNumber()
        || s.path("revision").asInt() != body.path("expectedRevision").asInt())
      throw ApiException.conflict("本场状态已变化，请刷新后继续");
    if (requests.size() >= 256) throw ApiException.conflict("本场操作过多，请结束后建立新面试");
    String state = s.path("status").asText();
    Runnable start = () -> {};
    switch (action) {
      case "continue-without-source" -> {
        require(state.equals("FAILED")&&s.path("messages").isEmpty(),"只有准备阶段源码不可用时才能选择资料面试");
        CodeExplorationService.skip((ObjectNode)s.path("sourceCode"));
        s.put("generation",s.path("generation").asInt()+1).put("status","QUEUED").put("pendingStage","PREPARE").put("error","").put("phase","仅使用项目资料重新准备");
        start=()->enqueuePrepare(s,false);
      }
      case "corrections", "refresh" -> {
        require(
            s.path("messages").isEmpty()
                && Set.of("READY", "FAILED", "INTERRUPTED").contains(state),
            "只能在开考前调整准备内容");
        if (action.equals("corrections")) {
          boolean configChanged =
              body.has("role")
                  || body.has("level")
                  || body.has("resumeId")
                  || body.has("jdId")
                  || body.has("jd")
                  || body.has("durationMinutes") || body.has("projectId") || body.has("projectBrief")
                  || body.has("interviewMode") || body.has("timeLimitMinutes") || body.has("plannedQuestionCount")
                  || body.has("agentTopics") || body.has("practicePreference");
          if (configChanged) {
            var config = json.createObjectNode();
            for (String k : List.of("role", "level", "resumeId", "jdId", "durationMinutes", "projectId", "projectBrief", "interviewMode", "timeLimitMinutes", "plannedQuestionCount", "agentTopics", "practicePreference"))
              if (s.has(k)) config.set(k, s.path(k));
            config.put("jd", s.path("input").path("jd").asText());
            for (String k : List.of("role", "level", "resumeId", "jdId", "jd", "durationMinutes", "projectId", "projectBrief", "interviewMode", "timeLimitMinutes", "plannedQuestionCount", "agentTopics", "practicePreference", "acceptReviewFill", "expectedNewSupplementCount"))
              if (body.has(k)) config.set(k, body.get(k));
            if (body.has("jdId")
                && body.path("jdId").asText().isBlank()
                && !s.path("jdId").asText().isBlank()
                && !body.has("jd")) config.put("jd", "");
            configure(s, config);
          }
          String correction = text(body, "correction", 5000, !configChanged),
              previous = s.path("input").path("correction").asText();
          if (!correction.isBlank()) {
            String combined = previous.isBlank() ? correction : previous + "\n本次补充更正：" + correction;
            if (combined.length() > 12000) throw ApiException.bad("本场累计更正较长，请建立新场次以保留清晰的资料范围");
            ((ObjectNode) s.path("input")).put("correction", combined);
          }
          var revised = (ObjectNode) s.path("input");
          revised.remove("snapshotHash");
          revised.put("snapshotHash", hash(revised.toString()));
        }
        s.put("generation", s.path("generation").asInt() + 1)
            .put("status", "QUEUED")
            .put("phase", "已进入重新准备队列")
            .put("pendingStage", "PREPARE")
            .put("error", "");
        s.putArray("sources");
        s.putArray("questions");
        boolean refresh = action.equals("refresh");
        start = () -> enqueuePrepare(s, refresh);
      }
      case "confirm" -> {
        require(state.equals("READY"), "请等待准备完成后确认开考");
        if (InterviewProgress.enabled(s)) adoptConfirmationProject(s, body);
        begin(s);
      }
      case "transcription-wait", "transcription-resume" -> {
        progress.recognition(s, action.equals("transcription-wait"), text(body, "expectedQuestionId", 100, true));
      }
      case "answers" -> {
        require(state.equals("IN_PROGRESS"), "当前不能提交回答，请读取最新状态");
        String expected = text(body, "expectedQuestionId", 100, true);
        if (!expected.equals(s.path("currentQuestion").path("questionId").asText()))
          throw ApiException.conflict("问题已变化，未提交旧问题的回答");
        String answer = text(body, "content", 12000, true);
        progress.stop(s);
        var m =
            ((ArrayNode) s.path("messages"))
                .addObject()
                .put("id", UUID.randomUUID().toString())
                .put("role", "USER")
                .put("content", answer)
                .put("questionId", expected)
                .put("createdAt", now());
        if (InterviewProgress.enabled(s)) m.put("stage", s.path("stage").asText());
        if (s.path("reviewVersion").asInt() == 2) {
          m.set("rootQuestionId", s.path("currentQuestion").path("rootQuestionId"));
          m.set("questionKind", s.path("currentQuestion").path("questionKind"));
        }
        if (progress.expired(s)) {
          if (s.path("stage").asText().equals("QUESTIONS")) reply(s, "时间已到，你的反问已保存；未额外调用模型生成回应，具体公司情况请向招聘方确认。本场面试已结束。");
          completeQuestions(s, "时间已到，最后一答已保存，可以生成复盘");
          break;
        }
        s.put("status", "ANSWERING")
            .put("phase", "面试官思考中")
            .put("pendingStage", "FOLLOWUP")
            .put("answerSubmittedAt", System.currentTimeMillis())
            .put("error", "");
        start = () -> enqueueFollowup(s);
      }
      case "skip-stage" -> {
        require(canSkipStage(s), "当前不能跳过阶段，请核对面试状态");
        require(text(body, "expectedStage", 30, true).equals(s.path("stage").asText()), "阶段已变化，未跳过新的阶段");
        progress.stop(s);
        String skipped = s.path("stage").asText();
        s.withArray("skippedStages").add(skipped);
        s.put("generation", s.path("generation").asInt() + 1);
        var job = jobs.get(id);
        if (job != null) job.cancel(true);
        // 显式阶段跳过同样适用于没有新题量字段的四阶段场次。
        int next = s.path("questionIndex").asInt() + 1;
        while (next < s.path("questions").size() && s.path("questions").get(next).path("stage").asText().equals(skipped)) next++;
        moveToQuestion(s, next);
        if (skipped.equals("QUESTIONS")) s.put("endReason", "USER_SKIPPED_FINAL_STAGE");
      }
      case "next" -> {
        require(
            state.equals("INTERRUPTED") && s.path("pendingStage").asText().equals("FOLLOWUP"),
            "当前无需跳题");
        s.put("generation", s.path("generation").asInt() + 1);
        next(s);
      }
      case "finish" -> {
        require(Set.of("IN_PROGRESS", "INTERRUPTED", "COMPLETED").contains(state), "当前不能开始复盘");
        progress.stop(s);
        if (s.path("reviewVersion").asInt() == 2 && !s.has("endReason"))
          s.put("endReason", progress.expired(s) ? "TIME_LIMIT" : state.equals("INTERRUPTED") ? "SYSTEM_INTERRUPTED" : "USER_FINISHED");
        s.put("generation", s.path("generation").asInt() + 1)
            .put("status", "REPORTING")
            .put("phase", "正在准备终审核实")
            .put("pendingStage", "REVIEW")
            .put("error", "");
        start = () -> enqueueReview(s);
      }
      case "retry" -> {
        require(Set.of("FAILED", "INTERRUPTED").contains(state), "只有失败或中断任务可以重试");
        s.put("generation", s.path("generation").asInt() + 1).put("error", "");
        switch (s.path("pendingStage").asText()) {
          case "PREPARE" -> {
            s.put("status", "QUEUED").put("phase", "已进入准备队列");
            start = () -> enqueuePrepare(s, false);
          }
          case "FOLLOWUP" -> {
            s.put("status", "ANSWERING")
                .put("phase", "面试官思考中")
                .put("answerSubmittedAt", System.currentTimeMillis());
            start = () -> enqueueFollowup(s);
          }
          case "REVIEW" -> {
            s.put("status", "REPORTING").put("phase", "正在准备终审核实");
            start = () -> enqueueReview(s);
          }
          default -> throw ApiException.conflict("当前没有可恢复任务");
        }
      }
      case "cancel" -> {
        progress.stop(s);
        require(!Set.of("REPORT_READY", "CANCELLED").contains(state), "本场已结束");
        s.put("generation", s.path("generation").asInt() + 1)
            .put("status", "CANCELLED")
            .put("phase", "已取消，已提交内容保留");
        var job = jobs.get(id);
        if (job != null) job.cancel(true);
      }
    }
    requests.put(requestId, digest);
    save(s);
    ObjectNode result = publicView(s);
    start.run();
    return result;
  }

  private void require(boolean allowed, String message) {
    if (!allowed) throw ApiException.conflict(message);
  }

  private void ask(ObjectNode s, String question, JsonNode sourceIds, JsonNode codeEvidenceIds, boolean fallback) {
    String qid = UUID.randomUUID().toString();
    var m =
        ((ArrayNode) s.path("messages"))
            .addObject()
            .put("id", UUID.randomUUID().toString())
            .put("role", "ASSISTANT")
            .put("content", question)
            .put("questionId", qid)
            .put("createdAt", now())
            .put("fallback", fallback);
    m.set("sourceIds", sourceIds.deepCopy());
    m.set("codeEvidenceIds",codeEvidenceIds.isArray()?codeEvidenceIds.deepCopy():json.createArrayNode());
    if (s.path("reviewVersion").asInt() == 2) {
      String root = s.path("questions").get(s.path("questionIndex").asInt()).path("id").asText();
      boolean follow = false;
      for (var previous : s.path("messages")) if (previous != m && previous.path("role").asText().equals("ASSISTANT")
          && previous.path("rootQuestionId").asText().equals(root)) follow = true;
      m.put("rootQuestionId", root).put("questionKind", follow ? "FOLLOW_UP" : "MAIN");
    }
    if (InterviewProgress.enabled(s)) m.put("stage", s.path("stage").asText());
    var rootQuestion = s.path("questions").get(s.path("questionIndex").asInt());
    if (rootQuestion.hasNonNull("pointId"))
      for (String key : List.of("pointId", "pointTheme", "pointTitle", "pointReview", "seedQuestionId", "seedQuestionTitle", "seedQuestionUrl", "seedQuestionDifficulty"))
        if (rootQuestion.has(key)) m.set(key, rootQuestion.path(key).deepCopy());
    s.set("currentQuestion", m.deepCopy());
    progress.resume(s);
  }

  private void next(ObjectNode s) {
    next(s, false);
  }

  private void next(ObjectNode s, boolean stageComplete) {
    if (progress.expired(s)) { completeQuestions(s, "时间已到，本场已收尾，可以生成复盘"); return; }
    int index = InterviewProgress.enabled(s) ? progress.nextIndex(s, stageComplete) : s.path("questionIndex").asInt() + 1;
    moveToQuestion(s, index);
  }

  private void moveToQuestion(ObjectNode s, int index) {
    s.put("questionIndex", index).put("followUpCount", 0).put("error", "");
    if (index >= s.path("questions").size()) {
      completeQuestions(s, "本场问题已完成，可以生成复盘");
    } else {
      var q = s.path("questions").get(index);
      if (InterviewProgress.enabled(s)) s.put("stage", q.path("stage").asText());
      ask(s, q.path("question").asText(), q.path("sourceIds"), q.path("codeEvidenceIds"), false);
      s.put("status", "IN_PROGRESS").put("phase", "面试进行中");
    }
  }

  private void reply(ObjectNode s, String content) {
    ((ArrayNode) s.path("messages")).addObject().put("id", UUID.randomUUID().toString())
        .put("role", "ASSISTANT").put("kind", "REPLY").put("content", content)
        .put("stage", "QUESTIONS").put("createdAt", now());
  }

  private void completeQuestions(ObjectNode s, String phase) {
    progress.stop(s);
    s.put("status", "COMPLETED").put("phase", phase);
    if (s.path("reviewVersion").asInt() == 2) s.put("endReason", progress.expired(s) ? "TIME_LIMIT" : "QUESTIONS_COMPLETED");
    if (InterviewProgress.enabled(s)) s.put("endedAt", now());
  }

  private void enqueueFollowup(ObjectNode s) {
    String id = s.path("id").asText();
    int generation = s.path("generation").asInt();
    try {
      jobs.put(id, fast.submit(() -> followup(id, generation)));
      deadlines.schedule(() -> fallback(id, generation), fastDeadline, TimeUnit.MILLISECONDS);
    } catch (RejectedExecutionException e) {
      fallback(id, generation);
    }
  }

  private void followup(String id, int generation) {
    try {
      var s = store.get(id);
      var input = json.createObjectNode();
      for (String k :
          List.of("role", "level", "summary", "messages", "followUpCount", "currentQuestion"))
        input.set(k, s.path(k));
      input.put("jd", s.path("input").path("jd").asText());
      input.put("sessionType",InterviewFlowPolicy.forSession(s).name());
      String pointId = s.path("currentQuestion").path("pointId").asText();
      if (!pointId.isBlank()) for (var point : s.path("agentPractice").path("points"))
        if (point.path("id").asText().equals(pointId)) input.set("assessmentPoint", point.deepCopy());
      if(s.path("strategyVersion").asInt()==1) {
        input.put("strategyVersion",1);
        input.set("diagnostics",s.path("diagnostics").deepCopy());
      }
      if (InterviewProgress.enabled(s)) {
        input.put("experienceVersion", 1).put("stage", s.path("stage").asText())
            .put("reduceFollowups", progress.narrowFollowups(s));
        input.set("mainProject", s.path("mainProject"));
        if (s.has("plannedQuestionCount")) {
          input.set("plannedQuestionCount", s.path("plannedQuestionCount"));
          var remaining = input.putArray("remainingStageQuestions");
          for (int i = s.path("questionIndex").asInt() + 1; i < s.path("questions").size(); i++) {
            var q = s.path("questions").get(i);
            if (q.path("stage").asText().equals(s.path("stage").asText())) remaining.add(q.path("question").asText());
          }
        }
      } else if (InterviewFlowPolicy.forSession(s) == InterviewFlowPolicy.PROJECT) {
        input.put("experienceVersion", 1);
        input.set("mainProject", s.path("mainProject"));
      }
      input.put(
          "answer", s.path("messages").get(s.path("messages").size() - 1).path("content").asText());
      var sources =
          knowledge.select(
              s.path("sources"),
              s.path("currentQuestion").path("content").asText()
                  + " "
                  + input.path("answer").asText(),
              3);
      input.set("sources", sources);
      if(s.path("sourceCode").isObject()&&(InterviewFlowPolicy.forSession(s)==InterviewFlowPolicy.PROJECT||Set.of("PROJECT","TECHNICAL").contains(s.path("stage").asText())))input.set("sourceCode",s.path("sourceCode").deepCopy());
      var rawDecision=invoke(id,generation,"FOLLOWUP",input,Math.max(1,(int)(fastDeadline/1000)-1));
      var decision=validator.followup(rawDecision,sources,input.path("answer").asText(),s.path("strategyVersion").asInt()==1);
      CodeExplorationService.validateQuestionPresentation(rawDecision,s.path("sourceCode"));
      decision.set("codeEvidenceIds",CodeExplorationService.references(rawDecision,input.path("sourceCode")));
      synchronized (this) {
        s = store.get(id);
        if (s.path("generation").asInt() != generation
            || !s.path("status").asText().equals("ANSWERING")) return;
        s.set("sources", knowledge.mergeSources(s.path("sources"), sources));
        var answerMessage=s.path("messages").get(s.path("messages").size()-1);
        ObjectNode trace=null;
        if(decision.has("diagnosis")) {
          trace=json.createObjectNode().put("questionId",answerMessage.path("questionId").asText())
              .put("answerMessageId",answerMessage.path("id").asText()).put("createdAt",now())
              .put("action",decision.path("action").asText());
          trace.set("diagnosis",decision.path("diagnosis"));
        }
        if (decision.path("action").asText().equals("FOLLOW_UP")
            && !repeatsQuestion(s,decision.path("question").asText())
            && s.path("followUpCount").asInt() < 2
            && !progress.expired(s)
            && !(InterviewProgress.enabled(s) && (progress.narrowFollowups(s) || s.path("stage").asText().equals("QUESTIONS")))) {
          ask(s, decision.path("question").asText(), decision.path("sourceIds"), decision.path("codeEvidenceIds"), false);
          s.put("followUpCount", s.path("followUpCount").asInt() + 1)
              .put("status", "IN_PROGRESS")
              .put("phase", "面试进行中");
          if(trace!=null)trace.put("effectiveAction","FOLLOW_UP");
        } else {
          if (InterviewProgress.enabled(s) && s.path("stage").asText().equals("QUESTIONS"))
            reply(s, decision.path("reply").asText("感谢你的提问。本场面试已结束；具体公司的内部信息需要向招聘方确认。"));
          next(s, decision.path("stageComplete").asBoolean());
          if(trace!=null)trace.put("effectiveAction","NEXT");
        }
        if(trace!=null) {
          var traces=s.withArray("diagnostics");
          for(int i=traces.size()-1;i>=0;i--)if(traces.get(i).path("answerMessageId").asText().equals(trace.path("answerMessageId").asText()))traces.remove(i);
          traces.add(trace);
        }
        s.put("generation", generation + 1);
        ((ObjectNode) s.path("metrics"))
            .put(
                "lastFollowupMs", System.currentTimeMillis() - s.path("answerSubmittedAt").asLong())
            .put("lastFallback", false);
        save(s);
      }
    } catch (CancellationException ignored) {
    } catch (ApiException e) {
      if (e.code.equals("V3_BUDGET_REACHED")) budgetStop(id, generation);
      else fallback(id, generation);
    } catch (Exception e) {
      fallback(id, generation);
    }
  }

  private synchronized void budgetStop(String id, int generation) {
    var s = store.get(id);
    if (s.path("generation").asInt() != generation
        || !s.path("status").asText().equals("ANSWERING")) return;
    s.put("budgetReached", true)
        .put("generation", generation + 1)
        .put("status", "INTERRUPTED")
        .put("phase", "本场模型预算已用完")
        .put("error", "本场模型调用已达上限，回答已保存；可浏览已有问题或保留本场记录");
    save(s);
  }

  private boolean repeatsQuestion(JsonNode session,String question) {
    String normalized=question.replaceAll("\\s+","");
    for(var message:session.path("messages"))
      if(message.path("role").asText().equals("ASSISTANT") && message.path("content").asText().replaceAll("\\s+","").equals(normalized))return true;
    return false;
  }

  private synchronized void fallback(String id, int generation) {
    var s = store.get(id);
    if (s.path("generation").asInt() != generation
        || !s.path("status").asText().equals("ANSWERING")) return;
    if (InterviewProgress.enabled(s) && s.path("stage").asText().equals("QUESTIONS")) {
      s.put("generation", generation + 1);
      reply(s, "本次未及时取得对反问的回应，你的问题已保留；具体公司的内部信息需要向招聘方确认。本场面试已结束。");
      completeQuestions(s, "本场问题已完成，可以生成复盘"); save(s); return;
    }
    var q = s.path("questions").get(s.path("questionIndex").asInt());
    JsonNode selected = null;
    if (InterviewProgress.enabled(s) && (progress.expired(s) || progress.narrowFollowups(s))) {
      s.put("generation", generation + 1); next(s); save(s); return;
    }
    if (s.path("followUpCount").asInt() < 2)
      for (var b : q.path("backups")) {
        boolean seen = false;
        for (var m : s.path("messages"))
          if (m.path("role").asText().equals("ASSISTANT")
              && m.path("content").asText().equals(b.path("question").asText())) seen = true;
        if (!seen) {
          selected = b;
          break;
        }
      }
    s.put("generation", generation + 1);
    if (selected != null) {
      ask(s, selected.path("question").asText(), selected.path("sourceIds"), selected.path("codeEvidenceIds"), true);
      s.put("followUpCount", s.path("followUpCount").asInt() + 1)
          .put("status", "IN_PROGRESS")
          .put("phase", "已切换本场相关备用问题");
      ((ArrayNode) s.path("warnings")).add("本轮未及时取得有效即时追问，已切换本场已校验备用问题");
    } else {
      s.put("status", "INTERRUPTED")
          .put("phase", "生成超时，回答已保存")
          .put("error", "本轮没有合适备用问题，请重试或进入下一题");
    }
    ((ObjectNode) s.path("metrics"))
        .put("lastFollowupMs", System.currentTimeMillis() - s.path("answerSubmittedAt").asLong())
        .put("lastFallback", true);
    save(s);
  }

  private void enqueueReview(ObjectNode s) {
    String id = s.path("id").asText();
    int generation = s.path("generation").asInt();
    try {
      jobs.put(id, slow.submit(() -> review(id, generation)));
      deadlines.schedule(() -> timeoutSlow(id, generation, "REVIEW"), 180, TimeUnit.SECONDS);
    } catch (RejectedExecutionException e) {
      fail(id, generation, "复盘任务队列已满，回答已保存；请稍后重试");
    }
  }

  private void review(String id, int generation) {
    try {
      var s = phase(id, generation, "正在终审核实公开技术依据", "REPORTING");
      var topics = new ArrayList<String>();
      s.path("topics").forEach(t -> topics.add(t.asText()));
      var refreshed = knowledge.retrieve(topics, true, agentReferenceIds(s.path("agentPractice")));
      var retrievalWarnings = knowledge.warnings();
      var retrievalDetails = knowledge.retrievalDetails();
      saveKnowledgeRetrieval(id, generation, retrievalDetails);
      var sources = knowledge.mergeSources(s.path("sources"), refreshed);
      var selected =
          knowledge.select(
              sources, s.path("summary").toString() + " " + s.path("messages").toString(), 6);
      sources = knowledge.mergeSources(sources, selected);
      phase(id, generation, "正在结合原始回答形成复盘", "REPORTING");
      var input = json.createObjectNode();
      for (String k : List.of("role", "level", "summary", "messages")) input.set(k, s.path(k));
      input.put("sessionType",InterviewFlowPolicy.forSession(s).name());
      if(s.path("strategyVersion").asInt()==1)input.set("diagnostics",s.path("diagnostics").deepCopy());
      if (hasProjectEvidence(s)) { input.put("experienceVersion", 1); input.set("mainProject", s.path("mainProject")); }
      if (s.path("reviewVersion").asInt() == 2) input.put("reviewVersion", 2);
      if (s.path("assessmentVersion").asInt() == 1) input.put("assessmentVersion", 1);
      input.set("sources", selected);
      if(s.path("sourceCode").isObject())input.set("sourceCode",s.path("sourceCode").deepCopy());
      if (!s.path("agentPractice").path("points").isEmpty())
        input.set("topicCoverage", agentPractice.coverage(s));
      input
          .put("resume", s.path("input").path("resume").asText())
          .put("jd", s.path("input").path("jd").asText());
      boolean answered = false;
      for (var m : s.path("messages")) if (m.path("role").asText().equals("USER")) answered = true;
      ObjectNode rawReport = answered ? invoke(id, generation, "REVIEW", input, 150) : null;
      if (answered && s.path("assessmentVersion").asInt() == 1 && !rawReport.has("detailedAssessment"))
        throw InterviewOutputValidator.invalid();
      ObjectNode report = answered ? (s.path("reviewVersion").asInt() == 2
          ? validator.evidenceReport(rawReport, s.path("messages"), selected) : validator.report(rawReport, s.path("messages"), selected))
          : json.createObjectNode().put("summary", "本场尚无已提交回答，样本不足，无法评价能力");
      if (!answered) report.putArray("findings");
      if (!s.path("agentPractice").path("points").isEmpty())
        report.set("topicCoverage", agentPractice.coverage(s));
      if (s.path("reviewVersion").asInt() == 2) {
        report.put("version", 2);
        if(s.path("diagnostics").isArray())report.set("diagnostics",s.path("diagnostics").deepCopy());
        int mainCount = 0, followCount = 0;
        for (var m : s.path("messages")) if (m.path("role").asText().equals("USER")) {
          if (m.path("questionKind").asText().equals("FOLLOW_UP")) followCount++; else mainCount++;
        }
        report.putObject("overview").put("answeredCount", mainCount + followCount).put("mainQuestionCount", mainCount)
            .put("followUpCount", followCount).put("endReason", s.path("endReason").asText("SYSTEM_INTERRUPTED"));
      }
      if (hasProjectEvidence(s)) {
        var matrix = answered ? evidence.normalize(rawReport.path("matrix"), s.path("messages"), s.path("mainProject"))
            : evidence.uncovered(s.path("mainProject"));
        if (matrix != null) report.set("matrix", matrix);
        if (InterviewProgress.enabled(s)) report.set("stages", progress.stages(s));
      }
      synchronized (this) {
        s = store.get(id);
        if (s.path("generation").asInt() != generation
            || !s.path("status").asText().equals("REPORTING")) return;
        for (String warning : retrievalWarnings) appendWarning(s, warning);
        s.set("sources", sources);
        s.set("knowledgeRetrieval", retrievalDetails);
        CodeExplorationService.attachReport(report,s);
        s.set("report", report);
        s.put("status", "REPORT_READY").put("phase", "复盘已完成").put("error", "");
        save(s);
      }
    } catch (CancellationException ignored) {
    } catch (Exception e) {
      fail(id, generation, message(e));
    }
  }

  @EventListener(ApplicationReadyEvent.class)
  public synchronized void recover() {
    for (var s : store.list()) {
      if (s.hasNonNull("deletedAt")) continue;
      if (InterviewProgress.enabled(s) && s.path("interviewMode").asText().equals("TIMED")
          && s.path("status").asText().equals("IN_PROGRESS")) {
        progress.recover(s);
        appendWarning(s, "服务恢复后按最后保存的累计用时继续计时，不扣除宕机时间；未正常关闭时，本题尚未保存的作答时间可能少计。");
        save(s);
      } else if (BUSY.contains(s.path("status").asText())) {
        progress.stop(s);
        s.put("generation", s.path("generation").asInt() + 1)
            .put("status", "INTERRUPTED")
            .put("phase", "服务重启，任务已中断")
            .put("error", "输入与已提交回答已保存，请显式重试；不会自动重新付费调用");
        save(s);
      }
    }
  }

  @PreDestroy
  public synchronized void shutdown() {
    for (var s : store.list()) {
      if (s.hasNonNull("deletedAt")) continue;
      if (InterviewProgress.enabled(s) && s.path("interviewMode").asText().equals("TIMED")
          && s.path("status").asText().equals("IN_PROGRESS")) {
        progress.stop(s); save(s);
      }
    }
    slow.shutdownNow();
    fast.shutdownNow();
    deadlines.shutdownNow();
  }
}
