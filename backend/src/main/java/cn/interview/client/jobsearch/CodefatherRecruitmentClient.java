package cn.interview.client.jobsearch;

import cn.interview.exception.ApiException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 编程导航公开招聘公告（Next.js RSC 接口）原生 Java 客户端，零额外依赖。 */
@Component
public class CodefatherRecruitmentClient {
    static final int MAX_PAGE_SIZE = 50;
    static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_APPLY_BYTES = 3 * 1024 * 1024;
    private static final int MAX_APPLY_CHARS = 12_000;
    private static final int MAX_REDIRECTS = 3;
    private static final Duration APPLY_TIMEOUT = Duration.ofSeconds(10);
    private static final String RSC_MARKER = "{\"initialData\":";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String NEXT_ROUTER_STATE_TREE =
            "%5B%22%22%2C%7B%22children%22%3A%5B%22(index)%22%2C%7B%22children%22%3A%5B%22job%22%2C"
                    + "%7B%22children%22%3A%5B%22recruitment%22%2C%7B%22children%22%3A%5B%22__PAGE__%22%2C%7B%7D%2C"
                    + "null%2Cnull%5D%7D%2Cnull%2Cnull%5D%7D%2Cnull%2Cnull%5D%7D%2Cnull%2Cnull%5D%7D%2Cnull%2Cnull%2Ctrue%5D";

    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset=([A-Za-z0-9._-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_COMMENT_PATTERN = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern SCRIPT_STYLE_PATTERN = Pattern.compile(
            "<(script|style|noscript)\\b[^>]*>.*?</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern UNCLOSED_SCRIPT_STYLE_PATTERN = Pattern.compile(
            "<(script|style|noscript)\\b[^>]*>.*$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern BLOCK_BREAK_PATTERN = Pattern.compile(
            "(?i)<br\\s*/?>|</(?:p|div|li|h[1-6]|tr|section|article|blockquote)>");
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern NUMERIC_ENTITY_PATTERN = Pattern.compile("&#(x?[0-9a-fA-F]+);");
    private static final Pattern JS_CONTENT_OPEN_PATTERN = Pattern.compile(
            "<div\\b[^>]*\\bid\\s*=\\s*[\"']js_content[\"'][^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIV_TAG_PATTERN = Pattern.compile("</?div\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARTICLE_PATTERN = Pattern.compile(
            "<(article|main)\\b[^>]*>(.*?)</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern BODY_PATTERN = Pattern.compile(
            "<body\\b[^>]*>(.*?)</body>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ANTI_BOT_TEXT_PATTERN = Pattern.compile(
            "环境异常|完成验证后即可继续访问|请在微信客户端打开链接|请拖动滑块|人机验证");
    private static final Pattern SCRIPT_LEAK_PATTERN = Pattern.compile(
            "window\\.cgiDataNew|\\btry\\s*\\{\\s*window\\.|^\\s*\\(function\\s*\\(", Pattern.DOTALL);

    private final ObjectMapper json;
    private final String baseUrl;
    private final String sessionCookie;
    private final Duration timeout;
    private final boolean allowPrivateApplyFetch;
    private final HttpClient httpClient;

    public record RecruitmentItem(
            String id,
            String companyName,
            String industry,
            List<String> locations,
            List<String> positions,
            Integer recruitType,
            Integer programmingType,
            String batch,
            String applyUrl,
            Long createTimeMs,
            Long updateTimeMs,
            Long deadlineMs) {}

    public record RecruitmentPage(List<RecruitmentItem> items, int total, int current, int pageSize) {}

    @Autowired
    public CodefatherRecruitmentClient(
            ObjectMapper json,
            @Value("${app.job-search.codefather.base-url:https://www.codefather.cn}") String baseUrl,
            @Value("${app.job-search.codefather.session-cookie:}") String sessionCookie,
            @Value("${app.job-search.codefather.timeout-seconds:15}") int timeoutSeconds) {
        this(json, baseUrl, sessionCookie, timeoutSeconds, false);
    }

    CodefatherRecruitmentClient(
            ObjectMapper json,
            String baseUrl,
            String sessionCookie,
            int timeoutSeconds,
            boolean allowPrivateApplyFetch) {
        this.json = json;
        this.baseUrl = stripTrailingSlash(baseUrl == null || baseUrl.isBlank() ? "https://www.codefather.cn" : baseUrl);
        this.sessionCookie = sessionCookie == null ? "" : sessionCookie.strip();
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.allowPrivateApplyFetch = allowPrivateApplyFetch;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public RecruitmentPage fetchPage(int current, int pageSize, Integer recruitType, String jobType, String city) {
        if (current < 1) throw ApiException.bad("页码必须大于等于 1");
        if (pageSize < 1) throw ApiException.bad("每页数量必须大于等于 1");
        int effectiveSize = Math.min(pageSize, MAX_PAGE_SIZE);
        String queryType = mapJobType(jobType);

        var queryParts = new ArrayList<String>();
        if (current > 1) queryParts.add("current=" + current);
        if (effectiveSize != DEFAULT_PAGE_SIZE) queryParts.add("pageSize=" + effectiveSize);
        if (queryType != null) queryParts.add("queryType=" + enc(queryType));
        if (recruitType != null) queryParts.add("recruitType=" + recruitType);
        if (city != null && !city.isBlank()) queryParts.add("selectedCity=" + enc(city.strip()));

        String url = baseUrl + "/job/recruitment" + (queryParts.isEmpty() ? "" : "?" + String.join("&", queryParts));
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .GET()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "*/*")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .header("Referer", baseUrl + "/job/recruitment")
                .header("RSC", "1")
                .header("Next-Url", "/job/recruitment")
                .header("Next-Router-State-Tree", NEXT_ROUTER_STATE_TREE);
        if (!sessionCookie.isEmpty()) req.header("Cookie", sessionCookie);

        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpTimeoutException e) {
            throw new ApiException(504, "SOURCE_TIMEOUT", "招聘来源读取超时");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(504, "SOURCE_TIMEOUT", "招聘来源读取超时");
        } catch (IOException | RuntimeException e) {
            throw new ApiException(502, "SOURCE_NETWORK", "来源访问失败");
        }

        int status = response.statusCode();
        if (status == 429) throw new ApiException(429, "RATE_LIMITED", "访问过于频繁");
        if (status == 401 || status == 403) throw new ApiException(503, "SESSION_EXPIRED", "来源会话不可用");
        if (status >= 400) throw new ApiException(502, "SOURCE_NETWORK", "来源访问失败");

        String body = new String(response.body(), StandardCharsets.UTF_8);
        return parseRscPayload(body, current, effectiveSize);
    }

    RecruitmentPage parseRscPayload(String body, int fallbackCurrent, int fallbackSize) {
        int idx = body.indexOf(RSC_MARKER);
        if (idx < 0) throw new ApiException(502, "SOURCE_CHANGED", "招聘来源页面结构发生变化");
        JsonNode root;
        try (JsonParser parser = json.getFactory().createParser(body.substring(idx))) {
            root = json.readTree(parser);
        } catch (IOException | RuntimeException e) {
            throw new ApiException(502, "SOURCE_CHANGED", "招聘来源页面结构发生变化");
        }
        if (root == null || !root.isObject() || !root.path("initialData").isArray()) {
            throw new ApiException(502, "SOURCE_CHANGED", "招聘来源页面结构发生变化");
        }

        var items = new ArrayList<RecruitmentItem>();
        for (JsonNode node : root.path("initialData")) {
            String id = optionalText(node, "id");
            if (id == null) continue;
            items.add(new RecruitmentItem(
                    id,
                    text(node, "companyName"),
                    optionalText(node, "industry"),
                    stringList(node.path("locationList")),
                    stringList(node.path("positionList")),
                    optionalInt(node, "recruitType"),
                    optionalInt(node, "programmingType"),
                    optionalText(node, "batch"),
                    optionalText(node, "applyUrl"),
                    optionalLong(node, "createTime"),
                    optionalLong(node, "updateTime"),
                    optionalLong(node, "deadline")));
        }

        JsonNode params = root.path("initialParams");
        int total = root.path("initialTotal").asInt(0);
        int current = params.path("current").asInt(fallbackCurrent);
        int size = params.path("pageSize").asInt(fallbackSize);
        if (size < 1) size = fallbackSize;
        return new RecruitmentPage(List.copyOf(items), Math.max(0, total), Math.max(1, current), size);
    }

    /** 尝试二次抓取投递链接正文；任何异常或反爬提示均静默降级为 empty。 */
    public Optional<String> fetchApplyPageText(String applyUrl) {
        URI current = validateApplyUri(applyUrl);
        if (current == null) return Optional.empty();
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!allowPrivateApplyFetch && resolvesToNonPublicAddress(current.getHost())) {
                    return Optional.empty();
                }
                HttpRequest request = HttpRequest.newBuilder(current)
                        .timeout(APPLY_TIMEOUT)
                        .GET()
                        .header("User-Agent", USER_AGENT)
                        .header("Accept", "text/html,text/plain;q=0.9,*/*;q=0.1")
                        .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                        .build();
                HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    closeQuietly(response.body());
                    if (hop == MAX_REDIRECTS) return Optional.empty();
                    String location = response.headers().firstValue("Location").orElse("");
                    if (location.isBlank()) return Optional.empty();
                    current = validateApplyUri(current.resolve(location).toString());
                    if (current == null) return Optional.empty();
                    continue;
                }
                try (InputStream in = response.body()) {
                    if (status < 200 || status >= 300) return Optional.empty();
                    String contentType = response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
                    if (!contentType.isEmpty() && !contentType.contains("text/html") && !contentType.contains("text/plain")) {
                        return Optional.empty();
                    }
                    byte[] bytes = readLimited(in, MAX_APPLY_BYTES);
                    String raw = new String(bytes, detectCharset(contentType));
                    String text = contentType.contains("text/plain") ? normalizePlainText(raw) : extractHtmlText(raw);
                    if (text.length() < 40
                            || ANTI_BOT_TEXT_PATTERN.matcher(text).find()
                            || SCRIPT_LEAK_PATTERN.matcher(text).find()) {
                        return Optional.empty();
                    }
                    if (text.length() > MAX_APPLY_CHARS) {
                        text = text.substring(0, MAX_APPLY_CHARS).stripTrailing() + "\n…（内容已截断，请打开原链接查看完整信息）";
                    }
                    return Optional.of(text);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // 详情页抓取失败时退回公告摘要，不阻断阅读或手动补 JD。
        }
        return Optional.empty();
    }

