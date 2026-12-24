package cn.interview.client.jobsearch;

import cn.interview.client.jobsearch.CodefatherRecruitmentClient.RecruitmentItem;
import cn.interview.client.jobsearch.CodefatherRecruitmentClient.RecruitmentPage;
import cn.interview.entity.jobsearch.JobRecord;
import cn.interview.entity.jobsearch.JobType;
import cn.interview.exception.ApiException;
import cn.interview.service.jobsearch.JobCityCatalog;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 将编程导航的“公司公告级”招聘数据适配为 JobSourceGateway 的单岗游标。 */
public final class CodefatherJobSourceGateway implements JobSourceGateway {
    static final String SOURCE = "CODEFATHER";
    private static final int PAGE_SIZE = 50;
    private static final int TARGET_BATCH_SIZE = 20;
    private static final int MAX_SCAN_PAGES_PER_BATCH = 6;
    private static final int MAX_POSITIONS_PER_COMPANY = 5;
    private static final int MAX_RESULTS_PER_SOURCE = 100;
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final CodefatherRecruitmentClient client;
    private final JobCityCatalog cities;

    public CodefatherJobSourceGateway(CodefatherRecruitmentClient client, JobCityCatalog cities) {
        this.client = client;
        this.cities = cities;
    }

    @Override
    public Cursor open(String source, String keyword, String cityId) {
        return open(source, keyword, cityId, null);
    }

    @Override
    public Cursor open(String source, String keyword, String cityId, String recruitType) {
        if (!SOURCE.equals(source)) throw ApiException.bad("不支持的招聘来源");
        String cityFilter = cities.sourceCode(cityId, source);
        Integer upstreamRecruitType = mapRecruitType(recruitType);
        return new CodefatherCursor(keyword, cityFilter, upstreamRecruitType);
    }

    static Integer mapRecruitType(String recruitType) {
        if (recruitType == null || recruitType.isBlank()) return null;
        return switch (recruitType.strip()) {
            case "CAMPUS" -> 1;
            case "FULL_TIME" -> 2;
            case "INTERNSHIP" -> 3;
            default -> throw ApiException.bad("不支持的招聘类型");
        };
    }

    private final class CodefatherCursor implements Cursor {
        private final String cityFilter;
        private final Integer upstreamRecruitType;
        private final List<String> tokens;
        private final boolean matchAll;
        private final LinkedHashSet<String> seen = new LinkedHashSet<>();
        private final Map<String, RecruitmentItem> itemSnapshots = new ConcurrentHashMap<>();
        private int upstreamPage = 1;
        private boolean upstreamExhausted;
        private volatile boolean closed;

        CodefatherCursor(String keyword, String cityFilter, Integer upstreamRecruitType) {
            this.cityFilter = cityFilter == null ? "" : cityFilter.strip();
            this.upstreamRecruitType = upstreamRecruitType;
            String cleaned = keyword == null ? "" : keyword.strip();
            if (cleaned.isEmpty() || "*".equals(cleaned) || "全部".equals(cleaned)) {
                this.tokens = List.of();
                this.matchAll = true;
            } else {
                this.tokens = List.of(cleaned.toLowerCase(Locale.ROOT).split("\\s+"));
                this.matchAll = false;
            }
        }

        @Override
        public synchronized Batch next() {
            ensureOpen();
            var fresh = new ArrayList<JobRecord>();
            int scanned = 0;
            while (!upstreamExhausted
                    && scanned < MAX_SCAN_PAGES_PER_BATCH
                    && fresh.size() < TARGET_BATCH_SIZE
                    && seen.size() < MAX_RESULTS_PER_SOURCE) {
                ensureOpen();
                RecruitmentPage page = client.fetchPage(
                        upstreamPage, PAGE_SIZE, upstreamRecruitType, "all", cityFilter.isEmpty() ? null : cityFilter);
                scanned++;
                if (page.items().isEmpty()) {
                    upstreamExhausted = true;
                    break;
                }
                for (RecruitmentItem item : page.items()) {
                    for (JobRecord job : expandItem(item)) {
                        if (seen.size() >= MAX_RESULTS_PER_SOURCE) break;
                        if (seen.add(job.key())) {
                            itemSnapshots.put(job.key(), item);
                            fresh.add(job);
                        }
                    }
                    if (seen.size() >= MAX_RESULTS_PER_SOURCE) break;
                }
                int loadedThrough = upstreamPage * page.pageSize();
                if (loadedThrough >= page.total()) {
                    upstreamExhausted = true;
                } else {
                    upstreamPage++;
                }
            }
            return new Batch(List.copyOf(fresh), !upstreamExhausted && seen.size() < MAX_RESULTS_PER_SOURCE);
        }

