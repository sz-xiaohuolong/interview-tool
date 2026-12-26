package cn.interview.client.jobsearch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 多关键词切分与去重工具；保留词内斜杠（如“人工智能/算法”）。 */
final class SearchKeywords {
    static final int MAX_CODEFATHER_KEYWORDS = 8;
    static final int MAX_CDP_KEYWORDS = 5;
    private static final Pattern SPLIT_PATTERN = Pattern.compile("[\\s,，、;；|]+");
    private static final Pattern EXPLICIT_MULTI_SEP = Pattern.compile("[,，、;；|]");

    private SearchKeywords() {}

    static List<String> parse(String raw) {
        if (raw == null) return List.of();
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || isWildcard(trimmed)) return List.of();

        var unique = new LinkedHashMap<String, String>();
        for (String part : SPLIT_PATTERN.split(trimmed)) {
            String cleaned = part.strip();
            if (cleaned.isEmpty() || isWildcard(cleaned)) continue;
            unique.putIfAbsent(cleaned.toLowerCase(Locale.ROOT), cleaned);
            if (unique.size() >= MAX_CODEFATHER_KEYWORDS) break;
        }
        return List.copyOf(unique.values());
    }

    /**
     * 面向 BOSS / 猎聘 / 智联等原生搜索引擎：
     * 含显式分隔符（逗号/顿号/分号/竖线）或至少 3 个空白分隔词时拆开聚合，
     * 保留如“Java 后端”“合成全国 Java”这类两词空格复合词原样直传。
     */
    static List<String> parseForSearchEngine(String raw) {
        if (raw == null) return List.of();
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) return List.of();
        List<String> parsed = parse(trimmed);
        if (EXPLICIT_MULTI_SEP.matcher(trimmed).find() || parsed.size() >= 3) {
            return parsed.size() > MAX_CDP_KEYWORDS ? parsed.subList(0, MAX_CDP_KEYWORDS) : parsed;
        }
        return List.of(trimmed);
    }

    private static boolean isWildcard(String token) {
        return "*".equals(token) || "全部".equals(token);
    }
}