    static URI validateApplyUri(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            URI uri = URI.create(raw.strip());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) return null;
            if (uri.getUserInfo() != null || uri.getHost() == null || uri.getHost().isBlank()) return null;
            return uri;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean resolvesToNonPublicAddress(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) return true;
            for (InetAddress address : addresses) {
                if (address.isAnyLocalAddress()
                        || address.isLoopbackAddress()
                        || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress()
                        || address.isMulticastAddress()) {
                    return true;
                }
                byte[] raw = address.getAddress();
                // 拦截 IPv4 共享地址空间 100.64.0.0/10 与 IPv6 唯一本地地址 fc00::/7
                if (raw.length == 4 && (raw[0] & 0xFF) == 100 && (raw[1] & 0xC0) == 64) return true;
                if (raw.length == 16 && (raw[0] & 0xFE) == 0xFC) return true;
            }
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    static String extractHtmlText(String html) {
        if (html == null || html.isBlank()) return "";
        String section = extractJsContent(html);
        if (section == null) {
            Matcher article = ARTICLE_PATTERN.matcher(html);
            if (article.find()) section = article.group(2);
        }
        if (section == null) {
            Matcher body = BODY_PATTERN.matcher(html);
            section = body.find() ? body.group(1) : html;
        }
        String cleaned = HTML_COMMENT_PATTERN.matcher(section).replaceAll(" ");
        cleaned = SCRIPT_STYLE_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = UNCLOSED_SCRIPT_STYLE_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = BLOCK_BREAK_PATTERN.matcher(cleaned).replaceAll("\n");
        cleaned = TAG_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = decodeHtmlEntities(cleaned);
        return normalizePlainText(cleaned);
    }

