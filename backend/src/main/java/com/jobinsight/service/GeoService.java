package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.GeoCache;
import com.jobinsight.entity.Job;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.GeoCacheMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.service.etl.JobCleanUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class GeoService {

    private final GeoCacheMapper geoCacheMapper;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final ObjectMapper objectMapper;

    @Value("${jobinsight.geo.amap-web-key:}")
    private String amapWebKey;

    private final RestClient restClient = buildRestClient();
    private long lastCallMs = 0L;

    private static RestClient buildRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(3500);
        return RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 检测访问者出口 IP、地理位置与运营商信息，用于优先推送附近在招岗位。
     * 本地回环/内网地址会自动查询公网出口 IP 归属地。
     */
    public Map<String, Object> detectClientIpInfo(HttpServletRequest request) {
        String ip = extractClientIp(request);
        boolean isPrivate = isPrivateOrLoopback(ip);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ip", ip);
        info.put("isPrivate", isPrivate);
        info.put("country", "中国");
        info.put("province", "");
        info.put("city", "");
        info.put("isp", "");
        info.put("org", "");
        info.put("asn", "");
        info.put("lng", null);
        info.put("lat", null);
        info.put("source", "fallback");

        // 1. 尝试 ip-api.com (中文归属地 + ISP + 经纬度 + ASN)
        try {
            String queryUrl = isPrivate
                    ? "http://ip-api.com/json/?lang=zh-CN&fields=status,country,regionName,city,lat,lon,isp,org,as,query"
                    : "http://ip-api.com/json/" + URLEncoder.encode(ip, StandardCharsets.UTF_8)
                    + "?lang=zh-CN&fields=status,country,regionName,city,lat,lon,isp,org,as,query";
            String body = restClient.get().uri(queryUrl).retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if ("success".equals(root.path("status").asText())) {
                info.put("ip", root.path("query").asText(ip));
                info.put("country", root.path("country").asText("中国"));
                info.put("province", JobCleanUtil.normalizeProvince(root.path("regionName").asText("")));
                info.put("city", root.path("city").asText("").replaceAll("市$", ""));
                info.put("isp", root.path("isp").asText(""));
                info.put("org", root.path("org").asText(""));
                info.put("asn", root.path("as").asText(""));
                info.put("lat", root.path("lat").isNumber() ? root.path("lat").asDouble() : null);
                info.put("lng", root.path("lon").isNumber() ? root.path("lon").asDouble() : null);
                info.put("source", "ip-api");
                return info;
            }
        } catch (Exception ex) {
            log.debug("ip-api lookup failed: {}", ex.getMessage());
        }

        // 2. 备用：ipwho.is
        try {
            String queryUrl = isPrivate
                    ? "https://ipwho.is/"
                    : "https://ipwho.is/" + URLEncoder.encode(ip, StandardCharsets.UTF_8);
            String body = restClient.get().uri(queryUrl).retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("success").asBoolean(false)) {
                info.put("ip", root.path("ip").asText(ip));
                info.put("country", root.path("country").asText("中国"));
                info.put("province", JobCleanUtil.normalizeProvince(root.path("region").asText("")));
                info.put("city", root.path("city").asText("").replaceAll("市$", ""));
                JsonNode conn = root.path("connection");
                info.put("isp", conn.path("isp").asText(""));
                info.put("org", conn.path("org").asText(""));
                info.put("asn", conn.has("asn") ? "AS" + conn.path("asn").asText() : "");
                info.put("lat", root.path("latitude").isNumber() ? root.path("latitude").asDouble() : null);
                info.put("lng", root.path("longitude").isNumber() ? root.path("longitude").asDouble() : null);
                info.put("source", "ipwho.is");
                return info;
            }
        } catch (Exception ex) {
            log.debug("ipwho.is lookup failed: {}", ex.getMessage());
        }

        return info;
    }

    private String extractClientIp(HttpServletRequest req) {
        if (req == null) return "127.0.0.1";
        String xff = req.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(xff)) {
            return xff.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return StringUtils.hasText(req.getRemoteAddr()) ? req.getRemoteAddr() : "127.0.0.1";
    }

    private boolean isPrivateOrLoopback(String ip) {
        if (!StringUtils.hasText(ip)) return true;
        return ip.equals("127.0.0.1") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1")
                || ip.startsWith("10.") || ip.startsWith("192.168.") || ip.startsWith("172.16.")
                || ip.startsWith("172.17.") || ip.startsWith("172.18.") || ip.startsWith("172.19.")
                || ip.startsWith("172.2") || ip.startsWith("172.30.") || ip.startsWith("172.31.");
    }

    public Map<String, Object> getMapDistribution(String province, String city, String category,
                                                  String companyType, String recruitBatch, String keyword) {
        LambdaQueryWrapper<Job> wrapper = new LambdaQueryWrapper<Job>()
                .eq(Job::getAuditStatus, "APPROVED")
                .eq(Job::getStatus, "ACTIVE")
                .and(w -> w.isNull(Job::getDeadlineDate).or().ge(Job::getDeadlineDate, java.time.LocalDate.now()));

        String normProvFilter = JobCleanUtil.normalizeProvince(province);
        if (StringUtils.hasText(normProvFilter)) {
            wrapper.eq(Job::getProvince, normProvFilter);
        } else if (StringUtils.hasText(province)) {
            wrapper.eq(Job::getProvince, province.trim());
        }
        if (StringUtils.hasText(city)) {
            wrapper.eq(Job::getCity, city.trim());
        }
        if (StringUtils.hasText(category)) {
            wrapper.eq(Job::getCategory, category.trim());
        }
        if (StringUtils.hasText(recruitBatch)) {
            wrapper.like(Job::getRecruitBatch, recruitBatch.trim());
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(Job::getTitle, kw).or().like(Job::getCity, kw).or().like(Job::getJdClean, kw));
        }
        wrapper.orderByDesc(Job::getPublishDate).orderByDesc(Job::getId);
        List<Job> jobs = jobMapper.selectList(wrapper);

        // 批量加载企业信息，避免 N+1 查询
        Set<Long> companyIds = new HashSet<>();
        for (Job j : jobs) {
            if (j.getCompanyId() != null) companyIds.add(j.getCompanyId());
        }
        Map<Long, Company> companyMap = new HashMap<>();
        if (!companyIds.isEmpty()) {
            for (Company c : companyMapper.selectBatchIds(companyIds)) {
                companyMap.put(c.getId(), c);
            }
        }

        // 与全站口径对齐：过滤关联企业已被逻辑删除的岗位
        jobs = jobs.stream().filter(j -> companyMap.containsKey(j.getCompanyId())).toList();

        // 若按企业性质过滤
        if (StringUtils.hasText(companyType)) {
            String ct = companyType.trim();
            jobs = jobs.stream().filter(j -> {
                Company c = companyMap.get(j.getCompanyId());
                if (c == null || !StringUtils.hasText(c.getCompanyType())) return false;
                return c.getCompanyType().contains(ct);
            }).toList();
        }

        // 按省份聚合
        Map<String, ProvinceAgg> provAggMap = new LinkedHashMap<>();
        // 按城市聚合
        Map<String, CityAgg> cityAggMap = new LinkedHashMap<>();
        Map<String, Long> cityCounts = new LinkedHashMap<>();
        Map<String, Long> provinceCounts = new LinkedHashMap<>();
        List<Map<String, Object>> points = new ArrayList<>();
        int maxPoints = (StringUtils.hasText(province) || StringUtils.hasText(city)) ? 500 : 120;

        for (Job job : jobs) {
            Company c = companyMap.get(job.getCompanyId());
            String compName = c != null ? c.getName() : "";
            String compType = c != null && StringUtils.hasText(c.getCompanyType()) ? c.getCompanyType() : "其他";

            String prov = JobCleanUtil.normalizeProvince(job.getProvince());
            String ct = StringUtils.hasText(job.getCity()) ? job.getCity().trim() : "全国";
            if (!StringUtils.hasText(prov) && !"全国".equals(ct)) {
                JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation(ct);
                prov = loc.province();
            }

            if (StringUtils.hasText(ct)) {
                cityCounts.merge(ct, 1L, Long::sum);
            }

            if (StringUtils.hasText(prov)) {
                provinceCounts.merge(prov, 1L, Long::sum);
                ProvinceAgg pa = provAggMap.computeIfAbsent(prov, ProvinceAgg::new);
                pa.jobCount++;
                if (job.getCompanyId() != null) pa.companyIds.add(job.getCompanyId());
                if (StringUtils.hasText(ct)) pa.cityCounts.merge(ct, 1L, Long::sum);
                pa.typeBreakdown.merge(normalizeTypeBucket(compType), 1L, Long::sum);
                if ("PARSED".equals(job.getSalaryParseStatus()) && job.getSalaryMin() != null && job.getSalaryMax() != null) {
                    pa.salarySum += (job.getSalaryMin() + job.getSalaryMax()) / 2.0;
                    pa.salaryCount++;
                }
            }

            // 城市聚合（带经纬度）
            BigDecimal lng = job.getLng();
            BigDecimal lat = job.getLat();
            if (lng == null || lat == null) {
                BigDecimal[] coords = JobCleanUtil.resolveCityCoords(ct, prov, null);
                if (coords != null) {
                    lng = coords[0];
                    lat = coords[1];
                }
            }
            if (StringUtils.hasText(ct) && !"全国".equals(ct) && lng != null && lat != null) {
                String cityKey = (prov == null ? "" : prov) + "::" + ct;
                final String finalProv = prov;
                final BigDecimal finalLng = lng;
                final BigDecimal finalLat = lat;
                CityAgg ca = cityAggMap.computeIfAbsent(cityKey, k -> new CityAgg(finalProv, ct, finalLng, finalLat));
                ca.jobCount++;
                if (job.getCompanyId() != null) ca.companyIds.add(job.getCompanyId());
                if ("PARSED".equals(job.getSalaryParseStatus()) && job.getSalaryMin() != null && job.getSalaryMax() != null) {
                    ca.salarySum += (job.getSalaryMin() + job.getSalaryMax()) / 2.0;
                    ca.salaryCount++;
                }
            }

            if (points.size() < maxPoints && lng != null && lat != null) {
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("id", job.getId());
                pt.put("title", job.getTitle());
                pt.put("province", prov);
                pt.put("city", ct);
                pt.put("salaryRaw", job.getSalaryRaw());
                pt.put("recruitBatch", job.getRecruitBatch());
                pt.put("deadlineRaw", job.getDeadlineRaw());
                pt.put("companyType", compType);
                pt.put("applyUrl", job.getApplyUrl());
                pt.put("lng", lng);
                pt.put("lat", lat);
                pt.put("companyName", compName);
                points.add(pt);
            }
        }

        // 构造 provinceStats（按岗位数降序）
        List<Map<String, Object>> provinceStats = provAggMap.values().stream()
                .sorted(Comparator.comparingLong((ProvinceAgg a) -> a.jobCount).reversed())
                .map(pa -> {
                    JobCleanUtil.ProvinceMeta meta = JobCleanUtil.getProvinceMeta(pa.province);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("province", pa.province);
                    m.put("shortName", meta != null ? meta.shortName() : pa.province);
                    m.put("adcode", meta != null ? meta.adcode() : "");
                    m.put("lng", meta != null ? meta.lng() : null);
                    m.put("lat", meta != null ? meta.lat() : null);
                    m.put("jobCount", pa.jobCount);
                    m.put("companyCount", pa.companyIds.size());
                    m.put("avgSalary", pa.salaryCount > 0 ? Math.round(pa.salarySum / pa.salaryCount) : null);
                    List<Map<String, Object>> topCities = pa.cityCounts.entrySet().stream()
                            .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                            .limit(5)
                            .map(e -> Map.<String, Object>of("city", e.getKey(), "count", e.getValue()))
                            .toList();
                    m.put("topCities", topCities);
                    m.put("typeBreakdown", pa.typeBreakdown);
                    return m;
                }).toList();

        // 构造 cityStats（按岗位数降序）
        List<Map<String, Object>> cityStats = cityAggMap.values().stream()
                .sorted(Comparator.comparingLong((CityAgg a) -> a.jobCount).reversed())
                .map(ca -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("province", ca.province);
                    m.put("city", ca.city);
                    m.put("lng", ca.lng);
                    m.put("lat", ca.lat);
                    m.put("jobCount", ca.jobCount);
                    m.put("companyCount", ca.companyIds.size());
                    m.put("avgSalary", ca.salaryCount > 0 ? Math.round(ca.salarySum / ca.salaryCount) : null);
                    return m;
                }).toList();

        // 排序 cityCounts / provinceCounts
        Map<String, Long> sortedCityCounts = new LinkedHashMap<>();
        cityCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> sortedCityCounts.put(e.getKey(), e.getValue()));

        Map<String, Long> sortedProvinceCounts = new LinkedHashMap<>();
        provinceCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> sortedProvinceCounts.put(e.getKey(), e.getValue()));

        Map<String, Object> result = new LinkedHashMap<>();
        long mappedJobsCount = provAggMap.values().stream().mapToLong(pa -> pa.jobCount).sum();
        Set<Long> activeCompanySet = new HashSet<>();
        for (Job job : jobs) {
            if (job.getCompanyId() != null) activeCompanySet.add(job.getCompanyId());
        }
        result.put("amapConfigured", StringUtils.hasText(amapWebKey));
        result.put("totalMatchedJobs", jobs.size());
        result.put("mappedJobsCount", mappedJobsCount);
        result.put("unmappedJobsCount", Math.max(0L, jobs.size() - mappedJobsCount));
        result.put("activeCompanyCount", activeCompanySet.size());
        result.put("validGeoCount", points.size());
        result.put("provinceStats", provinceStats);
        result.put("cityStats", cityStats);
        result.put("points", points);
        result.put("cityCounts", sortedCityCounts);
        result.put("provinceCounts", sortedProvinceCounts);
        return result;
    }

    private String normalizeTypeBucket(String compType) {
        if (compType.contains("国企") || compType.contains("央企") || compType.contains("银行")) return "央国企/银行";
        if (compType.contains("事业") || compType.contains("院") || compType.contains("校")) return "事业单位";
        if (compType.contains("外企") || compType.contains("合资")) return "外企/合资";
        return "民营企业";
    }

    private static class ProvinceAgg {
        final String province;
        long jobCount = 0;
        final Set<Long> companyIds = new HashSet<>();
        final Map<String, Long> cityCounts = new HashMap<>();
        final Map<String, Long> typeBreakdown = new LinkedHashMap<>();
        double salarySum = 0;
        long salaryCount = 0;

        ProvinceAgg(String province) {
            this.province = province;
        }
    }

    private static class CityAgg {
        final String province;
        final String city;
        final BigDecimal lng;
        final BigDecimal lat;
        long jobCount = 0;
        final Set<Long> companyIds = new HashSet<>();
        double salarySum = 0;
        long salaryCount = 0;

        CityAgg(String province, String city, BigDecimal lng, BigDecimal lat) {
            this.province = province;
            this.city = city;
            this.lng = lng;
            this.lat = lat;
        }
    }

    public int completePendingGeocoding(int limit) {
        List<Job> pending = jobMapper.selectList(new LambdaQueryWrapper<Job>()
                .eq(Job::getGeoStatus, "PENDING")
                .last("LIMIT " + Math.min(Math.max(limit, 1), 200)));
        int updated = 0;
        for (Job job : pending) {
            if (geocodeJob(job)) {
                updated++;
            }
        }
        return updated;
    }

    public boolean geocodeJob(Job job) {
        String addressKey = StringUtils.hasText(job.getRawLocation()) ? job.getRawLocation().trim() : job.getCity();
        if (!StringUtils.hasText(addressKey)) {
            return false;
        }
        GeoCache cached = geoCacheMapper.selectOne(new LambdaQueryWrapper<GeoCache>()
                .eq(GeoCache::getAddressKey, addressKey));
        if (cached != null && "SUCCESS".equals(cached.getStatus()) && cached.getLng() != null && cached.getLat() != null) {
            cached.setHitCount((cached.getHitCount() == null ? 0 : cached.getHitCount()) + 1);
            geoCacheMapper.updateById(cached);
            job.setLng(cached.getLng());
            job.setLat(cached.getLat());
            if (!StringUtils.hasText(job.getProvince()) && StringUtils.hasText(cached.getProvince())) {
                job.setProvince(JobCleanUtil.normalizeProvince(cached.getProvince()));
            }
            job.setGeoStatus("SUCCESS");
            jobMapper.updateById(job);
            return true;
        }
        if (StringUtils.hasText(amapWebKey) && callAmapAndCache(job, addressKey)) {
            return true;
        }
        // 无高德 Key 或超限时回退内置全国城市坐标字典
        BigDecimal[] coords = JobCleanUtil.resolveCityCoords(job.getCity(), job.getProvince(), String.valueOf(job.getId()));
        if (coords != null) {
            job.setLng(coords[0]);
            job.setLat(coords[1]);
            job.setGeoStatus("SUCCESS");
            jobMapper.updateById(job);
            return true;
        }
        return false;
    }

    private synchronized boolean callAmapAndCache(Job job, String addressKey) {
        try {
            long now = System.currentTimeMillis();
            long elapsed = now - lastCallMs;
            if (elapsed < 550) {
                Thread.sleep(550 - elapsed);
            }
            lastCallMs = System.currentTimeMillis();

            String url = "https://restapi.amap.com/v3/geocode/geo?address="
                    + URLEncoder.encode(addressKey, StandardCharsets.UTF_8)
                    + "&key=" + URLEncoder.encode(amapWebKey, StandardCharsets.UTF_8);
            String body = restClient.get().uri(url).retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if ("1".equals(root.path("status").asText()) && root.path("geocodes").isArray() && !root.path("geocodes").isEmpty()) {
                JsonNode first = root.path("geocodes").get(0);
                String[] loc = first.path("location").asText("").split(",");
                if (loc.length == 2) {
                    BigDecimal lng = new BigDecimal(loc[0]);
                    BigDecimal lat = new BigDecimal(loc[1]);

                    GeoCache cache = new GeoCache();
                    cache.setAddressKey(addressKey);
                    cache.setProvince(first.path("province").asText(null));
                    cache.setCity(first.path("city").asText(job.getCity()));
                    cache.setDistrict(first.path("district").asText(null));
                    cache.setAdcode(first.path("adcode").asText(null));
                    cache.setLng(lng);
                    cache.setLat(lat);
                    cache.setProvider("AMAP");
                    cache.setHitCount(1);
                    cache.setStatus("SUCCESS");
                    geoCacheMapper.insert(cache);

                    job.setLng(lng);
                    job.setLat(lat);
                    if (!StringUtils.hasText(job.getProvince())) {
                        job.setProvince(JobCleanUtil.normalizeProvince(cache.getProvince()));
                    }
                    job.setGeoStatus("SUCCESS");
                    jobMapper.updateById(job);
                    return true;
                }
            }
        } catch (Exception ex) {
            log.warn("Amap geocode failed for [{}]: {}", addressKey, ex.getMessage());
        }
        return false;
    }
}