        @Override
        public synchronized JobRecord detail(JobRecord job) {
            ensureOpen();
            RecruitmentItem item = itemSnapshots.get(job.key());
            Optional<String> fetchedText = client.fetchApplyPageText(job.url());
            String description = buildDetailText(job, item, fetchedText);
            return job.withDescription(description, Instant.now().toString());
        }

        @Override
        public void close() {
            closed = true;
            itemSnapshots.clear();
        }

        private void ensureOpen() {
            if (closed || Thread.currentThread().isInterrupted()) {
                throw new ApiException(504, "SOURCE_TIMEOUT", "招聘来源读取已取消");
            }
        }

        private record IndexedPosition(int index, String name, int directHits) {}

        private List<JobRecord> expandItem(RecruitmentItem item) {
            String company = safe(item.companyName());
            String companyMeta = String.join(" ",
                    company,
                    safe(item.industry()),
                    safe(item.batch()),
                    String.join(" ", item.locations()));
            String companyMetaLower = companyMeta.toLowerCase(Locale.ROOT);
            String companyNameLower = company.toLowerCase(Locale.ROOT);

            // 对公司下岗位去重并保留原始索引，确保跨页或重试时 sourceId 稳定不变。
            var uniquePositions = new LinkedHashMap<String, Integer>();
            for (int i = 0; i < item.positions().size(); i++) {
                String pos = safe(item.positions().get(i));
                if (!pos.isEmpty()) uniquePositions.putIfAbsent(pos, i);
            }

            if (uniquePositions.isEmpty()) {
                if (!matchAll && !containsAll(companyMetaLower, tokens)) return List.of();
                String title = (hasText(item.batch()) ? item.batch().strip() + " " : "") + "招聘岗位";
                return List.of(toRecord(item, item.id(), title));
            }

            var matched = new ArrayList<IndexedPosition>();
            for (var entry : uniquePositions.entrySet()) {
                String posName = entry.getKey();
                String posLower = posName.toLowerCase(Locale.ROOT);
                String combined = posLower + " " + companyMetaLower;
                if (matchAll || containsAll(combined, tokens)) {
                    int directHits = 0;
                    for (String token : tokens) {
                        if (posLower.contains(token)) directHits++;
                    }
                    matched.add(new IndexedPosition(entry.getValue(), posName, directHits));
                }
            }

            if (matched.isEmpty()) {
                if (!containsAll(companyNameLower, tokens)) return List.of();
                for (var entry : uniquePositions.entrySet()) {
                    matched.add(new IndexedPosition(entry.getValue(), entry.getKey(), 0));
                }
            } else {
                matched.sort(Comparator.comparingInt(IndexedPosition::directHits).reversed()
                        .thenComparingInt(IndexedPosition::index));
            }

            var records = new ArrayList<JobRecord>();
            int limit = Math.min(matched.size(), MAX_POSITIONS_PER_COMPANY);
            for (int i = 0; i < limit; i++) {
                IndexedPosition chosen = matched.get(i);
                records.add(toRecord(item, item.id() + "-" + chosen.index(), chosen.name()));
            }
            return records;
        }

        private JobRecord toRecord(RecruitmentItem item, String sourceId, String title) {
            var distinctLocations = new ArrayList<>(new LinkedHashSet<>(item.locations()));
            String city = resolveCity(distinctLocations, cityFilter);
            String location = formatLocation(distinctLocations);
            String url = cleanHttpUrl(item.applyUrl());
            String experienceText = formatRecruitExperience(item.recruitType(), item.batch());
            String publishedAt = item.createTimeMs() != null ? Instant.ofEpochMilli(item.createTimeMs()).toString() : null;
            JobType jobType = inferJobType(title, item.recruitType(), item.batch());

            return new JobRecord(
                    SOURCE + ":" + sourceId,
                    SOURCE,
                    sourceId,
                    title,
                    safe(item.companyName()),
                    city,
                    location,
                    url,
                    "",
                    null,
                    null,
                    null,
                    experienceText,
                    null,
                    null,
                    Instant.now().toString(),
                    null,
                    publishedAt,
                    jobType);
        }
    }