    private static String extractJsContent(String html) {
        Matcher open = JS_CONTENT_OPEN_PATTERN.matcher(html);
        if (!open.find()) return null;
        int start = open.end();
        Matcher div = DIV_TAG_PATTERN.matcher(html);
        div.region(start, html.length());
        int depth = 1;
        while (div.find()) {
            String tag = div.group();
            if (tag.startsWith("</")) depth--;
            else if (!tag.endsWith("/>")) depth++;
            if (depth == 0) return html.substring(start, div.start());
        }
        return html.substring(start);
    }

    private static String decodeHtmlEntities(String text) {
        String decoded = text
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
        Matcher numeric = NUMERIC_ENTITY_PATTERN.matcher(decoded);
        var out = new StringBuilder(decoded.length());
        while (numeric.find()) {
            String raw = numeric.group(1);
            try {
                int codePoint = raw.startsWith("x") || raw.startsWith("X")
                        ? Integer.parseInt(raw.substring(1), 16)
                        : Integer.parseInt(raw, 10);
                if (Character.isValidCodePoint(codePoint)) {
                    numeric.appendReplacement(out, Matcher.quoteReplacement(new String(Character.toChars(codePoint))));
                    continue;
                }
            } catch (IllegalArgumentException ignored) {
                // 无效实体保持原文。
            }
            numeric.appendReplacement(out, Matcher.quoteReplacement(numeric.group(0)));
        }
        numeric.appendTail(out);
        return out.toString();
    }

