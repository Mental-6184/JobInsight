package com.jobinsight.service.etl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.dto.JobSaveDTO;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.security.SafeUrlValidator;
import com.jobinsight.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 招聘链接正文抓取与结构化信息抽取服务（支持微信公众号、事业单位公告、通用网页与 SPA 无头浏览器回退）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UrlContentExtractorService {

    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"'，。；！？）】]+");

    public JobSaveDTO parseUrlOrText(String url, String rawText) {
        String fetchedTitle = "";
        String fetchedBody = "";
        String fetchedPubDate = null;
        String parseStatus = "NONE";

        if (StringUtils.hasText(url)) {
            String trimmedUrl = url.trim();
            validateSafeHttpUrl(trimmedUrl);

            FetchOutcome outcome = fetchViaJsoup(trimmedUrl);
            fetchedTitle = outcome.title();
            fetchedBody = outcome.body();
            fetchedPubDate = outcome.publishDate();
            parseStatus = outcome.status();

            // 静态 HTML 正文过短（大概率是北森/Moka/飞书招聘等 SPA 页面）时，尝试调用 Python 无头采集器兜底
            if (!"SUCCESS".equals(parseStatus) || fetchedBody.length() < 80) {
                JobSaveDTO pyDraft = tryExtractViaPython(trimmedUrl);
                if (pyDraft != null && StringUtils.hasText(pyDraft.getJdClean())
                        && pyDraft.getJdClean().length() > fetchedBody.length()) {
                    if (StringUtils.hasText(rawText)) {
                        pyDraft.setJdClean(pyDraft.getJdClean() + "\n\n" + JobCleanUtil.cleanText(rawText));
                    }
                    return pyDraft;
                }
            }
        }

        String combinedText = "";
        if (StringUtils.hasText(fetchedBody) && StringUtils.hasText(rawText)) {
            combinedText = fetchedBody + "\n\n" + JobCleanUtil.cleanText(rawText);
        } else if (StringUtils.hasText(fetchedBody)) {
            combinedText = fetchedBody;
        } else if (StringUtils.hasText(rawText)) {
            combinedText = JobCleanUtil.cleanText(rawText);
            if ("NONE".equals(parseStatus)) {
                parseStatus = "SUCCESS";
            }
        }

        JobSaveDTO draft = extractStructuredFields(combinedText, fetchedTitle, url);
        if (StringUtils.hasText(fetchedPubDate) && !StringUtils.hasText(draft.getPublishDate())) {
            draft.setPublishDate(fetchedPubDate);
        }
        draft.setLinkParseStatus(parseStatus);
        return draft;
    }

    private void validateSafeHttpUrl(String rawUrl) {
        try {
            SafeUrlValidator.validateExternalHttpUrl(rawUrl);
        } catch (BusinessException ex) {
            safeRecordSsrf(rawUrl, ex.getMessage());
            throw ex;
        }
    }

    private void safeRecordSsrf(String rawUrl, String reason) {
        try {
            auditLogService.record("SECURITY", "SSRF_BLOCKED", "url_extractor",
                    rawUrl != null && rawUrl.length() > 100 ? rawUrl.substring(0, 100) : rawUrl,
                    reason, "BLOCKED");
        } catch (Exception ignored) {}
    }

    private record FetchOutcome(String status, String title, String publishDate, String body) {}

    /**
     * 禁用自动重定向并逐跳校验 Location 目标地址，彻底防堵 302 重定向 SSRF 绕过（CWE-918）
     */
    private Document fetchDocumentSafely(String initialUrl) throws Exception {
        String currentUrl = initialUrl;
        for (int hop = 0; hop <= 3; hop++) {
            URI currentUri = SafeUrlValidator.validateExternalHttpUrl(currentUrl);
            Connection.Response resp = Jsoup.connect(currentUri.toString())
                    .userAgent(USER_AGENT)
                    .header("Accept-Language", "zh-CN,zh;q=0.9")
                    .timeout(9000)
                    .followRedirects(false)
                    .ignoreHttpErrors(true)
                    .maxBodySize(3 * 1024 * 1024)
                    .execute();

            int code = resp.statusCode();
            if (code >= 300 && code < 400) {
                String loc = resp.header("Location");
                if (!StringUtils.hasText(loc)) {
                    throw new BusinessException("目标链接重定向缺少 Location 头");
                }
                currentUrl = currentUri.resolve(loc.trim()).toString();
                validateSafeHttpUrl(currentUrl);
                continue;
            }
            if (code >= 400) {
                throw new BusinessException("目标链接返回异常状态码: HTTP " + code);
            }
            return resp.parse();
        }
        throw new BusinessException("目标链接重定向次数过多（已超过 3 跳）");
    }

    private FetchOutcome fetchViaJsoup(String url) {
        try {
            Document doc = fetchDocumentSafely(url);

            String html = doc.html();
            String pubDate = null;

            if (url.contains("mp.weixin.qq.com")) {
                String title = textOf(doc.selectFirst("#activity-name"));
                String author = textOf(doc.selectFirst("#js_name"));
                if (StringUtils.hasText(author) && StringUtils.hasText(title) && !title.contains(author)) {
                    title = author + " | " + title;
                }
                Matcher ct = Pattern.compile("var\\s+ct\\s*=\\s*['\"]?(\\d{10})['\"]?").matcher(html);
                if (ct.find()) {
                    LocalDate d = JobCleanUtil.parseFlexibleDate(ct.group(1));
                    if (d != null) pubDate = d.toString();
                }
                Element contentEl = doc.selectFirst("#js_content");
                String body = contentEl != null ? extractParagraphText(contentEl) : "";
                if (body.length() >= 40) {
                    return new FetchOutcome("SUCCESS", title, pubDate, limitText(body, 6500));
                }
                return new FetchOutcome("PARTIAL", title, pubDate, body);
            }

            // 通用页面
            String title = "";
            Element ogTitle = doc.selectFirst("meta[property=og:title]");
            if (ogTitle != null && StringUtils.hasText(ogTitle.attr("content"))) {
                title = ogTitle.attr("content").trim();
            } else {
                title = doc.title() == null ? "" : doc.title().trim();
            }

            // 尝试解析 JSON-LD JobPosting
            StringBuilder jsonLdText = new StringBuilder();
            for (Element ld : doc.select("script[type=application/ld+json]")) {
                String rawJson = ld.data();
                if (rawJson.contains("JobPosting")) {
                    try {
                        JsonNode node = objectMapper.readTree(rawJson);
                        if (node.has("description")) {
                            jsonLdText.append(JobCleanUtil.cleanText(node.path("description").asText())).append("\n");
                        }
                    } catch (Exception ignored) {}
                }
            }

            doc.select("script, style, noscript, nav, header, footer").remove();
            String body = jsonLdText.toString().trim();
            for (String sel : List.of("article", "main", ".job-detail", ".position-detail", ".article-content", ".content", "#content")) {
                Element el = doc.selectFirst(sel);
                if (el != null) {
                    String candidate = extractParagraphText(el);
                    if (candidate.length() > body.length()) {
                        body = candidate;
                    }
                }
            }
            if (body.length() < 80 && doc.body() != null) {
                body = extractParagraphText(doc.body());
            }

            if (body.length() >= 80) {
                return new FetchOutcome("SUCCESS", title, pubDate, limitText(body, 6500));
            }
            return new FetchOutcome("PARTIAL", title, pubDate, body);
        } catch (Exception ex) {
            log.warn("Jsoup fetch failed for {}: {}", url, ex.getMessage());
            return new FetchOutcome("FAILED", "", null, "");
        }
    }

    private JobSaveDTO tryExtractViaPython(String url) {
        try {
            Path scriptPath = resolveCollectorScript();
            if (scriptPath == null) {
                return null;
            }
            ProcessBuilder pb = new ProcessBuilder("python", scriptPath.toString(), "--extract-url", url);
            pb.redirectErrorStream(false);
            Process proc = pb.start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    out.append(line);
                }
            }
            boolean finished = proc.waitFor(20, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                return null;
            }
            String json = out.toString().trim();
            if (!json.startsWith("{")) {
                return null;
            }
            JsonNode node = objectMapper.readTree(json);
            JobSaveDTO dto = new JobSaveDTO();
            dto.setCompanyName(node.path("companyName").asText(""));
            dto.setTitle(node.path("title").asText(""));
            dto.setCategory(node.path("category").asText(""));
            dto.setRecruitType(node.path("recruitType").asText(""));
            dto.setRecruitBatch(node.path("recruitBatch").asText(""));
            dto.setTargetGradYears(node.path("targetGradYears").asText(""));
            dto.setRawLocation(node.path("location").asText(""));
            JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation(dto.getRawLocation());
            dto.setProvince(loc.province());
            dto.setCity(loc.city());
            dto.setSalaryRaw(node.path("salaryRaw").asText(""));
            dto.setEducationReq(node.path("educationReq").asText("本科"));
            dto.setMajorReq(node.path("majorReq").asText(""));
            dto.setHeadcount(node.path("headcount").asText(""));
            dto.setPublishDate(node.path("publishDate").asText(""));
            dto.setDeadlineRaw(node.path("deadlineRaw").asText(""));
            dto.setReferralCode(node.path("referralCode").asText(""));
            dto.setApplyMethod(node.path("applyMethod").asText(""));
            dto.setHighlights(node.path("highlights").asText(""));
            dto.setApplyUrl(node.path("applyUrl").asText(url));
            dto.setAnnouncementUrl(node.path("announcementUrl").asText(url));
            dto.setJdClean(node.path("jdClean").asText(""));
            dto.setLinkParseStatus(node.path("linkParseStatus").asText("PARTIAL"));
            String skillsStr = node.path("skills").asText("");
            if (StringUtils.hasText(skillsStr)) {
                dto.setSkills(Arrays.stream(skillsStr.split(",")).map(String::trim).filter(StringUtils::hasText).toList());
            }
            return dto;
        } catch (Exception ex) {
            log.debug("Python URL extractor fallback skipped: {}", ex.getMessage());
            return null;
        }
    }

    public Path resolveCollectorScript() {
        List<Path> candidates = new ArrayList<>();
        String envPath = System.getenv("FEISHU_COLLECTOR_SCRIPT");
        if (StringUtils.hasText(envPath)) {
            candidates.add(Path.of(envPath.trim()).toAbsolutePath());
        }
        candidates.add(Path.of("collector", "feishu_collector.py").toAbsolutePath());
        candidates.add(Path.of("..", "collector", "feishu_collector.py").toAbsolutePath());
        candidates.add(Path.of("/app/collector/feishu_collector.py"));
        for (Path p : candidates) {
            if (Files.exists(p)) {
                return p.normalize();
            }
        }
        return null;
    }

    public JobSaveDTO extractStructuredFields(String text, String pageTitle, String url) {
        String cleanBody = JobCleanUtil.cleanText(text);
        String cleanTitle = JobCleanUtil.cleanText(pageTitle);
        String combined = (cleanTitle + "\n" + cleanBody).trim();

        JobSaveDTO dto = new JobSaveDTO();
        dto.setAnnouncementUrl(StringUtils.hasText(url) ? url.trim() : null);
        dto.setApplyUrl(StringUtils.hasText(url) ? url.trim() : null);
        dto.setJdClean(limitText(cleanBody, 6500));

        // 1. 企业名
        String company = findFirstGroup(combined, "(?:招聘单位|企业名称|公司名称|用人单位)[：:]\\s*([^\\n，。；]{2,40})");
        if (!StringUtils.hasText(company) && StringUtils.hasText(cleanTitle)) {
            company = findFirstGroup(cleanTitle, "^([^20\\d【】|\\-—·\\s]{2,26}?)(?:202[5-8]|2[5-8]届|校招|秋招|春招|实习|招聘|诚聘)");
        }
        dto.setCompanyName(company);

        // 2. 岗位名称
        String jobTitle = findFirstGroup(combined, "(?:招聘岗位|岗位名称|热招岗位|职位名称|招募岗位)[：:]\\s*([^\\n]{2,80})");
        if (!StringUtils.hasText(jobTitle)) {
            jobTitle = StringUtils.hasText(cleanTitle) ? limitText(cleanTitle, 96) : "";
        }
        dto.setTitle(jobTitle);

        // 3. 批次与招聘类型与届别
        String batch = "";
        if (combined.contains("27届秋招") || combined.contains("2027届秋招")) batch = "27届秋招";
        else if (combined.contains("27届春招") || combined.contains("2027届春招")) batch = "27届春招";
        else if (combined.contains("26届秋招") || combined.contains("2026届秋招")) batch = "26届秋招";
        else if (combined.contains("暑期实习")) batch = "暑期实习";
        else if (combined.contains("实习")) batch = "实习";
        else if (combined.contains("秋招")) batch = "27届秋招";
        else if (combined.contains("春招")) batch = "春招";
        dto.setRecruitBatch(batch);

        if (combined.contains("实习")) dto.setRecruitType("实习");
        else if (combined.contains("事业单位") || combined.contains("事业编") || combined.contains("编制")) dto.setRecruitType("事业单位编制");
        else if (combined.contains("管培")) dto.setRecruitType("管培生");
        else dto.setRecruitType("校招全职");

        Matcher gradM = Pattern.compile("(?:20)?(2[5-9])\\s*届").matcher(combined);
        Set<String> grads = new TreeSet<>();
        while (gradM.find()) {
            grads.add("20" + gradM.group(1) + "届");
        }
        dto.setTargetGradYears(grads.isEmpty() ? "2027届" : String.join("/", grads));

        // 4. 地点
        String rawLoc = findFirstGroup(combined, "(?:工作地点|工作城市|招聘地点|地点|Base|base)[：:]\\s*([^\\n；。]{2,60})");
        if (!StringUtils.hasText(rawLoc)) {
            JobCleanUtil.LocationResult inferred = JobCleanUtil.normalizeLocation(combined.length() > 300 ? combined.substring(0, 300) : combined);
            if (inferred.province() != null) {
                rawLoc = inferred.city();
            }
        }
        JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation(rawLoc);
        dto.setRawLocation(StringUtils.hasText(rawLoc) ? rawLoc : loc.city());
        dto.setProvince(loc.province());
        dto.setCity(loc.city());

        // 5. 薪资
        String sal = findFirstGroup(combined, "(?:薪资待遇|薪酬福利|薪资|参考薪资|月薪|年薪)[：:]\\s*([^\\n；。]{2,36})");
        if (!StringUtils.hasText(sal)) {
            sal = findFirstGroup(combined, "(\\d+(?:\\.\\d+)?\\s*[-~至]\\s*\\d+(?:\\.\\d+)?\\s*[kKwW万千](?:\\s*[·*×x]\\s*\\d+薪)?)");
        }
        dto.setSalaryRaw(StringUtils.hasText(sal) ? sal : "薪资面议");

        // 6. 学历、专业、人数、截止时间、内推码、投递方式
        String edu = "本科";
        for (String candidate : List.of("博士", "硕士", "本科", "大专", "不限")) {
            if (combined.contains(candidate)) {
                edu = candidate;
                break;
            }
        }
        dto.setEducationReq(edu);

        String major = findFirstGroup(combined, "(?:专业要求|招聘专业|需求专业|相关专业|专业方向)[：:]\\s*([^\\n。；]{2,120})");
        if (!StringUtils.hasText(major) && (combined.contains("专业不限") || combined.contains("不限专业"))) {
            major = "专业不限";
        }
        dto.setMajorReq(major);

        dto.setHeadcount(findFirstGroup(combined, "(?:招聘人数|拟招|招录|需求人数)[：:]?\\s*(\\d+\\+?\\s*人|\\d+-\\d+人|若干)"));
        dto.setDeadlineRaw(findFirstGroup(combined, "(?:截止时间|报名截止|网申截止|投递截止|截止日期)[：:]?\\s*([^\\n，。；]{2,32})"));
        dto.setReferralCode(findFirstGroup(combined, "(?:内推码|推荐码|邀请码)[：:\\s]*([A-Za-z0-9_-]{4,24})"));

        String applyMethod = findFirstGroup(combined, "(?:投递方式|网申入口|报名方式|投递邮箱)[：:]\\s*([^\\n]{3,140})");
        if (!StringUtils.hasText(applyMethod)) {
            Matcher em = EMAIL_PATTERN.matcher(combined);
            if (em.find()) {
                applyMethod = "邮箱投递：" + em.group();
            }
        }
        dto.setApplyMethod(applyMethod);

        // 如果是微信公众号文章，尝试从文中抽取实际企业网申链接
        if (StringUtils.hasText(url) && url.contains("mp.weixin.qq.com")) {
            Matcher um = URL_PATTERN.matcher(cleanBody);
            while (um.find()) {
                String foundUrl = um.group().replaceAll("[.,;)]+$", "");
                if (!foundUrl.contains("mp.weixin.qq.com") && !foundUrl.contains("res.wx.qq.com")) {
                    dto.setApplyUrl(foundUrl);
                    break;
                }
            }
        }

        // 7. 亮点标签与技能标签
        dto.setHighlights(JobCleanUtil.extractHighlights(combined));
        dto.setSkills(JobCleanUtil.extractSkillsRuleBased(dto.getTitle(), cleanBody));
        dto.setPublishDate(LocalDate.now().toString());
        return dto;
    }

    private String extractParagraphText(Element el) {
        el.select("br").append("\\n");
        el.select("p, div, li, tr, h1, h2, h3, h4").prepend("\\n");
        String text = el.text().replace("\\n", "\n");
        return JobCleanUtil.cleanText(text);
    }

    private String textOf(Element el) {
        return el == null ? "" : el.text().trim();
    }

    private String findFirstGroup(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (m.find()) {
            return m.group(1) == null ? "" : m.group(1).trim();
        }
        return "";
    }

    private String limitText(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
