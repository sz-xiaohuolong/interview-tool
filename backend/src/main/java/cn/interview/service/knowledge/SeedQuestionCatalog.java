package cn.interview.service.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 独立原题索引只提供出题素材，不承担技术答案或能力目录职责。 */
public final class SeedQuestionCatalog {
  public static final List<String> RESOURCE_PATHS = List.of(
      "/knowledge/questions/javabetter-agent.json",
      "/knowledge/questions/mianshiya-agent.json");
  private final List<ObjectNode> questions = new ArrayList<>();
  private final Map<String, Integer> sourceCounts = new LinkedHashMap<>();
  private final Set<String> mappedPointIds = new HashSet<>();

  public SeedQuestionCatalog(ObjectMapper json) {
    try {
      var catalog = new AgentTopicCatalog(json);
      var ids = new HashSet<String>();
      var urls = new HashSet<String>();
      for (String resourcePath : RESOURCE_PATHS) {
        try (var input = getClass().getResourceAsStream(resourcePath)) {
          if (input == null) throw new IllegalArgumentException("Missing resource: " + resourcePath);
          var root = json.readTree(input);
          if (root.path("schemaVersion").asInt() != 1 || !root.path("questions").isArray()
              || root.path("questions").isEmpty()) throw new IllegalArgumentException();
          for (var node : root.path("questions")) {
            for (String key : List.of("id", "title", "originalTitle", "url", "difficulty", "source", "verifiedAt"))
              if (!node.path(key).isTextual() || node.path(key).asText().isBlank()) throw new IllegalArgumentException();
            var uri = URI.create(node.path("url").asText());
            if (!ids.add(node.path("id").asText()) || !urls.add(uri.toString()) || !isAllowedSourceUrl(uri)
                || !Set.of("EASY", "MEDIUM", "HARD").contains(node.path("difficulty").asText())
                || !node.path("pointIds").isArray() || node.path("pointIds").isEmpty() || node.has("answer"))
              throw new IllegalArgumentException();
            for (var point : node.path("pointIds")) {
              String pointId = point.asText();
              if (catalog.point(pointId) == null) throw new IllegalArgumentException();
              mappedPointIds.add(pointId);
            }
            questions.add(((ObjectNode) node).deepCopy());
            sourceCounts.merge(node.path("source").asText(), 1, Integer::sum);
          }
        }
      }
      if (questions.size() < 50 || questions.size() > 300) throw new IllegalArgumentException();
    } catch (Exception error) {
      throw new IllegalStateException("独立题目素材目录无效，请检查题目身份、考点映射、难度与原题链接", error);
    }
  }

  private static boolean isAllowedSourceUrl(URI uri) {
    if (!"https".equals(uri.getScheme()) || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getQuery() != null)
      return false;
    String host = uri.getHost();
    String path = uri.getPath();
    if (host == null || path == null) return false;
    if ("javabetter.cn".equals(host) && path.startsWith("/ai/video/")) return true;
    return "www.mianshiya.com".equals(host) && path.startsWith("/bank/") && path.contains("/question/");
  }

  public ObjectNode choose(String pointId, String level, Set<String> used) {
    int target = switch (level) { case "SENIOR" -> 2; case "INTERN" -> 0; default -> 1; };
    return questions.stream().filter(q -> !used.contains(q.path("id").asText()))
        .filter(q -> containsPoint(q, pointId))
        .min(Comparator.comparingInt(q -> Math.abs(List.of("EASY", "MEDIUM", "HARD").indexOf(q.path("difficulty").asText()) - target)))
        .map(ObjectNode::deepCopy).orElse(null);
  }

  public ObjectNode question(String id) {
    return questions.stream().filter(q -> q.path("id").asText().equals(id)).findFirst().map(ObjectNode::deepCopy).orElse(null);
  }

  public int countForPoint(String pointId) {
    return (int) questions.stream().filter(q -> containsPoint(q, pointId)).count();
  }

  public int countForTheme(Set<String> themePointIds) {
    return (int) questions.stream().filter(q -> {
      for (var id : q.path("pointIds")) if (themePointIds.contains(id.asText())) return true;
      return false;
    }).count();
  }

  public ObjectNode summary(ObjectMapper json) {
    var result = json.createObjectNode().put("total", questions.size()).put("mappedPoints", mappedPointIds.size());
    var sources = result.putArray("sources");
    sourceCounts.forEach((name, count) -> sources.addObject().put("name", name).put("count", count));
    return result;
  }

  private static boolean containsPoint(JsonNode question, String pointId) {
    for (var id : question.path("pointIds")) if (id.asText().equals(pointId)) return true;
    return false;
  }
}
