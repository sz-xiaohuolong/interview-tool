package cn.interview.service.interview;

import cn.interview.exception.ApiException;
import cn.interview.mapper.InterviewSessionStore;
import cn.interview.service.knowledge.AgentTopicCatalog;
import cn.interview.service.knowledge.SeedQuestionCatalog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 只用实际展示的考点安排本轮练习；跨场次不继承回答、项目经历或诊断。 */
public final class AgentPracticePlanner {
  private static final Pattern AGENT_ROLE = Pattern.compile("agent|大模型|人工智能|智能体|\\bllm\\b|\\brag\\b|ai\\s*应用", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private final ObjectMapper json;
  private final InterviewSessionStore store;
  private final AgentTopicCatalog catalog;
  private final SeedQuestionCatalog seeds;

  public AgentPracticePlanner(ObjectMapper json, InterviewSessionStore store) {
    this(json, store, new AgentTopicCatalog(json));
  }

  public AgentPracticePlanner(ObjectMapper json, InterviewSessionStore store, AgentTopicCatalog catalog) {
    this.json = json;
    this.store = store;
    this.catalog = catalog;
    this.seeds = new SeedQuestionCatalog(json);
  }

  public static boolean isAgentRole(String role) {
    return role != null && AGENT_ROLE.matcher(role).find();
  }

  public void configure(ObjectNode session, JsonNode request, ObjectNode input) {
    if (Set.of("PROJECT", "SINGLE").contains(session.path("sessionType").asText())) return;
    var body = request.deepCopy();
    if (!body.isObject()) throw ApiException.bad("练习配置必须为对象");
    var normalized = (ObjectNode) body;
    for (String field : List.of("role", "level", "sessionType", "plannedQuestionCount"))
      if (!normalized.has(field) && session.has(field)) normalized.set(field, session.path(field).deepCopy());
    if (input.has("totalQuestions")) normalized.set("totalQuestions", input.path("totalQuestions").deepCopy());
    var options = options(normalized);
    var history = history(normalized);
    var pool = pool(options.topics());
    var status = status(normalized, options, history, pool);
    enforce(normalized, options, status);
    for (var target : List.of(session, input)) {
      var topics = target.putArray("agentTopics");
      options.topics().forEach(topics::add);
      target.put("practicePreference", options.preference()).put("acceptReviewFill", options.acceptFill());
      if (normalized.has("expectedNewSupplementCount")) target.set("expectedNewSupplementCount", normalized.path("expectedNewSupplementCount").deepCopy());
      else target.remove("expectedNewSupplementCount");
    }
  }

  public ObjectNode preview(JsonNode request) {
    var options = options(request);
    return status(request, options, history(request), pool(options.topics()));
  }

  public ObjectNode plan(ObjectNode session, JsonNode analysis) {
    if (Set.of("PROJECT", "SINGLE").contains(session.path("sessionType").asText())) return null;
    if (!isAgentRole(session.path("role").asText())) return null;
    var body = session.deepCopy();
    if (session.path("input").has("totalQuestions")) body.set("totalQuestions", session.path("input").path("totalQuestions").deepCopy());
    if (!body.has("expectedNewSupplementCount") && session.path("input").has("expectedNewSupplementCount"))
      body.set("expectedNewSupplementCount", session.path("input").path("expectedNewSupplementCount").deepCopy());
    var options = options(body);
    var topics = new LinkedHashSet<>(options.topics());
    if (!quick(body) && topics.isEmpty() && options.preference().equals("NEW_FIRST")) {
      topics.addAll(analysisThemes(analysis));
      if (topics.isEmpty() && !session.path("mainProject").path("hypothetical").asBoolean(true))
        return emptyPlan();
    }
    var pool = pool(topics);
    var history = history(body);
    var status = status(body, options, history, pool);
    enforce(body, options, status);
    int count = status.path("requestedCount").asInt();
    var selected = new ArrayList<ObjectNode>();
    var used = new HashSet<String>();
    var themeCounts = new HashMap<String, Integer>();
    if (options.preference().equals("REVIEW")) {
      select(pool.stream().filter(point -> history.lastSeen().containsKey(id(point))).toList(), count, true, history, selected, used, themeCounts);
      select(pool.stream().filter(point -> !history.lastSeen().containsKey(id(point))).toList(), count, false, history, selected, used, themeCounts);
    } else {
      select(pool.stream().filter(point -> !history.recent().contains(id(point))).toList(), count, false, history, selected, used, themeCounts);
      select(pool.stream().filter(point -> history.recent().contains(id(point))).toList(), count, true, history, selected, used, themeCounts);
    }
    var result = status.deepCopy();
    var points = result.putArray("points");
    int reviewCount = 0;
    var usedSeeds = usedSeeds(session);
    for (var point : selected) {
      boolean review = history.lastSeen().containsKey(id(point));
      var chosen = point.deepCopy().put("review", review);
      if (quick(session)) {
        var seed = seeds.choose(id(point), session.path("level").asText("JUNIOR"), usedSeeds);
        if (seed != null) {
          chosen.set("seedQuestion", seed);
          usedSeeds.add(seed.path("id").asText());
        }
      }
      points.add(chosen);
      if (review) reviewCount++;
    }
    result.put("newCount", selected.size() - reviewCount).put("reviewCount", reviewCount);
    var warnings = result.putArray("warnings");
    if (options.preference().equals("REVIEW") && status.path("newSupplementCount").asInt() > 0)
      warnings.add("本轮复习包含" + status.path("newSupplementCount").asInt() + "个已确认补充的新考点。");
    if (options.preference().equals("NEW_FIRST") && selected.stream().anyMatch(point -> history.recent().contains(id(point))))
      warnings.add("所选范围内近期未练考点不足，已从最久未练的考点补足。");
    return result;
  }

  private boolean samePracticeHistory(JsonNode previous, JsonNode session) {
    return !previous.hasNonNull("deletedAt") && !previous.path("mock").asBoolean()
        && isAgentRole(previous.path("role").asText())
        && previous.path("level").asText("JUNIOR").equals(session.path("level").asText("JUNIOR"));
  }

  private Set<String> usedSeeds(JsonNode session) {
    var used = new HashSet<String>();
    for (var previous : store.list()) {
      if (!samePracticeHistory(previous, session)) continue;
      for (var message : previous.path("messages"))
        if (reliablePoint(message) != null && message.hasNonNull("seedQuestionId")) used.add(message.path("seedQuestionId").asText());
    }
    return used;
  }

  /** 仅检查已实际展示的题干，不发送历史回答，也不把待问题提前计入覆盖。 */
  public void rejectRepeatedQuestions(JsonNode questions, JsonNode session) {
    if (!quick(session) || !isAgentRole(session.path("role").asText())) return;
    var used = new HashSet<String>();
    for (var previous : store.list()) {
      if (!samePracticeHistory(previous, session)) continue;
      for (var message : previous.path("messages"))
        if (message.path("role").asText().equals("ASSISTANT") && !message.path("questionKind").asText().equals("FOLLOW_UP"))
          used.add(normalizedQuestion(message.path("content").asText()));
    }
    for (var q : questions) if (!used.add(normalizedQuestion(q.path("question").asText())))
      throw new ApiException(502, "MODEL_INVALID_OUTPUT", "主问题题干与已展示问题重复，请显式重试生成");
  }

  private String normalizedQuestion(String text) {
    return text.replaceAll("[\\p{Z}\\s\\p{P}]+", "").toLowerCase(java.util.Locale.ROOT);
  }

  private ObjectNode emptyPlan() {
    var result = json.createObjectNode().put("requestedCount", 0).put("newCount", 0).put("reviewCount", 0);
    result.putArray("points"); result.putArray("warnings");
    return result;
  }

  private void select(List<ObjectNode> candidates, int count, boolean oldest, History history,
      List<ObjectNode> selected, Set<String> used, Map<String, Integer> themeCounts) {
    var order = new HashMap<String, Integer>();
    for (int index = 0; index < candidates.size(); index++) order.put(id(candidates.get(index)), index);
    while (selected.size() < count) {
      Comparator<ObjectNode> comparator = Comparator.comparingInt(point -> themeCounts.getOrDefault(point.path("theme").asText(), 0));
      comparator = comparator.thenComparing(point -> history.recentThemeLastSeen().getOrDefault(point.path("theme").asText(), Instant.MIN));
      if (oldest) comparator = comparator.thenComparing(point -> history.lastSeen().getOrDefault(id(point), Instant.MIN));
      comparator = comparator.thenComparingInt(point -> order.get(id(point)));
      var next = candidates.stream().filter(point -> !used.contains(id(point))).min(comparator).orElse(null);
      if (next == null) return;
      selected.add(next); used.add(id(next));
      themeCounts.merge(next.path("theme").asText(), 1, Integer::sum);
    }
  }

  private record Options(Set<String> topics, String preference, boolean acceptFill) {}
  private record History(Map<String, Instant> lastSeen, Set<String> recent, Map<String, Instant> recentThemeLastSeen) {}
  private record PracticeSession(Map<String, Instant> asked, Instant lastAskedAt) {}

  private Options options(JsonNode request) {
    if (!request.isObject()) throw ApiException.bad("练习配置必须为对象");
    var topics = new LinkedHashSet<String>();
    if (request.has("agentTopics")) {
      if (!request.path("agentTopics").isArray()) throw ApiException.bad("Agent主题必须为数组");
      for (var item : request.path("agentTopics")) {
        if (!item.isTextual() || !AgentTopicCatalog.THEME_IDS.contains(item.asText())) throw ApiException.bad("请选择有效Agent主题");
        topics.add(item.asText());
      }
    }
    String preference = request.has("practicePreference") ? request.path("practicePreference").asText() : "NEW_FIRST";
    if (!Set.of("NEW_FIRST", "REVIEW").contains(preference)) throw ApiException.bad("请选择有效练习偏好");
    if (request.has("acceptReviewFill") && !request.path("acceptReviewFill").isBoolean()) throw ApiException.bad("补新确认必须为布尔值");
    if (request.has("expectedNewSupplementCount") && (!request.path("expectedNewSupplementCount").isIntegralNumber()
        || !request.path("expectedNewSupplementCount").canConvertToInt() || request.path("expectedNewSupplementCount").asInt() < 0))
      throw ApiException.bad("补新确认数量必须为非负整数");
    if (!isAgentRole(request.path("role").asText()) && (!topics.isEmpty() || preference.equals("REVIEW")))
      throw ApiException.bad("当前岗位不是Agent方向，请勿设置Agent主题或复习偏好");
    return new Options(topics, preference, request.path("acceptReviewFill").asBoolean());
  }

  private ObjectNode status(JsonNode request, Options options, History history, List<ObjectNode> pool) {
    boolean eligible = isAgentRole(request.path("role").asText());
    int requested = count(request);
    if (!quick(request)) requested = Math.min(requested, pool.size());
    int available = (int) pool.stream().filter(point -> history.lastSeen().containsKey(id(point))).count();
    int supplement = eligible && options.preference().equals("REVIEW") ? Math.max(0, requested - available) : 0;
    boolean needsAck = supplement > 0 && available > 0;
    boolean canStart = !eligible || (pool.size() >= requested
        && (!options.preference().equals("REVIEW") || available > 0));
    String message = !eligible ? "当前岗位沿用原有面试规划。" : pool.size() < requested ? "所选主题可用考点不足，请减少题量或扩大主题范围。"
        : options.preference().equals("REVIEW") && available == 0 ? "所选范围尚无可复习的已问考点，请先练新题。"
        : needsAck ? "可复习" + available + "个考点，需要确认补充" + supplement + "个新考点。" : "可按当前偏好开始练习。";
    return json.createObjectNode().put("eligible", eligible).put("requestedCount", requested)
        .put("reviewAvailable", available).put("newSupplementCount", supplement).put("canStart", canStart)
        .put("requiresAcknowledgement", needsAck).put("message", message);
  }

  private void enforce(JsonNode request, Options options, ObjectNode status) {
    if (!status.path("eligible").asBoolean()) return;
    if (options.preference().equals("REVIEW")) {
      if (status.path("reviewAvailable").asInt() == 0) throw ApiException.bad("所选范围没有可复习考点，请先练新题");
      int supplement = status.path("newSupplementCount").asInt();
      if (supplement > 0 && !options.acceptFill()) throw ApiException.bad("复习数量不足，请明确确认补充新考点");
      if (options.acceptFill() && (!request.path("expectedNewSupplementCount").isIntegralNumber()
          || request.path("expectedNewSupplementCount").asInt() != supplement))
        throw ApiException.conflict("可复习考点数量已变化，请重新检查并确认补新数量");
    }
    if (!status.path("canStart").asBoolean()) throw ApiException.bad(status.path("message").asText());
  }

  private int count(JsonNode request) {
    var value = request.has("totalQuestions") ? request.path("totalQuestions") : request.path("plannedQuestionCount");
    int count = value.isMissingNode() ? (quick(request) ? 5 : 8) : value.asInt(-1);
    if ((!value.isMissingNode() && (!value.isIntegralNumber() || !value.canConvertToInt())) || count < 1 || count > 20)
      throw ApiException.bad("请选择有效主问题数量");
    return quick(request) ? count : Math.max(0, count - 3);
  }

  private boolean quick(JsonNode request) {
    return !request.has("sessionType") || request.path("sessionType").asText().equals("QUICK");
  }

  private List<ObjectNode> pool(Set<String> topics) {
    return catalog.points().stream().filter(point -> topics.isEmpty() || topics.contains(point.path("theme").asText())).toList();
  }

  private Set<String> analysisThemes(JsonNode analysis) {
    var themes = new LinkedHashSet<String>();
    for (var value : analysis.path("topics")) {
      String topic = value.asText();
      if (AgentTopicCatalog.THEME_IDS.contains(topic)) themes.add(topic);
      else switch (topic) {
        case "AI_RAG" -> themes.add("AGENT_RAG");
        case "AI_MEMORY" -> themes.add("AGENT_CONTEXT_MEMORY");
        case "AI_TOOLS" -> { themes.add("AGENT_ARCHITECTURE"); themes.add("AGENT_HARNESS_TOOL"); themes.add("AGENT_FRAMEWORK"); }
        case "AI_EVALUATION" -> themes.add("AGENT_EVALUATION");
        default -> { }
      }
    }
    return themes;
  }

  private Instant askedAt(JsonNode message, JsonNode session) {
    for (String value : List.of(message.path("createdAt").asText(), session.path("createdAt").asText())) {
      try {
        return Instant.parse(value);
      } catch (DateTimeParseException ignored) { }
    }
    return Instant.MIN;
  }

  private History history(JsonNode request) {
    var lastSeen = new HashMap<String, Instant>();
    var recent = new HashSet<String>();
    var recentThemeLastSeen = new HashMap<String, Instant>();
    var practiced = new ArrayList<PracticeSession>();
    if (!isAgentRole(request.path("role").asText())) return new History(lastSeen, recent, recentThemeLastSeen);
    for (var session : store.list()) {
      if (session.hasNonNull("deletedAt") || session.path("mock").asBoolean() || !isAgentRole(session.path("role").asText())
          || !session.path("level").asText().equals(request.path("level").asText("JUNIOR"))) continue;
      var asked = new LinkedHashMap<String, Instant>();
      for (var message : session.path("messages")) {
        var point = reliablePoint(message);
        if (point == null) continue;
        Instant timestamp = askedAt(message, session);
        asked.merge(id(point), timestamp, (a, b) -> a.compareTo(b) >= 0 ? a : b);
      }
      if (asked.isEmpty()) continue;
      practiced.add(new PracticeSession(asked, asked.values().stream().max(Instant::compareTo).orElse(Instant.MIN)));
    }
    practiced.sort(Comparator.comparing(PracticeSession::lastAskedAt).reversed());
    int validSessions = 0;
    for (var session : practiced) {
      var asked = session.asked();
      if (validSessions++ < 10) {
        recent.addAll(asked.keySet());
        asked.forEach((pointId, timestamp) -> recentThemeLastSeen.merge(catalog.point(pointId).path("theme").asText(), timestamp,
            (a, b) -> a.compareTo(b) >= 0 ? a : b));
      }
      asked.forEach((point, timestamp) -> lastSeen.merge(point, timestamp, (a, b) -> a.compareTo(b) >= 0 ? a : b));
    }
    return new History(lastSeen, recent, recentThemeLastSeen);
  }

  private ObjectNode reliablePoint(JsonNode message) {
    if (!message.path("role").asText().equals("ASSISTANT") || !message.path("pointId").isTextual()
        || !message.path("questionId").isTextual() || message.path("questionId").asText().isBlank()) return null;
    var point = catalog.point(message.path("pointId").asText());
    if (point == null || (message.has("pointTheme") && !message.path("pointTheme").equals(point.path("theme")))) return null;
    return point;
  }

  public ObjectNode coverage(JsonNode session) {
    var result = json.createObjectNode();
    var items = result.putArray("items");
    var byPoint = new LinkedHashMap<String, ObjectNode>();
    var answered = new HashSet<String>();
    for (var message : session.path("messages")) if (message.path("role").asText().equals("USER") && !message.path("content").asText().isBlank())
      answered.add(message.path("questionId").asText());
    for (var message : session.path("messages")) {
      var point = reliablePoint(message);
      if (point == null) continue;
      String qid = message.path("questionId").asText();
      var item = byPoint.get(id(point));
      if (item == null) {
        item = json.createObjectNode().put("pointId", id(point)).put("theme", point.path("theme").asText())
            .put("title", point.path("title").asText()).put("questionId", qid)
            .put("rootQuestionId", message.path("rootQuestionId").asText(qid))
            .put("review", message.path("pointReview").asBoolean()).put("answered", false);
        if (message.hasNonNull("seedQuestionId")) {
          item.put("seedQuestionId", message.path("seedQuestionId").asText());
          for (String key : List.of("seedQuestionTitle", "seedQuestionUrl", "seedQuestionDifficulty"))
            if (message.hasNonNull(key)) item.set(key, message.path(key).deepCopy());
        }
        byPoint.put(id(point), item);
      }
      if (answered.contains(qid)) item.put("answered", true);
    }
    byPoint.values().forEach(items::add);
    int answeredCount = 0, reviewCount = 0;
    for (var item : byPoint.values()) {
      if (item.path("answered").asBoolean()) answeredCount++;
      if (item.path("review").asBoolean()) reviewCount++;
    }
    return result.put("askedCount", items.size()).put("answeredCount", answeredCount)
        .put("newCount", items.size() - reviewCount).put("reviewCount", reviewCount);
  }

  private static final class PointStats {
    int askedCount;
    int answeredCount;
    Instant lastAskedAt = Instant.MIN;
    String lastSessionId;
    final Set<String> usedSeedIds = new HashSet<>();
  }

  /** 汇总历史 Agent 考点覆盖情况，仅公开考点标题与真实统计，不暴露内部场景或评分边界。 */
  public ObjectNode coverageSummary(String requestedLevel) {
    String level = (requestedLevel == null || requestedLevel.isBlank()) ? "ALL" : requestedLevel.trim().toUpperCase(java.util.Locale.ROOT);
    if (!Set.of("ALL", "INTERN", "JUNIOR", "SENIOR").contains(level))
      throw ApiException.bad("请选择有效目标职级");
    var statsByPoint = new HashMap<String, PointStats>();
    int sessionCount = 0;
    for (var session : store.list()) {
      if (session.hasNonNull("deletedAt") || session.path("mock").asBoolean()
          || !isAgentRole(session.path("role").asText())) continue;
      if (!level.equals("ALL") && !session.path("level").asText("JUNIOR").equals(level)) continue;
      var answeredQids = new HashSet<String>();
      for (var message : session.path("messages"))
        if (message.path("role").asText().equals("USER") && !message.path("content").asText().isBlank())
          answeredQids.add(message.path("questionId").asText());
      var sessionPoints = new LinkedHashMap<String, Instant>();
      var sessionAnswered = new HashSet<String>();
      var sessionSeeds = new HashMap<String, Set<String>>();
      for (var message : session.path("messages")) {
        var point = reliablePoint(message);
        if (point == null) continue;
        String pointId = id(point);
        Instant ts = askedAt(message, session);
        sessionPoints.merge(pointId, ts, (a, b) -> a.compareTo(b) >= 0 ? a : b);
        if (answeredQids.contains(message.path("questionId").asText())) sessionAnswered.add(pointId);
        if (message.hasNonNull("seedQuestionId") && !message.path("seedQuestionId").asText().isBlank())
          sessionSeeds.computeIfAbsent(pointId, ignored -> new HashSet<>()).add(message.path("seedQuestionId").asText());
      }
      if (sessionPoints.isEmpty()) continue;
      sessionCount++;
      String sid = session.path("id").asText();
      sessionPoints.forEach((pointId, ts) -> {
        var st = statsByPoint.computeIfAbsent(pointId, ignored -> new PointStats());
        st.askedCount++;
        if (sessionAnswered.contains(pointId)) st.answeredCount++;
        if (ts.compareTo(st.lastAskedAt) >= 0) {
          st.lastAskedAt = ts;
          st.lastSessionId = sid;
        }
        var usedSeeds = sessionSeeds.get(pointId);
        if (usedSeeds != null) st.usedSeedIds.addAll(usedSeeds);
      });
    }
    var themeLabels = new LinkedHashMap<String, String>();
    for (var theme : catalog.publicView().path("themes"))
      themeLabels.put(theme.path("id").asText(), theme.path("label").asText());
    var pointsByTheme = new LinkedHashMap<String, List<ObjectNode>>();
    for (String themeId : AgentTopicCatalog.THEME_IDS) pointsByTheme.put(themeId, new ArrayList<>());
    for (var point : catalog.points())
      pointsByTheme.computeIfAbsent(point.path("theme").asText(), ignored -> new ArrayList<>()).add(point);

    var result = json.createObjectNode().put("level", level);
    var themesArray = result.putArray("themes");
    int totalPoints = 0, practicedPoints = 0, answeredPoints = 0;
    for (var entry : pointsByTheme.entrySet()) {
      String themeId = entry.getKey();
      var themePoints = entry.getValue();
      var themeNode = themesArray.addObject()
          .put("id", themeId)
          .put("label", themeLabels.getOrDefault(themeId, themeId));
      var pointIdsInTheme = new HashSet<String>();
      int themePracticed = 0, themeAnswered = 0;
      Instant themeLastAsked = Instant.MIN;
      var pointsArray = themeNode.putArray("points");
      for (var point : themePoints) {
        String pid = id(point);
        pointIdsInTheme.add(pid);
        totalPoints++;
        var st = statsByPoint.get(pid);
        int asked = st == null ? 0 : st.askedCount;
        int answered = st == null ? 0 : st.answeredCount;
        String status = asked == 0 ? "UNPRACTICED" : answered > 0 ? "ANSWERED" : "ASKED";
        if (asked > 0) { themePracticed++; practicedPoints++; }
        if (answered > 0) { themeAnswered++; answeredPoints++; }
        if (st != null && st.lastAskedAt.compareTo(themeLastAsked) > 0) themeLastAsked = st.lastAskedAt;
        var pNode = pointsArray.addObject()
            .put("id", pid)
            .put("title", point.path("title").asText())
            .put("status", status)
            .put("askedCount", asked)
            .put("answeredCount", answered)
            .put("seedCount", seeds.countForPoint(pid))
            .put("usedSeedCount", st == null ? 0 : st.usedSeedIds.size());
        if (st != null && !st.lastAskedAt.equals(Instant.MIN)) pNode.put("lastAskedAt", st.lastAskedAt.toString());
        if (st != null && st.lastSessionId != null && !st.lastSessionId.isBlank()) pNode.put("lastSessionId", st.lastSessionId);
      }
      themeNode.put("totalPoints", themePoints.size())
          .put("practicedPoints", themePracticed)
          .put("answeredPoints", themeAnswered)
          .put("seedCount", seeds.countForTheme(pointIdsInTheme));
      if (!themeLastAsked.equals(Instant.MIN)) themeNode.put("lastAskedAt", themeLastAsked.toString());
    }
    result.put("totalPoints", totalPoints)
        .put("practicedPoints", practicedPoints)
        .put("answeredPoints", answeredPoints)
        .put("sessionCount", sessionCount);
    result.set("seedCatalog", seeds.summary(json));
    return result;
  }

  private String id(JsonNode point) { return point.path("id").asText(); }
}
