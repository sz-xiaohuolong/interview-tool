package cn.interview.client.jobsearch;

import cn.interview.entity.jobsearch.JobRecord;
import cn.interview.exception.ApiException;
import cn.interview.service.jobsearch.JobCityCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 按来源分派给浏览器 CDP 网关或编程导航公开接口网关；不加 @Primary 以兼容测试替身。 */
@Component
public final class CompositeJobSourceGateway implements JobSourceGateway {
    private static final int MAX_RESULTS_PER_SOURCE = 100;

    private final JobSourceGateway cdp;
    private final JobSourceGateway codefather;
    private final Runnable closeHook;

    @Autowired
    public CompositeJobSourceGateway(
            ObjectMapper json,
            JobCityCatalog cities,
            CodefatherRecruitmentClient codefatherClient) {
        var cdpGateway = new CdpJobSourceGateway(json, cities);
        this.cdp = cdpGateway;
        this.codefather = new CodefatherJobSourceGateway(codefatherClient, cities);
        this.closeHook = cdpGateway::close;
    }

    CompositeJobSourceGateway(JobSourceGateway cdp, JobSourceGateway codefather) {
        this.cdp = cdp;
        this.codefather = codefather;
        this.closeHook = () -> {};
    }

    @Override
    public Cursor open(String source, String keyword, String cityId) {
        return open(source, keyword, cityId, null);
    }

    @Override
    public Cursor open(String source, String keyword, String cityId, String recruitType) {
        if (CodefatherJobSourceGateway.SOURCE.equals(source)) {
            return codefather.open(source, keyword, cityId, recruitType);
        }
        List<String> terms = SearchKeywords.parseForSearchEngine(keyword);
        if (terms.size() <= 1) {
            return cdp.open(source, terms.isEmpty() ? keyword : terms.getFirst(), cityId);
        }
        return new MultiKeywordCursor(cdp, source, terms, cityId);
    }

    @PreDestroy
    public void close() {
        closeHook.run();
    }

    /** 面向原生搜索引擎的多关键词聚合游标：按词轮转拉取、去重交错并精确路由详情请求。 */
    private static final class MultiKeywordCursor implements Cursor {
        private final JobSourceGateway gateway;
        private final String source;
        private final List<String> terms;
        private final String cityId;
        private final List<Slot> slots = new ArrayList<>();
        private final LinkedHashSet<String> seen = new LinkedHashSet<>();
        private final Map<String, Cursor> ownerByKey = new ConcurrentHashMap<>();
        private boolean initialized;
        private volatile boolean closed;

        private static final class Slot {
            final String term;
            Cursor cursor;
            boolean exhausted;

            Slot(String term) {
                this.term = term;
            }
        }

        MultiKeywordCursor(JobSourceGateway gateway, String source, List<String> terms, String cityId) {
            this.gateway = gateway;
            this.source = source;
            this.terms = terms;
            this.cityId = cityId;
            for (String term : terms) slots.add(new Slot(term));
        }

        private record SlotBatch(Cursor cursor, ArrayDeque<JobRecord> queue) {}

        @Override
        public synchronized Batch next() {
            ensureOpen();
            initialized = true;
            var queues = new ArrayList<SlotBatch>(slots.size());
            int successes = 0;
            RuntimeException lastError = null;

            for (Slot slot : slots) {
                if (slot.exhausted) continue;
                ensureOpen();
                try {
                    if (slot.cursor == null) {
                        slot.cursor = gateway.open(source, slot.term, cityId);
                    }
                    Batch batch = slot.cursor.next();
                    slot.exhausted = !batch.hasMore();
                    queues.add(new SlotBatch(slot.cursor, new ArrayDeque<>(batch.jobs())));
                    successes++;
                } catch (RuntimeException e) {
                    if (closed || Thread.currentThread().isInterrupted()) {
                        throw new ApiException(504, "SOURCE_TIMEOUT", "招聘来源读取已取消");
                    }
                    slot.exhausted = true;
                    lastError = e;
                }
            }

            if (successes == 0 && lastError != null) throw lastError;

            var merged = new ArrayList<JobRecord>();
            boolean progressed;
            do {
                progressed = false;
                for (SlotBatch sb : queues) {
                    if (seen.size() >= MAX_RESULTS_PER_SOURCE) break;
                    while (!sb.queue().isEmpty()) {
                        JobRecord job = sb.queue().removeFirst();
                        progressed = true;
                        if (job != null && seen.add(job.key())) {
                            ownerByKey.putIfAbsent(job.key(), sb.cursor());
                            merged.add(job);
                            break;
                        }
                    }
                }
            } while (progressed && seen.size() < MAX_RESULTS_PER_SOURCE);

            boolean hasMore = seen.size() < MAX_RESULTS_PER_SOURCE && slots.stream().anyMatch(s -> !s.exhausted);
            return new Batch(List.copyOf(merged), hasMore);
        }

        @Override
        public synchronized JobRecord detail(JobRecord job) {
            ensureOpen();
            Cursor owner = ownerByKey.get(job.key());
            if (owner == null) {
                for (Slot slot : slots) {
                    if (slot.cursor != null) {
                        owner = slot.cursor;
                        break;
                    }
                }
            }
            if (owner == null) throw new ApiException(503, "ACCESS_UNAVAILABLE", "来源连接不可用，请重试该来源");
            return owner.detail(job);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            ownerByKey.clear();
            if (!initialized) return;
            for (Slot slot : slots) {
                if (slot.cursor != null) {
                    try {
                        slot.cursor.close();
                    } catch (RuntimeException ignored) {
                        // 忽略关闭异常。
                    } finally {
                        slot.cursor = null;
                    }
                }
            }
        }

        private void ensureOpen() {
            if (closed || Thread.currentThread().isInterrupted()) {
                throw new ApiException(504, "SOURCE_TIMEOUT", "招聘来源读取已取消");
            }
        }
    }
}
