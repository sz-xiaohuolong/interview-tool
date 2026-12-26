package cn.interview.client.jobsearch;

import cn.interview.entity.jobsearch.JobRecord;
import cn.interview.entity.jobsearch.JobType;
import cn.interview.exception.ApiException;
import cn.interview.service.jobsearch.JobCityCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** 本地回环 HTTP 服务测试编程导航 RSC 解析、拆条过滤、二次抓取与安全降级。 */
class CodefatherJobSourceGatewayTest {
    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    private String startServer(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private String rscWrap(String payloadJson) {
        return "1a:I[1234,[\"app\"],\"default\"]\n"
                + "2:[\"$\",\"div\",null," + payloadJson + "]\n"
                + "3:[\"$\",\"footer\",null,{\"ok\":true}]\n";
    }

    @Test
    void parsesRscPayloadSendsHeadersAndParamsAndExpandsPositionsWithCapAndPagination() throws Exception {
        var queries = new ArrayList<String>();
        var headersSeen = new ArrayList<String>();
        var callCount = new AtomicInteger();
        String baseUrl = startServer(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("/job/recruitment".equals(path)) {
                headersSeen.add(exchange.getRequestHeaders().getFirst("RSC") + "|"
                        + exchange.getRequestHeaders().getFirst("Next-Url"));
                String rawQuery = exchange.getRequestURI().getRawQuery();
                queries.add(rawQuery == null ? "" : URLDecoder.decode(rawQuery, StandardCharsets.UTF_8));
                int call = callCount.incrementAndGet();
                if (call == 1) {
                    String payload = """
                            {"initialData":[
                              {"id":"101","companyName":"星河科技","industry":"互联网","locationList":["北京","上海","广州","深圳","杭州"],
                               "positionList":["Java后端工程师","Java架构师","Java开发","Java实习","Java平台","Java测试","Java运维"],
                               "recruitType":1,"programmingType":1,"batch":"26秋招","applyUrl":"http://127.0.0.1:%PORT%/apply/wechat",
                               "createTime":1798073178000,"updateTime":1798073278000},
                              {"id":"102","companyName":"无关制造","industry":"制造","locationList":["北京"],
                               "positionList":["机械设计","装配工"],"recruitType":1,"programmingType":2,"batch":"26秋招",
                               "applyUrl":"https://example.com/102","createTime":1798073178000,"updateTime":1798073178000}
                            ],"initialTotal":75,"initialParams":{"current":1,"pageSize":50,"queryType":"all","recruitType":"$undefined","selectedCity":"北京"}}
                            """.replace("%PORT%", String.valueOf(server.getAddress().getPort()));
                    send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(payload));
                    return;
                }
                String payload2 = """
                        {"initialData":[
                          {"id":"103","companyName":"Java云厂商","industry":"云计算","locationList":["北京"],
                           "positionList":[],"recruitType":3,"programmingType":1,"batch":"暑期实习",
                           "applyUrl":"http://127.0.0.1:%PORT%/apply/fail","createTime":1798073178000,"updateTime":1798073178000}
                        ],"initialTotal":75,"initialParams":{"current":2,"pageSize":50,"queryType":"all","recruitType":"$undefined","selectedCity":"北京"}}
                        """.replace("%PORT%", String.valueOf(server.getAddress().getPort()));
                send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(payload2));
                return;
            }
            if ("/apply/wechat".equals(path)) {
                String html = """
                        <html><body>
                          <nav>导航杂项</nav>
                          <div id="js_content">
                            <div class="inner"><p>岗位职责：负责高并发 Java 后端服务开发与性能优化，参与核心架构设计。</p></div>
                            <p>任职要求：熟悉 Spring Boot、SQLite/MySQL、Redis 与分布式系统常见设计模式。</p>
                            <script>window.__secret = "skip";</script>
                          </div>
                        </body></html>
                        """;
                send(exchange, 200, "text/html; charset=utf-8", html);
                return;
            }
            send(exchange, 500, "text/plain; charset=utf-8", "boom");
        });

        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, true);
        var gateway = new CodefatherJobSourceGateway(client, new JobCityCatalog());
        try (var cursor = gateway.open("CODEFATHER", "Java", "beijing")) {
            var batch = cursor.next();
            assertThat(headersSeen).containsExactly("1|/job/recruitment", "1|/job/recruitment");
            assertThat(queries.get(0)).doesNotContain("queryType=").contains("selectedCity=北京");
            assertThat(queries.get(1)).contains("current=2").doesNotContain("queryType=").contains("selectedCity=北京");
            assertThat(batch.hasMore()).isFalse();
            // 星河科技命中 7 个岗位但每家最多 5 条；Java云厂商空岗位列表按公司名兜底保留 1 条
            assertThat(batch.jobs()).hasSize(6);
            assertThat(batch.jobs()).extracting(JobRecord::key)
                    .containsExactly(
                            "CODEFATHER:101-0",
                            "CODEFATHER:101-1",
                            "CODEFATHER:101-2",
                            "CODEFATHER:101-3",
                            "CODEFATHER:101-4",
                            "CODEFATHER:103");
            JobRecord first = batch.jobs().getFirst();
            assertThat(first.city()).isEqualTo("北京");
            assertThat(first.location()).isEqualTo("北京·上海·广州·深圳 等5地");
            assertThat(first.experienceText()).isEqualTo("校招·26秋招");
            assertThat(first.jobType()).isEqualTo(JobType.CAMPUS);
            assertThat(batch.jobs().getLast().jobType()).isEqualTo(JobType.SUMMER_INTERNSHIP);

            JobRecord detailed = cursor.detail(first);
            assertThat(detailed.description())
                    .contains("【编程导航招聘公告摘要】")
                    .contains("星河科技")
                    .contains("【投递页抓取正文】")
                    .contains("负责高并发 Java 后端服务开发与性能优化")
                    .doesNotContain("导航杂项")
                    .doesNotContain("window.__secret");

            JobRecord fallback = cursor.detail(batch.jobs().getLast());
            assertThat(fallback.description())
                    .contains("【编程导航招聘公告摘要】")
                    .contains("Java云厂商")
                    .contains("未能直接提取该投递页的完整岗位 JD 正文");
        }
    }

    @Test
    void matchesCompanyNameFallbackAndRejectsPrivateApplyFetchByDefault() throws Exception {
        String baseUrl = startServer(exchange -> {
            if ("/job/recruitment".equals(exchange.getRequestURI().getPath())) {
                String payload = """
                        {"initialData":[
                          {"id":"201","companyName":"深海量化","industry":"金融","locationList":["深圳"],
                           "positionList":["后端研发","系统工程"],"recruitType":2,"programmingType":1,"batch":"",
                           "applyUrl":"http://127.0.0.1:%PORT%/apply/private","createTime":1798073178000,"updateTime":1798073178000}
                        ],"initialTotal":1,"initialParams":{"current":1,"pageSize":50,"queryType":"all","recruitType":"$undefined","selectedCity":"$undefined"}}
                        """.replace("%PORT%", String.valueOf(server.getAddress().getPort()));
                send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(payload));
                return;
            }
            send(exchange, 200, "text/html; charset=utf-8",
                    "<html><body><div id=\"js_content\"><p>这是绝对不应该被默认模式抓到的内网正文内容，长度足够超过四十个字符。</p></div></body></html>");
        });

        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, false);
        var gateway = new CodefatherJobSourceGateway(client, new JobCityCatalog());
        try (var cursor = gateway.open("CODEFATHER", "深海量化", "all")) {
            var batch = cursor.next();
            assertThat(batch.jobs()).hasSize(2);
            assertThat(batch.jobs()).extracting(JobRecord::title).containsExactly("后端研发", "系统工程");
            JobRecord detailed = cursor.detail(batch.jobs().getFirst());
            assertThat(detailed.description())
                    .doesNotContain("不应该被默认模式抓到")
                    .contains("未能直接提取该投递页的完整岗位 JD 正文");
        }
    }

    @Test
    void mapsHttpErrorCodesAndMalformedRscToStandardApiExceptions() throws Exception {
        var mode = new AtomicInteger();
        String baseUrl = startServer(exchange -> {
            int current = mode.get();
            if (current == 0) send(exchange, 429, "text/plain", "slow down");
            else if (current == 1) send(exchange, 403, "text/plain", "forbidden");
            else send(exchange, 200, "text/x-component", "1a:hello world no payload here");
        });
        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, false);

        assertThatThrownBy(() -> client.fetchPage(1, 50, null, "all", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code).isEqualTo("RATE_LIMITED"));

        mode.set(1);
        assertThatThrownBy(() -> client.fetchPage(1, 50, null, "all", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code).isEqualTo("SESSION_EXPIRED"));

        mode.set(2);
        assertThatThrownBy(() -> client.fetchPage(1, 50, null, "all", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code).isEqualTo("SOURCE_CHANGED"));
    }

    @Test
    void stripsUnclosedScriptAndDropsScriptLeakPayloads() throws Exception {
        String baseUrl = startServer(exchange -> send(exchange, 200, "text/html; charset=utf-8",
                "<html><body><script>(function(){window.cgiDataNew={msg:'truncated script body that is very long and never closes"));
        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, true);
        assertThat(client.fetchApplyPageText(baseUrl + "/apply/truncated")).isEmpty();
    }

    @Test
    void forwardsRecruitTypeFilterAndMapsCampusFullTimeAndInternshipTypes() throws Exception {
        var seenQueries = new ArrayList<String>();
        String baseUrl = startServer(exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            String decoded = rawQuery == null ? "" : URLDecoder.decode(rawQuery, StandardCharsets.UTF_8);
            seenQueries.add(decoded);
            int rt = decoded.contains("recruitType=1") ? 1 : decoded.contains("recruitType=2") ? 2 : 3;
            String batch = rt == 1 ? "26秋招" : rt == 2 ? "社招" : "实习";
            String pos = rt == 3 ? "后端日常实习" : "Java工程师";
            String payload = """
                    {"initialData":[
                      {"id":"30%RT%","companyName":"测试公司","industry":"互联网","locationList":["北京"],
                       "positionList":["%POS%"],"recruitType":%RT%,"programmingType":1,"batch":"%BATCH%",
                       "applyUrl":"https://example.com/apply/%RT%","createTime":1798073178000,"updateTime":1798073178000}
                    ],"initialTotal":1,"initialParams":{"current":1,"pageSize":50,"queryType":"all","recruitType":%RT%,"selectedCity":"$undefined"}}
                    """
                    .replace("%RT%", String.valueOf(rt))
                    .replace("%POS%", pos)
                    .replace("%BATCH%", batch);
            send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(payload));
        });

        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, false);
        var gateway = new CodefatherJobSourceGateway(client, new JobCityCatalog());
        try (var campus = gateway.open("CODEFATHER", "全部", "all", "CAMPUS");
             var fullTime = gateway.open("CODEFATHER", "全部", "all", "FULL_TIME");
             var internship = gateway.open("CODEFATHER", "全部", "all", "INTERNSHIP")) {
            assertThat(campus.next().jobs().getFirst().jobType()).isEqualTo(JobType.CAMPUS);
            assertThat(fullTime.next().jobs().getFirst().jobType()).isEqualTo(JobType.FULL_TIME);
            assertThat(internship.next().jobs().getFirst().jobType()).isEqualTo(JobType.DAILY_INTERNSHIP);
        }
        assertThat(seenQueries.get(0)).contains("recruitType=1");
        assertThat(seenQueries.get(1)).contains("recruitType=2");
        assertThat(seenQueries.get(2)).contains("recruitType=3");
        assertThatThrownBy(() -> gateway.open("CODEFATHER", "全部", "all", "INVALID"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不支持的招聘类型");
    }

    @Test
    void aggregatesMultipleKeywordsOrUnionWithRoundRobinAndPreservesSlashTags() throws Exception {
        var callCount = new AtomicInteger();
        String baseUrl = startServer(exchange -> {
            int call = callCount.incrementAndGet();
            if (call == 1) {
                String payload = """
                        {"initialData":[
                          {"id":"401","companyName":"甲公司","industry":"互联网","locationList":["北京"],
                           "positionList":["后端开发1","后端开发2","AI应用工程师"],"recruitType":1,"programmingType":1,"batch":"27秋招",
                           "applyUrl":"https://example.com/401","createTime":1798073178000,"updateTime":1798073178000}
                        ],"initialTotal":75,"initialParams":{"current":1,"pageSize":50,"queryType":"$undefined","recruitType":"$undefined","selectedCity":"$undefined"}}
                        """;
                send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(payload));
                return;
            }
            String payload2 = """
                    {"initialData":[
                      {"id":"402","companyName":"乙公司","industry":"AI","locationList":["上海"],
                       "positionList":["Agent执行底座","人工智能/算法"],"recruitType":3,"programmingType":1,"batch":"实习",
                       "applyUrl":"https://example.com/402","createTime":1798073178000,"updateTime":1798073178000}
                    ],"initialTotal":75,"initialParams":{"current":2,"pageSize":50,"queryType":"$undefined","recruitType":"$undefined","selectedCity":"$undefined"}}
                    """;
            send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(payload2));
        });

        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, false);
        var gateway = new CodefatherJobSourceGateway(client, new JobCityCatalog());
        try (var cursor = gateway.open("CODEFATHER", "AI应用 Agent 后端", "all")) {
            var batch = cursor.next();
            assertThat(batch.jobs()).hasSize(4);
            // 轮转交错确保前 3 条同时覆盖 AI应用、Agent、后端三个方向
            assertThat(batch.jobs().subList(0, 3)).extracting(JobRecord::title)
                    .containsExactlyInAnyOrder("AI应用工程师", "Agent执行底座", "后端开发1");
        }

        callCount.set(0);
        try (var slashCursor = gateway.open("CODEFATHER", "人工智能/算法、后端开发", "all")) {
            var batch = slashCursor.next();
            assertThat(batch.jobs()).extracting(JobRecord::title)
                    .containsExactlyInAnyOrder("人工智能/算法", "后端开发1", "后端开发2");
        }
    }

    @Test
    void fallsBackToAllJobTypesWhenProgrammingQueryHasZeroHits() throws Exception {
        var seenQueries = new ArrayList<String>();
        String baseUrl = startServer(exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            String decoded = rawQuery == null ? "" : URLDecoder.decode(rawQuery, StandardCharsets.UTF_8);
            seenQueries.add(decoded);
            if (!decoded.contains("queryType=all")) {
                String emptyProg = """
                        {"initialData":[
                          {"id":"501","companyName":"科技公司","industry":"互联网","locationList":["北京"],
                           "positionList":["后端开发"],"recruitType":3,"programmingType":1,"batch":"实习",
                           "applyUrl":"https://example.com/501","createTime":1798073178000,"updateTime":1798073178000}
                        ],"initialTotal":1,"initialParams":{"current":1,"pageSize":50,"queryType":"$undefined","recruitType":3,"selectedCity":"$undefined"}}
                        """;
                send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(emptyProg));
                return;
            }
            String allPayload = """
                    {"initialData":[
                      {"id":"502","companyName":"毕马威","industry":"金融","locationList":["北京"],
                       "positionList":["风控"],"recruitType":3,"programmingType":2,"batch":"实习",
                       "applyUrl":"https://example.com/502","createTime":1798073178000,"updateTime":1798073178000}
                    ],"initialTotal":1,"initialParams":{"current":1,"pageSize":50,"queryType":"all","recruitType":3,"selectedCity":"$undefined"}}
                    """;
            send(exchange, 200, "text/x-component; charset=utf-8", rscWrap(allPayload));
        });

        var client = new CodefatherRecruitmentClient(json, baseUrl, "", 5, false);
        var gateway = new CodefatherJobSourceGateway(client, new JobCityCatalog());
        try (var cursor = gateway.open("CODEFATHER", "风控", "all", "INTERNSHIP")) {
            var batch = cursor.next();
            assertThat(seenQueries).hasSize(2);
            assertThat(seenQueries.get(0)).doesNotContain("queryType=");
            assertThat(seenQueries.get(1)).contains("queryType=all");
            assertThat(batch.jobs()).extracting(JobRecord::title).containsExactly("风控");
        }
    }

    @Test
    void compositeGatewayAggregatesMultiKeywordsForCdpAndPreservesTwoWordCompoundQuery() {
        var openedKeywords = new ArrayList<String>();
        JobSourceGateway fakeCdp = (source, keyword, cityId) -> {
            openedKeywords.add(keyword);
            return new JobSourceGateway.Cursor() {
                public JobSourceGateway.Batch next() {
                    var j = new JobRecord(source + ":" + keyword, source, keyword, keyword + "岗位",
                            "合成公司", "深圳", "深圳", "https://example.com/" + keyword,
                            "", null, null, null, null, null, null, "2026-10-24T00:00:00Z", null, null);
                    return new JobSourceGateway.Batch(List.of(j), false);
                }
                public JobRecord detail(JobRecord job) {
                    return job.withDescription("来自游标:" + keyword, "2026-10-24T00:01:00Z");
                }
                public void close() {}
            };
        };
        var composite = new CompositeJobSourceGateway(fakeCdp, fakeCdp);

        try (var c1 = composite.open("BOSS", "AI应用 Agent 后端", "shenzhen")) {
            var batch = c1.next();
            assertThat(openedKeywords).containsExactly("AI应用", "Agent", "后端");
            assertThat(batch.jobs()).extracting(JobRecord::sourceId).containsExactly("AI应用", "Agent", "后端");
            assertThat(c1.detail(batch.jobs().get(1)).description()).isEqualTo("来自游标:Agent");
        }

        openedKeywords.clear();
        try (var c2 = composite.open("BOSS", "Java 后端", "shenzhen")) {
            c2.next();
            assertThat(openedKeywords).containsExactly("Java 后端");
        }

        openedKeywords.clear();
        try (var c3 = composite.open("BOSS", "AI应用、后端", "shenzhen")) {
            c3.next();
            assertThat(openedKeywords).containsExactly("AI应用", "后端");
        }
    }
}
