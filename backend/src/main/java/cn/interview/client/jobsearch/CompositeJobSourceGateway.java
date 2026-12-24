package cn.interview.client.jobsearch;

import cn.interview.service.jobsearch.JobCityCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

/** 按来源分派给浏览器 CDP 网关或编程导航公开接口网关；不加 @Primary 以兼容测试替身。 */
@Component
public final class CompositeJobSourceGateway implements JobSourceGateway {
    private final CdpJobSourceGateway cdp;
    private final CodefatherJobSourceGateway codefather;

    public CompositeJobSourceGateway(
            ObjectMapper json,
            JobCityCatalog cities,
            CodefatherRecruitmentClient codefatherClient) {
        this.cdp = new CdpJobSourceGateway(json, cities);
        this.codefather = new CodefatherJobSourceGateway(codefatherClient, cities);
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
        return cdp.open(source, keyword, cityId);
    }

    @PreDestroy
    public void close() {
        cdp.close();
    }
}