    private static String normalizePlainText(String raw) {
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        var result = new StringBuilder();
        for (String line : lines) {
            String normalized = line.replaceAll("[ \\t\\f\\x0B\\u00A0]+", " ").strip();
            if (normalized.isEmpty()) continue;
            if (!result.isEmpty()) result.append('\n');
            result.append(normalized);
        }
        return result.toString();
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while (total < maxBytes && (read = in.read(buffer, 0, Math.min(buffer.length, maxBytes - total))) != -1) {
            out.write(buffer, 0, read);
            total += read;
        }
        return out.toByteArray();
    }

    private static Charset detectCharset(String contentType) {
        Matcher m = CHARSET_PATTERN.matcher(contentType);
        if (m.find()) {
            try {
                return Charset.forName(m.group(1));
            } catch (Exception ignored) {
                // 回退 UTF-8。
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static String mapJobType(String jobType) {
        if (jobType == null || jobType.isBlank()) return null;
        return switch (jobType.strip()) {
            case "programming", "1" -> null;
            case "non_programming", "2" -> "2";
            case "all" -> "all";
            default -> throw ApiException.bad("不支持的编程导航岗位分类");
        };
    }

    private static List<String> stringList(JsonNode node) {
        if (!node.isArray()) return List.of();
        var list = new ArrayList<String>();
        for (JsonNode child : node) {
            if (child.isTextual()) {
                String value = child.asText().strip();
                if (!value.isEmpty()) list.add(value);
            }
        }
        return List.copyOf(list);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) return "";
        String raw = value.asText("").strip();
        return "$undefined".equals(raw) ? "" : raw;
    }

    private static String optionalText(JsonNode node, String field) {
        String value = text(node, field);
        return value.isEmpty() ? null : value;
    }

    private static Integer optionalInt(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNumber()) return value.asInt();
        if (value.isTextual()) {
            String raw = value.asText().strip();
            if (raw.matches("-?[0-9]+")) {
                try {
                    return Integer.parseInt(raw);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static Long optionalLong(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNumber()) return value.asLong();
        if (value.isTextual()) {
            String raw = value.asText().strip();
            if (raw.matches("-?[0-9]+")) {
                try {
                    return Long.parseLong(raw);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String stripTrailingSlash(String url) {
        String trimmed = url.strip();
        while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        return trimmed;
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // 忽略关闭异常。
        }
    }
}
