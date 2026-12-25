package com.resume.analyzer.service;

import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.MatchResult;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.mapper.JobMapper;
import com.resume.analyzer.mapper.MatchResultMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class MatchService {

    private static final String CACHE_MATCH_PREFIX = "match:";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Pattern YEAR_EXPERIENCE = Pattern.compile("(\\d{1,2})\\s*年");
    private static final List<String> TECH_TERMS = List.of(
            "Java", "Spring", "Spring Boot", "Spring Cloud", "Spring Security", "MyBatis", "MyBatis-Plus",
            "JPA", "Hibernate", "Maven", "Gradle", "Redis", "Caffeine", "MySQL", "PostgreSQL", "Oracle",
            "MongoDB", "Elasticsearch", "RabbitMQ", "RocketMQ", "Kafka", "Nacos", "Sentinel", "Seata",
            "Dubbo", "Zookeeper", "Netty", "Docker", "Kubernetes", "K8s", "Linux", "Nginx", "Jenkins",
            "Git", "GitHub", "GitLab", "CI/CD", "JWT", "OAuth2", "RBAC", "Vue", "React", "TypeScript",
            "JavaScript", "Node.js", "Element Plus", "ECharts", "Python", "Go", "Golang", "C++", "Rust",
            "MinIO", "ShardingSphere", "SkyWalking", "Canal", "EasyExcel"
    );

    private final ResumeMapper resumeMapper;
    private final JobMapper jobMapper;
    private final MatchResultMapper matchResultMapper;
    private final AIService aiService;
    private final AdminService adminService;
    private final CacheService cacheService;
    private final EmbeddingService embeddingService;
    private final JobVectorStore jobVectorStore;
    private final int matchParallelism;
    private final int vectorRecallLimit;
    private final int skillRecallLimit;
    private final int ruleRecallLimit;
    private final int llmRerankLimit;
    private final double vectorMinSimilarity;

    public MatchService(
            ResumeMapper resumeMapper,
            JobMapper jobMapper,
            MatchResultMapper matchResultMapper,
            AIService aiService,
            AdminService adminService,
            CacheService cacheService,
            EmbeddingService embeddingService,
            JobVectorStore jobVectorStore,
            @Value("${match.parallelism:4}") int matchParallelism,
            @Value("${match.vector-recall-limit:30}") int vectorRecallLimit,
            @Value("${match.vector-min-similarity:0.0}") double vectorMinSimilarity,
            @Value("${match.skill-recall-limit:40}") int skillRecallLimit,
            @Value("${match.rule-recall-limit:40}") int ruleRecallLimit,
            @Value("${match.llm-rerank-limit:30}") int llmRerankLimit
    ) {
        this.resumeMapper = resumeMapper;
        this.jobMapper = jobMapper;
        this.matchResultMapper = matchResultMapper;
        this.aiService = aiService;
        this.adminService = adminService;
        this.cacheService = cacheService;
        this.embeddingService = embeddingService;
        this.jobVectorStore = jobVectorStore;
        this.matchParallelism = Math.max(1, Math.min(8, matchParallelism));
        this.vectorRecallLimit = Math.max(10, Math.min(100, vectorRecallLimit));
        this.skillRecallLimit = Math.max(10, Math.min(100, skillRecallLimit));
        this.ruleRecallLimit = Math.max(10, Math.min(100, ruleRecallLimit));
        this.llmRerankLimit = Math.max(10, Math.min(100, llmRerankLimit));
        this.vectorMinSimilarity = Math.max(0.0d, Math.min(1.0d, vectorMinSimilarity));
    }

    public MatchResult match(Long resumeId, Long jobId) {
        return match(resumeId, jobId, null, null, null, null);
    }

    public MatchResult match(Long resumeId, Long jobId, Integer expectedSalary, String preferredCity) {
        return match(resumeId, jobId, expectedSalary, preferredCity, null, null);
    }

    public MatchResult match(Long resumeId, Long jobId, Integer expectedSalary, String preferredCity, String salaryPriority, String cityPriority) {
        Resume resume = resumeMapper.findById(resumeId)
                .orElseThrow(() -> new RuntimeException("简历不存在"));

        Job job = adminService.getJobById(jobId);
        if (job == null) throw new RuntimeException("岗位不存在");

        JobCandidate candidate = buildSingleJobCandidate(resume, job, expectedSalary, preferredCity);
        return match(resume, candidate, expectedSalary, preferredCity, salaryPriority, cityPriority);
    }

    private MatchResult match(Resume resume, JobCandidate candidate, Integer expectedSalary, String preferredCity,
                              String salaryPriority, String cityPriority) {
        Job job = candidate.job();
        Long resumeId = resume.getId();
        Long jobId = job.getId();
        String city = preferredCity == null ? "" : preferredCity.trim();
        String salaryLevel = normalizePriority(salaryPriority);
        String cityLevel = normalizePriority(cityPriority);
        String cacheKey = CACHE_MATCH_PREFIX + resumeId + ":" + jobId + ":" + (expectedSalary == null ? 0 : expectedSalary) + ":" + city + ":" + salaryLevel + ":" + cityLevel;
        MatchResult cached = cacheService.get(cacheKey, MatchResult.class);
        if (cached != null) return cached;

        String report = aiService.matchJob(
                resume.getContent(),
                buildJobSemanticText(job)
        );

        MatchResult match = new MatchResult();
        match.setResumeId(resumeId);
        match.setJobId(jobId);
        match.setReport(report);
        match.setExpectedSalary(expectedSalary);
        match.setPreferredCity(city);
        match.setSalaryPriority(salaryLevel);
        match.setCityPriority(cityLevel);
        int jobScore = extractJobScore(report);
        Integer salaryScore = expectedSalary != null && expectedSalary > 0 ? scoreSalaryMatch(job.getSalaryMin(), job.getSalaryMax(), expectedSalary) : null;
        Integer cityScore = !city.isBlank() ? scoreCityMatch(job.getCity(), city) : null;
        int baseScore = computeBaseScore(jobScore, candidate);
        int finalScore = computeFinalScore(baseScore, salaryScore, cityScore, salaryLevel, cityLevel);
        match.setSalaryMatchScore(salaryScore);
        match.setCityMatchScore(cityScore);
        match.setFinalScore(finalScore);
        match.setVectorSimilarity(candidate.vectorSimilarity());
        match.setSkillMatchScore(candidate.skillScore());
        match.setHardRequirementScore(candidate.hardScore());
        match.setCandidateScore(candidate.candidateScore());
        match.setCreateTime(LocalDateTime.now());
        match = matchResultMapper.save(match);
        cacheService.set(cacheKey, match);
        return match;
    }

    public List<MatchResult> getByResumeId(Long resumeId) {
        return matchResultMapper.findByResumeIdOrderByCreateTimeDesc(resumeId);
    }

    /**
     * 对指定简历与所有岗位执行匹配，并保存结果。先清除该 resumeId 的匹配缓存再计算。
     */
    public List<MatchResult> runMatchForResume(Long resumeId) {
        return runMatchForResume(resumeId, null, null, null, null);
    }

    public List<MatchResult> runMatchForResume(Long resumeId, Integer expectedSalary, String preferredCity) {
        return runMatchForResume(resumeId, expectedSalary, preferredCity, null, null);
    }

    public List<MatchResult> runMatchForResume(Long resumeId, Integer expectedSalary, String preferredCity, String salaryPriority, String cityPriority) {
        cacheService.deleteByPattern(CACHE_MATCH_PREFIX + resumeId + ":*");
        Resume resume = resumeMapper.findById(resumeId)
                .orElseThrow(() -> new RuntimeException("简历不存在"));
        List<Job> jobs = adminService.listJobs().getData();
        if (jobs == null) jobs = jobMapper.findAll();
        if (jobs.isEmpty()) return List.of();
        List<JobCandidate> candidates = recallJobCandidates(resume, jobs, expectedSalary, preferredCity);
        if (candidates.isEmpty()) return List.of();

        int poolSize = Math.min(matchParallelism, candidates.size());
        ExecutorService executor = Executors.newFixedThreadPool(poolSize);
        try {
            List<CompletableFuture<MatchResult>> futures = candidates.stream()
                    .map(candidate -> CompletableFuture.supplyAsync(() -> {
                        try {
                            return match(resume, candidate, expectedSalary, preferredCity, salaryPriority, cityPriority);
                        } catch (Exception e) {
                            e.printStackTrace();
                            return null;
                        }
                    }, executor))
                    .toList();

            List<MatchResult> results = new ArrayList<>();
            for (CompletableFuture<MatchResult> future : futures) {
                MatchResult result = future.join();
                if (result != null) results.add(result);
            }
            results.sort(Comparator.comparingInt((MatchResult m) -> m.getFinalScore() == null ? 0 : m.getFinalScore()).reversed());
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private List<JobCandidate> recallJobCandidates(Resume resume, List<Job> jobs, Integer expectedSalary, String preferredCity) {
        List<Job> validJobs = jobs.stream()
                .filter(j -> j != null && j.getId() != null)
                .toList();
        if (validJobs.isEmpty()) return List.of();

        Map<Long, CandidateBuilder> candidateMap = new HashMap<>();
        for (Job job : validJobs) {
            candidateMap.put(job.getId(), new CandidateBuilder(
                    job,
                    null,
                    scoreSkillMatch(resume, job),
                    scoreHardRequirements(resume, job, expectedSalary, preferredCity)
            ));
        }

        Set<Long> selected = new LinkedHashSet<>();
        List<Long> vectorIds = recallByVector(resume, validJobs, candidateMap);
        selected.addAll(vectorIds);

        candidateMap.values().stream()
                .sorted(Comparator.comparingInt(CandidateBuilder::skillScore).reversed())
                .limit(Math.min(skillRecallLimit, validJobs.size()))
                .forEach(c -> selected.add(c.job().getId()));

        candidateMap.values().stream()
                .sorted(Comparator
                        .comparingInt(CandidateBuilder::hardScore).reversed()
                        .thenComparing(Comparator.comparingInt(CandidateBuilder::skillScore).reversed()))
                .limit(Math.min(ruleRecallLimit, validJobs.size()))
                .forEach(c -> selected.add(c.job().getId()));

        if (selected.isEmpty()) {
            candidateMap.values().stream()
                    .sorted(Comparator.comparingInt(CandidateBuilder::candidateScore).reversed())
                    .limit(Math.min(llmRerankLimit, validJobs.size()))
                    .forEach(c -> selected.add(c.job().getId()));
        }

        int minCandidates = Math.min(10, validJobs.size());
        if (selected.size() < minCandidates) {
            candidateMap.values().stream()
                    .sorted(Comparator.comparingInt(CandidateBuilder::candidateScore).reversed())
                    .forEach(c -> {
                        if (selected.size() < minCandidates) selected.add(c.job().getId());
                    });
        }

        return selected.stream()
                .map(candidateMap::get)
                .filter(Objects::nonNull)
                .map(CandidateBuilder::toCandidate)
                .sorted(Comparator.comparingInt(JobCandidate::candidateScore).reversed())
                .limit(Math.min(llmRerankLimit, validJobs.size()))
                .toList();
    }

    private List<Long> recallByVector(Resume resume, List<Job> jobs, Map<Long, CandidateBuilder> candidateMap) {
        if (!embeddingService.isEnabled() || !jobVectorStore.isAvailable()) {
            return List.of();
        }
        try {
            jobVectorStore.setVectorDim(embeddingService.getDim());
            jobVectorStore.ensureIndex();
            ensureJobVectors(jobs);
            float[] resumeVector = embeddingService.embed(buildResumeSemanticText(resume));
            if (resumeVector == null || resumeVector.length != embeddingService.getDim()) {
                return List.of();
            }

            int limit = Math.min(vectorRecallLimit, jobs.size());
            List<JobVectorStore.JobVectorHit> hits = jobVectorStore.search(resumeVector, limit, vectorMinSimilarity);
            List<Long> out = new ArrayList<>();
            for (JobVectorStore.JobVectorHit hit : hits) {
                CandidateBuilder candidate = candidateMap.get(hit.jobId());
                if (candidate != null) {
                    candidate.setVectorSimilarity(hit.similarity());
                    out.add(hit.jobId());
                }
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private void ensureJobVectors(List<Job> jobs) {
        List<Job> changed = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (Job job : jobs) {
            String text = buildJobSemanticText(job);
            String hash = sha256(text);
            String cachedHash = jobVectorStore.getContentHash(job.getId());
            if (!Objects.equals(hash, cachedHash)) {
                changed.add(job);
                texts.add(text);
                hashes.add(hash);
            }
        }
        if (changed.isEmpty()) return;

        List<float[]> vectors = embeddingService.embedBatch(texts);
        for (int i = 0; i < changed.size(); i++) {
            float[] vector = i < vectors.size() ? vectors.get(i) : null;
            if (vector == null || vector.length != embeddingService.getDim()) continue;
            jobVectorStore.saveVector(changed.get(i).getId(), texts.get(i), hashes.get(i), vector);
        }
    }

    private String buildResumeSemanticText(Resume resume) {
        return normalizeBlock("简历正文", resume != null ? resume.getContent() : "");
    }

    private String buildJobSemanticText(Job job) {
        if (job == null) return "";
        return String.join("\n",
                normalizeBlock("岗位名称", job.getJobName()),
                normalizeBlock("岗位类别", job.getJobCategory()),
                normalizeBlock("公司", job.getCompany()),
                normalizeBlock("城市", job.getCity()),
                normalizeBlock("薪资范围", formatSalary(job.getSalaryMin(), job.getSalaryMax())),
                normalizeBlock("学历要求", job.getEducation()),
                normalizeBlock("经验要求", job.getExperience()),
                normalizeBlock("技能要求", job.getSkills()),
                normalizeBlock("岗位描述", job.getDescription()),
                normalizeBlock("岗位要求", job.getRequirement())
        ).trim();
    }

    private static String normalizeBlock(String label, String value) {
        String v = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        return v.isBlank() ? "" : label + "：" + v;
    }//大小写归一化

    private static String formatSalary(Integer min, Integer max) {
        if (min == null && max == null) return "";
        return (min == null ? "" : min) + "-" + (max == null ? "" : max) + "K";
    }

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf((text == null ? "" : text).hashCode());
        }
    }

    private JobCandidate buildSingleJobCandidate(Resume resume, Job job, Integer expectedSalary, String preferredCity) {
        CandidateBuilder builder = new CandidateBuilder(
                job,
                null,
                scoreSkillMatch(resume, job),
                scoreHardRequirements(resume, job, expectedSalary, preferredCity)
        );
        return builder.toCandidate();
    }
//
    private int scoreSkillMatch(Resume resume, Job job) {
        Set<String> resumeSkills = extractTechTerms(buildResumeSemanticText(resume));
        Set<String> jobSkills = extractTechTerms(buildJobSemanticText(job));
        if (jobSkills.isEmpty()) {
            return resumeSkills.isEmpty() ? 50 : 60;
        }
        int hit = 0;
        for (String skill : jobSkills) {
            if (resumeSkills.contains(skill)) hit++;
        }
        int score = Math.round((hit * 100f) / Math.max(1, jobSkills.size()));
        if (hit > 0 && score < 45) score = 45;
        return clamp(score);
    }

    private Set<String> extractTechTerms(String text) {
        String normalized = normalizeForMatch(text);
        Set<String> out = new LinkedHashSet<>();
        for (String term : TECH_TERMS) {
            String key = normalizeForMatch(term);
            if (!key.isBlank() && normalized.contains(key)) {
                out.add(key);
            }
        }
        return out;
    }
//规则召回
    private int scoreHardRequirements(Resume resume, Job job, Integer expectedSalary, String preferredCity) {
        List<Integer> scores = new ArrayList<>();
        scores.add(scoreEducationRequirement(resume, job));
        scores.add(scoreExperienceRequirement(resume, job));
        if (expectedSalary != null && expectedSalary > 0) {
            scores.add(scoreSalaryMatch(job.getSalaryMin(), job.getSalaryMax(), expectedSalary));
        }
        if (preferredCity != null && !preferredCity.isBlank()) {
            scores.add(scoreCityMatch(job.getCity(), preferredCity));
        }
        int sum = scores.stream().mapToInt(Integer::intValue).sum();
        return Math.round((float) sum / Math.max(1, scores.size()));
    }

    private int scoreEducationRequirement(Resume resume, Job job) {
        int required = educationRank(job.getEducation());
        if (required <= 0) return 80;
        int actual = educationRank(buildResumeSemanticText(resume));
        if (actual <= 0) return 60;
        if (actual >= required) return 100;
        if (actual + 1 == required) return 60;
        return 30;
    }

    private int scoreExperienceRequirement(Resume resume, Job job) {
        String requirement = job.getExperience();
        int requiredYears = requiredExperienceYears(requirement);
        if (requiredYears <= 0) return 85;
        int resumeYears = resumeExperienceYears(buildResumeSemanticText(resume));
        if (resumeYears >= requiredYears) return 100;
        if (resumeYears + 1 >= requiredYears) return 75;
        if (resumeYears <= 0 && containsAny(buildResumeSemanticText(resume), "应届", "实习", "在校")) return requiredYears <= 1 ? 80 : 35;
        return 45;
    }

    private int educationRank(String text) {
        String v = text == null ? "" : text;
        if (containsAny(v, "博士")) return 4;
        if (containsAny(v, "硕士", "研究生")) return 3;
        if (containsAny(v, "本科", "学士")) return 2;
        if (containsAny(v, "大专", "专科")) return 1;
        return 0;
    }

    private int requiredExperienceYears(String text) {
        if (text == null || text.isBlank()) return 0;
        if (containsAny(text, "不限", "无经验", "应届")) return 0;
        Matcher matcher = YEAR_EXPERIENCE.matcher(text);
        int min = Integer.MAX_VALUE;
        while (matcher.find()) {
            min = Math.min(min, Integer.parseInt(matcher.group(1)));
        }
        return min == Integer.MAX_VALUE ? 0 : min;
    }

    private int resumeExperienceYears(String text) {
        Matcher matcher = YEAR_EXPERIENCE.matcher(text == null ? "" : text);
        int max = 0;
        while (matcher.find()) {
            max = Math.max(max, Integer.parseInt(matcher.group(1)));
        }
        return max;
    }

    private int computeBaseScore(int aiScore, JobCandidate candidate) {
        int vectorScore = candidate.vectorSimilarity() == null ? 60 : clamp((int) Math.round(candidate.vectorSimilarity() * 100));
        int skillScore = candidate.skillScore() == null ? 60 : candidate.skillScore();
        int hardScore = candidate.hardScore() == null ? 60 : candidate.hardScore();
        return clamp(Math.round(aiScore * 0.55f + skillScore * 0.18f + hardScore * 0.17f + vectorScore * 0.10f));
    }

    private static boolean containsAny(String text, String... keywords) {
        String v = text == null ? "" : text;
        for (String keyword : keywords) {
            if (keyword != null && !keyword.isBlank() && v.contains(keyword)) return true;
        }
        return false;
    }

    private static String normalizeForMatch(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\u4e00-\\u9fa5+#]+", "");
    }

    private static int clamp(int score) {
        return Math.max(0, Math.min(100, score));
    }

    private record JobCandidate(Job job, Double vectorSimilarity, Integer skillScore, Integer hardScore, Integer candidateScore) {}

    private static class CandidateBuilder {
        private final Job job;
        private Double vectorSimilarity;
        private final int skillScore;
        private final int hardScore;

        CandidateBuilder(Job job, Double vectorSimilarity, int skillScore, int hardScore) {
            this.job = job;
            this.vectorSimilarity = vectorSimilarity;
            this.skillScore = clamp(skillScore);
            this.hardScore = clamp(hardScore);
        }

        Job job() {
            return job;
        }

        int skillScore() {
            return skillScore;
        }

        int hardScore() {
            return hardScore;
        }

        void setVectorSimilarity(Double vectorSimilarity) {
            this.vectorSimilarity = vectorSimilarity;
        }

        int candidateScore() {
            int vectorScore = vectorSimilarity == null ? 55 : clamp((int) Math.round(vectorSimilarity * 100));
            return clamp(Math.round(vectorScore * 0.30f + skillScore * 0.35f + hardScore * 0.35f));
        }

        JobCandidate toCandidate() {
            return new JobCandidate(job, vectorSimilarity, skillScore, hardScore, candidateScore());
        }
    }

    private int extractJobScore(String report) {
        if (report == null || report.isBlank()) return 0;
        try {
            String text = report.trim();
            if (text.startsWith("```")) {
                text = text.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
            }
            JsonNode root = OBJECT_MAPPER.readTree(text);
            return root.has("matchScore") ? Math.max(0, Math.min(100, root.get("matchScore").asInt(0))) : 0;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int scoreSalaryMatch(Integer salaryMin, Integer salaryMax, Integer expectedSalary) {
        if (expectedSalary == null || expectedSalary <= 0) return 0;
        if (salaryMin == null || salaryMax == null || salaryMin <= 0 || salaryMax <= 0 || salaryMin > salaryMax) return 45;
        if (expectedSalary >= salaryMin && expectedSalary <= salaryMax) return 100;
        if (expectedSalary < salaryMin) {
            double ratio = (double) (salaryMin - expectedSalary) / salaryMin;
            return Math.max(20, (int) Math.round(95 - ratio * 120));
        }
        double ratio = (double) (expectedSalary - salaryMax) / expectedSalary;
        return Math.max(20, (int) Math.round(95 - ratio * 120));
    }

    private int scoreCityMatch(String jobCity, String preferredCity) {
        String target = normalizeCity(preferredCity);
        String city = normalizeCity(jobCity);
        if (target.isEmpty()) return 0;
        if (city.isEmpty()) return 20;
        if (city.equals(target)) return 100;
        if (city.contains(target) || target.contains(city)) return 85;
        return 35;
    }

    private int computeFinalScore(int jobScore, Integer salaryScore, Integer cityScore, String salaryPriority, String cityPriority) {
        int jobWeight = 4;
        int totalWeight = jobWeight;
        int weighted = jobScore * jobWeight;
        if (salaryScore != null) {
            int weight = priorityWeight(salaryPriority);
            totalWeight += weight;
            weighted += salaryScore * weight;
        }
        if (cityScore != null) {
            int weight = priorityWeight(cityPriority);
            totalWeight += weight;
            weighted += cityScore * weight;
        }
        return Math.round((float) weighted / Math.max(1, totalWeight));
    }

    private int priorityWeight(String priority) {
        String value = normalizePriority(priority);
        if ("high".equals(value)) return 3;
        if ("low".equals(value)) return 1;
        return 2;
    }

    private String normalizePriority(String priority) {
        String value = priority == null ? "" : priority.trim().toLowerCase(Locale.ROOT);
        if ("high".equals(value) || "medium".equals(value) || "low".equals(value)) return value;
        return "medium";
    }

    private String normalizeCity(String v) {
        return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
    }
}
