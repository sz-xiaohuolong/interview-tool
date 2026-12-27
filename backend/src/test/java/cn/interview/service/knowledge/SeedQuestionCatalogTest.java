package cn.interview.service.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class SeedQuestionCatalogTest {
  final ObjectMapper json = new ObjectMapper();

  @Test void 保留六十考点并验证多来源独立题单身份原题链接难度与映射() throws Exception {
    var points = new AgentTopicCatalog(json);
    assertThat(points.points()).hasSize(60);
    var catalog = new SeedQuestionCatalog(json);
    var summary = catalog.summary(json);
    assertThat(summary.path("total").asInt()).isEqualTo(96);
    assertThat(summary.path("mappedPoints").asInt()).isEqualTo(37);
    assertThat(summary.path("sources")).hasSize(2);
    var ids = new HashSet<String>(); var urls = new HashSet<String>();
    for (String path : SeedQuestionCatalog.RESOURCE_PATHS) {
      try (var stream = getClass().getResourceAsStream(path)) {
        assertThat(stream).as("独立题目素材目录: " + path).isNotNull();
        var document = json.readTree(stream);
        assertThat(document.path("questions").size()).isGreaterThanOrEqualTo(30);
        for (var q : document.path("questions")) {
          assertThat(ids.add(q.path("id").asText())).isTrue();
          assertThat(urls.add(q.path("url").asText())).isTrue();
          String url = q.path("url").asText();
          assertThat(url.startsWith("https://javabetter.cn/ai/video/")
              || url.startsWith("https://www.mianshiya.com/bank/")).isTrue();
          assertThat(q.path("difficulty").asText()).isIn("EASY", "MEDIUM", "HARD");
          assertThat(q.path("title").asText()).isNotBlank();
          assertThat(q.has("answer")).isFalse();
          assertThat(q.path("pointIds")).isNotEmpty();
          for (var id : q.path("pointIds")) assertThat(points.point(id.asText())).isNotNull();
        }
      }
    }
    assertThat(ids).hasSize(96);
    assertThat(catalog.countForPoint("tool-result-information-budget")).isGreaterThanOrEqualTo(1);
    assertThat(catalog.countForPoint("untrusted-tool-output-boundary")).isGreaterThanOrEqualTo(1);
  }
}