    private static String buildDetailText(JobRecord job, RecruitmentItem item, Optional<String> fetchedText) {
        var sb = new StringBuilder();
        sb.append("【编程导航招聘公告摘要】\n");
        sb.append("公司：").append(job.company().isBlank() ? "未知" : job.company()).append('\n');
        sb.append("目标岗位：").append(job.title()).append('\n');
        if (item != null && hasText(item.industry())) {
            sb.append("行业：").append(item.industry()).append('\n');
        }
        String recruitLabel = item != null ? formatRecruitExperience(item.recruitType(), item.batch()) : job.experienceText();
        if (hasText(recruitLabel)) {
            sb.append("招聘类型/批次：").append(recruitLabel).append('\n');
        }
        if (hasText(job.location())) {
            sb.append("工作地点：").append(job.location()).append('\n');
        }
        if (item != null && item.positions().size() > 1) {
            var others = item.positions().stream()
                    .filter(p -> !p.equals(job.title()))
                    .distinct()
                    .limit(12)
                    .toList();
            if (!others.isEmpty()) {
                sb.append("该公司同期在招：").append(String.join("、", others));
                if (item.positions().size() - 1 > others.size()) {
                    sb.append(" 等 ").append(item.positions().size() - 1).append(" 个岗位");
                }
                sb.append('\n');
            }
        }
        if (item != null && item.createTimeMs() != null) {
            sb.append("发布时间：").append(formatTime(item.createTimeMs())).append('\n');
        }
        if (item != null && item.updateTimeMs() != null && !item.updateTimeMs().equals(item.createTimeMs())) {
            sb.append("更新时间：").append(formatTime(item.updateTimeMs())).append('\n');
        }
        if (item != null && item.deadlineMs() != null) {
            sb.append("截止时间：").append(formatTime(item.deadlineMs())).append('\n');
        }
        sb.append("投递链接：").append(hasText(job.url()) ? job.url() : "未提供").append('\n');

        if (fetchedText.isPresent()) {
            sb.append("\n【投递页抓取正文】\n").append(fetchedText.get());
        } else {
            sb.append("\n【说明】编程导航原接口仅提供招聘公告汇总与投递入口，未能直接提取该投递页的完整岗位 JD 正文。")
                    .append("请点击上方“查看原岗位（新标签打开）”查看详情或投递；点击“保存 JD”时可在此摘要基础上补充或粘贴完整岗位要求。");
        }
        return sb.toString();
    }

    private static String resolveCity(List<String> locations, String cityFilter) {
        if (!cityFilter.isEmpty()) {
            for (String loc : locations) {
                if (loc.equals(cityFilter) || loc.contains(cityFilter)) return cityFilter;
            }
        }
        return locations.isEmpty() ? "" : locations.getFirst();
    }

    private static String formatLocation(List<String> locations) {
        if (locations.isEmpty()) return "";
        if (locations.size() <= 4) return String.join("·", locations);
        return String.join("·", locations.subList(0, 4)) + " 等" + locations.size() + "地";
    }

    private static String formatRecruitExperience(Integer recruitType, String batch) {
        String typeLabel = recruitType == null ? null : switch (recruitType) {
            case 1 -> "校招";
            case 2 -> "社招";
            case 3 -> "实习";
            default -> null;
        };
        String cleanedBatch = hasText(batch) ? batch.strip() : null;
        if (typeLabel != null && cleanedBatch != null) {
            return cleanedBatch.contains(typeLabel) ? cleanedBatch : typeLabel + "·" + cleanedBatch;
        }
        return cleanedBatch != null ? cleanedBatch : typeLabel;
    }

    private static JobType inferJobType(String title, Integer recruitType, String batch) {
        if (Integer.valueOf(3).equals(recruitType)) {
            return JobTypeClassifier.classify(title, "实习", batch);
        }
        JobType inferred = JobTypeClassifier.classify(title, "", batch);
        if (Integer.valueOf(1).equals(recruitType)) {
            if (inferred == JobType.DAILY_INTERNSHIP || inferred == JobType.SUMMER_INTERNSHIP) {
                return inferred;
            }
            return JobType.CAMPUS;
        }
        if (inferred == JobType.UNKNOWN && Integer.valueOf(2).equals(recruitType)) {
            return JobType.FULL_TIME;
        }
        return inferred;
    }

    private static String cleanHttpUrl(String raw) {
        URI uri = CodefatherRecruitmentClient.validateApplyUri(raw);
        return uri == null ? "" : uri.toString();
    }

    private static boolean containsAll(String haystack, List<String> tokens) {
        for (String token : tokens) {
            if (!haystack.contains(token)) return false;
        }
        return true;
    }

    private static String formatTime(long epochMs) {
        return Instant.ofEpochMilli(epochMs).atZone(SHANGHAI).format(TIME_FMT);
    }

    private static String safe(String value) {
        return value == null ? "" : value.strip();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
