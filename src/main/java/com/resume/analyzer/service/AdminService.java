package com.resume.analyzer.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.AnalysisListItemDTO;
import com.resume.analyzer.dto.UpdateProfileDTO;
import com.resume.analyzer.entity.AnalysisResult;
import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.MaintenanceConfirmation;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.entity.User;
import com.resume.analyzer.mapper.AnalysisMapper;
import com.resume.analyzer.mapper.CompanyInfoMapper;
import com.resume.analyzer.mapper.JobMapper;
import com.resume.analyzer.mapper.KnowledgeChunkMapper;
import com.resume.analyzer.mapper.KnowledgeDocMapper;
import com.resume.analyzer.mapper.MaintenanceConfirmationMapper;
import com.resume.analyzer.mapper.MatchResultMapper;
import com.resume.analyzer.mapper.MessageMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import com.resume.analyzer.mapper.UserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class AdminService {

    private static final String CACHE_JOB_LIST = "job:list";
    private static final String CACHE_JOB_ID_PREFIX = "job:id:";

    private final UserMapper userMapper;
    private final JobMapper jobMapper;
    private final AnalysisMapper analysisMapper;
    private final CompanyInfoMapper companyInfoMapper;
    private final ResumeMapper resumeMapper;
    private final MatchResultMapper matchResultMapper;
    private final MessageMapper messageMapper;
    private final KnowledgeDocMapper knowledgeDocMapper;
    private final KnowledgeChunkMapper knowledgeChunkMapper;
    private final MaintenanceConfirmationMapper maintenanceConfirmationMapper;
    private final CacheService cacheService;
    private final KnowledgeVectorStore knowledgeVectorStore;
    private final JobVectorStore jobVectorStore;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AdminService(UserMapper userMapper, JobMapper jobMapper,
                        AnalysisMapper analysisMapper, CompanyInfoMapper companyInfoMapper,
                        ResumeMapper resumeMapper,
                        MatchResultMapper matchResultMapper, MessageMapper messageMapper,
                        KnowledgeDocMapper knowledgeDocMapper, KnowledgeChunkMapper knowledgeChunkMapper,
                        MaintenanceConfirmationMapper maintenanceConfirmationMapper,
                        CacheService cacheService,
                        KnowledgeVectorStore knowledgeVectorStore,
                        JobVectorStore jobVectorStore) {
        this.userMapper = userMapper;
        this.jobMapper = jobMapper;
        this.analysisMapper = analysisMapper;
        this.companyInfoMapper = companyInfoMapper;
        this.resumeMapper = resumeMapper;
        this.matchResultMapper = matchResultMapper;
        this.messageMapper = messageMapper;
        this.knowledgeDocMapper = knowledgeDocMapper;
        this.knowledgeChunkMapper = knowledgeChunkMapper;
        this.maintenanceConfirmationMapper = maintenanceConfirmationMapper;
        this.cacheService = cacheService;
        this.knowledgeVectorStore = knowledgeVectorStore;
        this.jobVectorStore = jobVectorStore;
    }

    public Result<List<User>> listUsers() {
        List<User> list = userMapper.findAll().stream()
                .peek(u -> u.setPassword(null))
                .collect(Collectors.toList());
        return Result.success(list);
    }

    public User getUserById(Long id) {
        if (id == null) return null;
        User user = userMapper.findById(id).orElse(null);
        if (user != null) user.setPassword(null);
        return user;
    }

    public Result<User> updateUser(Long id, UpdateProfileDTO dto) {
        User user = userMapper.findById(id).orElse(null);
        if (user == null) return Result.error("用户不存在");
        if (dto.getUsername() != null) user.setUsername(dto.getUsername().trim().isBlank() ? null : dto.getUsername().trim());
        if (dto.getPhone() != null && !dto.getPhone().trim().isEmpty()) {
            String phone = dto.getPhone().trim();
            User byPhone = userMapper.findByPhone(phone);
            if (byPhone != null && !byPhone.getId().equals(id)) return Result.error("该手机号已被其他用户使用");
            user.setPhone(phone);
        }
        if (dto.getEmail() != null) {
            String email = dto.getEmail().trim();
            if (!email.isEmpty()) {
                User byEmail = userMapper.findByEmail(email);
                if (byEmail != null && !byEmail.getId().equals(id)) return Result.error("该邮箱已被其他用户使用");
                user.setEmail(email);
            }
        }
        if (dto.getPassword() != null && !dto.getPassword().isBlank()) user.setPassword(encoder.encode(dto.getPassword()));
        userMapper.save(user);
        user.setPassword(null);
        return Result.success(user);
    }

    public Result<Void> deleteUser(Long id) {
        User user = userMapper.findById(id).orElse(null);
        if (user == null) return Result.error("用户不存在");
        if (isSystemAdmin(normalizeRole(user.getRole()))) return Result.error("系统管理员账号不能删除");
        userMapper.deleteById(id);
        return Result.success(null);
    }

    public Result<List<Job>> listJobs() {
        @SuppressWarnings("unchecked")
        List<Job> cached = cacheService.get(CACHE_JOB_LIST, List.class);
        if (cached != null) return Result.success(cached);
        List<Job> list = jobMapper.findAll();
        cacheService.set(CACHE_JOB_LIST, list);
        return Result.success(list);
    }

    public Result<List<Job>> listJobsForAdmin(User currentUser) {
        if (currentUser == null) return Result.error("请先登录");
        String role = normalizeRole(currentUser.getRole());
        if (isSystemAdmin(role)) {
            return Result.success(jobMapper.findAll());
        }
        if (isEnterpriseAdmin(role)) {
            return Result.success(jobMapper.findByOwnerId(currentUser.getId()));
        }
        return Result.error("无权限访问岗位管理");
    }

    public Job getJobById(Long id) {
        if (id == null) return null;
        String key = CACHE_JOB_ID_PREFIX + id;
        Job cached = cacheService.get(key, Job.class);
        if (cached != null) return cached;
        Job job = jobMapper.findById(id).orElse(null);
        if (job != null) cacheService.set(key, job);
        return job;
    }

    public Job getJobForAdmin(Long id, User currentUser) {
        Job job = getJobById(id);
        if (job == null || currentUser == null) return null;
        String role = normalizeRole(currentUser.getRole());
        if (isSystemAdmin(role)) return job;
        if (isEnterpriseAdmin(role) && currentUser.getId() != null && currentUser.getId().equals(job.getOwnerId())) return job;
        return null;
    }

    public Result<Job> createJob(Job job, User currentUser) {
        if (currentUser == null) return Result.error("请先登录");
        String role = normalizeRole(currentUser.getRole());
        if (!isSystemAdmin(role) && !isEnterpriseAdmin(role)) return Result.error("无权限创建岗位");
        if (job.getCreateTime() == null) job.setCreateTime(java.time.LocalDateTime.now());
        job.setId(null);
        job.setOwnerId(currentUser.getId());
        Job saved = jobMapper.save(job);
        cacheService.delete(CACHE_JOB_LIST);
        return Result.success(saved);
    }

    public Result<Job> updateJob(Long id, Job job, User currentUser) {
        Job existing = getJobForAdmin(id, currentUser);
        if (existing == null) return Result.error("岗位不存在或无权操作");
        if (job.getJobName() != null) existing.setJobName(job.getJobName());
        if (job.getJobCategory() != null) existing.setJobCategory(job.getJobCategory());
        if (job.getCompany() != null) existing.setCompany(job.getCompany());
        if (job.getCity() != null) existing.setCity(job.getCity());
        if (job.getSalaryMin() != null) existing.setSalaryMin(job.getSalaryMin());
        if (job.getSalaryMax() != null) existing.setSalaryMax(job.getSalaryMax());
        if (job.getEducation() != null) existing.setEducation(job.getEducation());
        if (job.getExperience() != null) existing.setExperience(job.getExperience());
        if (job.getSkills() != null) existing.setSkills(job.getSkills());
        if (job.getDescription() != null) existing.setDescription(job.getDescription());
        if (job.getRequirement() != null) existing.setRequirement(job.getRequirement());
        Job saved = jobMapper.save(existing);
        cacheService.delete(CACHE_JOB_LIST);
        cacheService.delete(CACHE_JOB_ID_PREFIX + id);
        cacheService.deleteByPattern("match:*:" + id);
        jobVectorStore.deleteJobVector(id);
        return Result.success(saved);
    }

    public Result<Void> deleteJob(Long id, User currentUser) {
        Job existing = getJobForAdmin(id, currentUser);
        if (existing == null) return Result.error("岗位不存在或无权操作");
        jobMapper.deleteById(id);
        cacheService.delete(CACHE_JOB_LIST);
        cacheService.delete(CACHE_JOB_ID_PREFIX + id);
        cacheService.deleteByPattern("match:*:" + id);
        jobVectorStore.deleteJobVector(id);
        return Result.success(null);
    }

    public Result<List<AnalysisListItemDTO>> listAnalysis() {
        List<AnalysisResult> all = analysisMapper.findAll();
        return Result.success(toAnalysisList(all));
    }

    public Result<Map<String, Object>> pageAnalysis(long page, long size) {
        Page<AnalysisResult> request = new Page<>(normalizePage(page), normalizeSize(size));
        QueryWrapper<AnalysisResult> query = new QueryWrapper<AnalysisResult>().orderByDesc("create_time", "id");
        IPage<AnalysisResult> pageResult = analysisMapper.selectPage(request, query);
        Map<String, Object> data = new HashMap<>();
        data.put("list", toAnalysisList(pageResult.getRecords()));
        data.put("total", pageResult.getTotal());
        return Result.success(data);
    }

    public Result<List<AnalysisListItemDTO>> listAnalysisForAdmin(User currentUser) {
        if (currentUser == null) return Result.error("请先登录");
        String role = normalizeRole(currentUser.getRole());
        if (isSystemAdmin(role)) {
            return Result.success(toAnalysisList(analysisMapper.findAll()));
        }
        if (!isEnterpriseAdmin(role)) return Result.error("无权限访问分析结果");
        List<Long> ownedJobIds = listOwnedJobIds(currentUser.getId());
        if (ownedJobIds.isEmpty()) return Result.success(List.of());
        List<AnalysisResult> list = analysisMapper.findByJobIdIn(ownedJobIds);
        return Result.success(toAnalysisList(list));
    }

    public Result<Map<String, Object>> pageAnalysisForAdmin(User currentUser, long page, long size) {
        if (currentUser == null) return Result.error("请先登录");
        String role = normalizeRole(currentUser.getRole());
        if (isSystemAdmin(role)) {
            Page<AnalysisResult> request = new Page<>(normalizePage(page), normalizeSize(size));
            QueryWrapper<AnalysisResult> query = new QueryWrapper<AnalysisResult>().orderByDesc("create_time", "id");
            IPage<AnalysisResult> pageResult = analysisMapper.selectPage(request, query);
            Map<String, Object> data = new HashMap<>();
            data.put("list", toAnalysisList(pageResult.getRecords()));
            data.put("total", pageResult.getTotal());
            return Result.success(data);
        }
        if (!isEnterpriseAdmin(role)) return Result.error("无权限访问分析结果");
        List<Long> ownedJobIds = listOwnedJobIds(currentUser.getId());
        Page<AnalysisResult> request = new Page<>(normalizePage(page), normalizeSize(size));
        QueryWrapper<AnalysisResult> query = new QueryWrapper<AnalysisResult>().orderByDesc("create_time", "id");
        if (ownedJobIds.isEmpty()) query.eq("1", 0);
        else query.in("job_id", ownedJobIds);
        IPage<AnalysisResult> pageResult = analysisMapper.selectPage(request, query);
        Map<String, Object> data = new HashMap<>();
        data.put("list", toAnalysisList(pageResult.getRecords()));
        data.put("total", pageResult.getTotal());
        return Result.success(data);
    }

    private long normalizePage(long page) {
        return Math.max(1, page);
    }

    private long normalizeSize(long size) {
        return Math.min(100, Math.max(1, size));
    }

    public Result<Map<String, Object>> getAnalysisDetailForAdmin(Long analysisId) {
        AnalysisResult ar = analysisMapper.findById(analysisId).orElse(null);
        if (ar == null) return Result.error("分析记录不存在");
        Map<String, Object> map = new HashMap<>();
        map.put("id", ar.getId());
        map.put("resumeId", ar.getResumeId());
        map.put("jobId", ar.getJobId());
        Job job = ar.getJobId() != null ? getJobById(ar.getJobId()) : null;
        map.put("jobName", job != null ? job.getJobName() : null);
        map.put("summary", ar.getSummary());
        map.put("highlights", ar.getHighlights());
        map.put("score", ar.getScore());
        map.put("createTime", ar.getCreateTime());
        map.put("skillScore", ar.getSkillScore());
        map.put("experienceScore", ar.getExperienceScore());
        map.put("structureScore", ar.getStructureScore());
        map.put("expressionScore", ar.getExpressionScore());
        map.put("completenessScore", ar.getCompletenessScore());
        try {
            if (ar.getSuggestions() != null && !ar.getSuggestions().isBlank()) {
                map.put("suggestions", new ObjectMapper().readTree(ar.getSuggestions()));
            } else {
                map.put("suggestions", null);
            }
        } catch (Exception e) {
            map.put("suggestions", null);
        }
        if (ar.getResumeId() != null) {
            Resume r = resumeMapper.findById(ar.getResumeId()).orElse(null);
            if (r != null && r.getUserId() != null) {
                map.put("userId", r.getUserId());
                User u = userMapper.findById(r.getUserId()).orElse(null);
                if (u != null) {
                    map.put("username", u.getUsername() != null && !u.getUsername().isBlank() ? u.getUsername() : (u.getPhone() != null ? u.getPhone() : u.getEmail()));
                }
            }
        }
        return Result.success(map);
    }

    public Result<Map<String, Object>> getAnalysisDetailForAdmin(Long analysisId, User currentUser) {
        AnalysisResult ar = analysisMapper.findById(analysisId).orElse(null);
        if (ar == null) return Result.error("分析记录不存在");
        if (!canAccessAnalysis(ar, currentUser)) return Result.error("无权访问该分析记录");
        return getAnalysisDetailForAdmin(analysisId);
    }

    public List<Long> listOwnedJobIds(Long adminId) {
        if (adminId == null) return List.of();
        return jobMapper.findByOwnerId(adminId).stream().map(Job::getId).filter(java.util.Objects::nonNull).toList();
    }

    public Result<Map<String, Object>> getStats() {
        Map<String, Object> map = new HashMap<>();
        map.put("userCount", userMapper.selectCount(null));
        map.put("companyCount", companyInfoMapper.count());
        map.put("jobCount", jobMapper.selectCount(null));
        map.put("resumeCount", resumeMapper.selectCount(null));
        map.put("matchCount", matchResultMapper.selectCount(null));
        return Result.success(map);
    }

    public Result<Map<String, Object>> pageUsers(long page, long size) {
        Page<User> p = new Page<>(page, size);
        IPage<User> result = userMapper.selectPage(p, null);
        List<User> list = result.getRecords().stream().peek(u -> u.setPassword(null)).toList();
        Map<String, Object> data = new HashMap<>();
        data.put("list", list);
        data.put("total", result.getTotal());
        return Result.success(data);
    }

    public Result<Map<String, Object>> pageJobs(long page, long size) {
        Page<Job> p = new Page<>(page, size);
        IPage<Job> result = jobMapper.selectPage(p, null);
        Map<String, Object> data = new HashMap<>();
        data.put("list", result.getRecords());
        data.put("total", result.getTotal());
        return Result.success(data);
    }

    public Result<Map<String, Object>> pageJobsForAdmin(User currentUser, long page, long size) {
        if (currentUser == null) return Result.error("请先登录");
        String role = normalizeRole(currentUser.getRole());
        if (isSystemAdmin(role)) {
            return pageJobs(page, size);
        }
        if (!isEnterpriseAdmin(role)) return Result.error("无权限访问岗位管理");
        Page<Job> p = new Page<>(page, size);
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Job> qw = new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
        qw.eq("owner_id", currentUser.getId());
        IPage<Job> result = jobMapper.selectPage(p, qw);
        Map<String, Object> data = new HashMap<>();
        data.put("list", result.getRecords());
        data.put("total", result.getTotal());
        return Result.success(data);
    }

    public Result<Map<String, Object>> maintenanceStatus(Long userId) {
        Optional<Result<Map<String, Object>>> guard = requireSystemAdmin(userId);
        if (guard.isPresent()) return guard.get();
        return Result.success(buildMaintenanceSnapshot());
    }

    public Result<Map<String, Object>> maintenance(Long userId) {
        Optional<Result<Map<String, Object>>> guard = requireSystemAdmin(userId);
        if (guard.isPresent()) return guard.get();

        List<Map<String, Object>> actions = new ArrayList<>();
        actions.add(refreshJobCacheAction());
        actions.add(rebuildUnreadCacheAction());
        actions.add(ensureVectorIndexAction());

        Map<String, Object> data = buildMaintenanceSnapshot();
        data.put("actions", actions);
        data.put("finishedAt", LocalDateTime.now().toString());
        data.put("safetyLevel", "safe");
        data.put("safetyNote", "本次维护不删除数据、不重建业务记录、不修改用户资料，只刷新缓存并执行一致性巡检。");
        return Result.success(data);
    }

    public Result<Map<String, Object>> confirmMaintenanceIssue(Long userId, Map<String, Object> body) {
        Optional<Result<Map<String, Object>>> guard = requireSystemAdmin(userId);
        if (guard.isPresent()) return guard.get();
        String key = body == null || body.get("key") == null ? "" : String.valueOf(body.get("key")).trim();
        Long requestedCount = parseLong(body == null ? null : body.get("issueCount"));
        if (key.isBlank() || requestedCount == null || requestedCount <= 0) {
            return Result.error("请选择需要确认的巡检项");
        }

        Map<String, Object> current = buildConsistencyItems().stream()
                .filter(item -> key.equals(item.get("key")))
                .findFirst()
                .orElse(null);
        if (current == null) return Result.error("巡检项不存在");
        Long currentCount = parseLong(current.get("issueCount"));
        if (currentCount == null || currentCount <= 0) return Result.error("当前巡检项没有需要确认的问题");
        if (!currentCount.equals(requestedCount)) return Result.error("巡检结果已变化，请刷新后再确认");

        MaintenanceConfirmation confirmation = new MaintenanceConfirmation();
        confirmation.setItemKey(key);
        confirmation.setLabel(String.valueOf(current.get("label")));
        confirmation.setIssueCount(currentCount);
        confirmation.setConfirmedBy(userId);
        confirmation.setConfirmedAt(LocalDateTime.now());
        confirmation.setNote(body.get("note") == null ? "已人工核对，后续按业务规则处理。" : String.valueOf(body.get("note")));
        maintenanceConfirmationMapper.save(confirmation);

        Map<String, Object> data = buildMaintenanceSnapshot();
        data.put("confirmedItem", key);
        return Result.success(data);
    }

    private Optional<Result<Map<String, Object>>> requireSystemAdmin(Long userId) {
        if (userId == null) return Optional.of(Result.error("请先登录"));
        User user = userMapper.findById(userId).orElse(null);
        if (user == null) return Optional.of(Result.error("用户不存在"));
        if (!isSystemAdmin(normalizeRole(user.getRole()))) return Optional.of(Result.error("无权限执行系统维护"));
        return Optional.empty();
    }

    private Map<String, Object> buildMaintenanceSnapshot() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("summary", buildMaintenanceSummary());
        data.put("components", buildMaintenanceComponents());
        data.put("consistency", buildConsistencyItems());
        data.put("lastCheckedAt", LocalDateTime.now().toString());
        data.put("safetyLevel", "safe");
        data.put("safetyNote", "巡检只读取统计信息；维护只刷新缓存与检查索引，不执行删除、修复或批量改写。");
        return data;
    }

    private Map<String, Object> buildMaintenanceSummary() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("userCount", userMapper.count());
        summary.put("jobCount", jobMapper.count());
        summary.put("resumeCount", resumeMapper.count());
        summary.put("analysisCount", analysisMapper.count());
        summary.put("matchCount", matchResultMapper.count());
        summary.put("messageCount", messageMapper.count());
        summary.put("knowledgeDocCount", knowledgeDocMapper.count());
        summary.put("knowledgeChunkCount", knowledgeChunkMapper.count());
        return summary;
    }

    private List<Map<String, Object>> buildMaintenanceComponents() {
        List<Map<String, Object>> components = new ArrayList<>();
        components.add(component("数据库", "healthy", "核心业务表统计查询正常"));
        components.add(redisComponent());
        boolean vectorAvailable = knowledgeVectorStore.isAvailable();
        components.add(component("知识库向量索引", vectorAvailable ? "healthy" : "warning",
                vectorAvailable ? "Redis Stack 向量连接可用，维护时会检查索引是否存在" : "Redis Stack 向量连接不可用，知识库问答会回退或受限"));
        return components;
    }

    private Map<String, Object> redisComponent() {
        String key = "maintenance:health";
        try {
            cacheService.set(key, "ok", 30);
            String value = cacheService.get(key, String.class);
            cacheService.delete(key);
            boolean ok = "ok".equals(value);
            return component("Redis 缓存", ok ? "healthy" : "warning", ok ? "缓存读写正常" : "缓存写入后读取结果异常");
        } catch (Exception e) {
            return component("Redis 缓存", "warning", "缓存不可用或连接异常：" + safeMessage(e));
        }
    }

    private List<Map<String, Object>> buildConsistencyItems() {
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(consistencyItem("resumeOwner", "简历所属用户", "检查简历是否引用不存在的用户", countSafely(resumeMapper::countWithoutExistingUser)));
        items.add(consistencyItem("jobOwner", "岗位发布者", "检查岗位是否引用不存在的管理员账号", countSafely(jobMapper::countWithoutExistingOwner)));
        items.add(consistencyItem("analysisResume", "分析关联简历", "检查分析记录是否引用不存在的简历", countSafely(analysisMapper::countWithoutExistingResume)));
        items.add(consistencyItem("analysisJob", "分析关联岗位", "检查分析记录是否引用不存在的岗位", countSafely(analysisMapper::countWithoutExistingJob)));
        items.add(consistencyItem("matchResume", "匹配关联简历", "检查匹配记录是否引用不存在的简历", countSafely(matchResultMapper::countWithoutExistingResume)));
        items.add(consistencyItem("matchJob", "匹配关联岗位", "检查匹配记录是否引用不存在的岗位", countSafely(matchResultMapper::countWithoutExistingJob)));
        items.add(consistencyItem("knowledgeOwner", "知识库所属用户", "检查知识库文档是否引用不存在的用户", countSafely(knowledgeDocMapper::countWithoutExistingUser)));
        items.add(consistencyItem("knowledgeChunkDoc", "知识库分块文档", "检查知识库分块是否引用不存在的文档", countSafely(knowledgeChunkMapper::countWithoutExistingDoc)));
        items.add(consistencyItem("messageSender", "消息发送方", "检查消息是否引用不存在的发送方", countSafely(messageMapper::countWithoutExistingSender)));
        items.add(consistencyItem("messageReceiver", "消息接收方", "检查消息是否引用不存在的接收方", countSafely(messageMapper::countWithoutExistingReceiver)));
        return items;
    }

    private Map<String, Object> refreshJobCacheAction() {
        try {
            cacheService.delete(CACHE_JOB_LIST);
            List<Job> jobs = jobMapper.findAll();
            cacheService.set(CACHE_JOB_LIST, jobs);
            for (Job job : jobs) {
                if (job.getId() != null) {
                    cacheService.delete(CACHE_JOB_ID_PREFIX + job.getId());
                    cacheService.set(CACHE_JOB_ID_PREFIX + job.getId(), job);
                }
            }
            return action("岗位缓存刷新", "done", "已刷新岗位列表与 " + jobs.size() + " 个岗位详情缓存");
        } catch (Exception e) {
            return action("岗位缓存刷新", "warning", "缓存刷新未完成：" + safeMessage(e));
        }
    }

    private Map<String, Object> rebuildUnreadCacheAction() {
        try {
            List<User> users = userMapper.findAll();
            for (User user : users) {
                if (user.getId() != null) {
                    cacheService.setUnreadCount(user.getId(), 0L);
                }
            }
            return action("未读消息缓存重算", "done", "已为 " + users.size() + " 个账号重算未读消息数");
        } catch (Exception e) {
            return action("未读消息缓存重算", "warning", "未读缓存重算未完成：" + safeMessage(e));
        }
    }

    private Map<String, Object> ensureVectorIndexAction() {
        if (!knowledgeVectorStore.isAvailable()) {
            return action("知识库向量索引检查", "warning", "Redis Stack 向量连接不可用，未执行索引检查");
        }
        try {
            knowledgeVectorStore.ensureIndex();
            return action("知识库向量索引检查", "done", "已检查知识库向量索引，缺失时自动创建空索引");
        } catch (Exception e) {
            return action("知识库向量索引检查", "warning", "索引检查未完成：" + safeMessage(e));
        }
    }

    private Map<String, Object> component(String name, String status, String detail) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("status", status);
        item.put("detail", detail);
        return item;
    }

    private Map<String, Object> consistencyItem(String key, String label, String detail, Long issueCount) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("key", key);
        item.put("label", label);
        item.put("detail", detail);
        item.put("issueCount", issueCount);
        item.put("confirmationScope", "确认对象是“" + label + "”中引用目标已经不存在的记录。");
        item.put("confirmationMeaning", "确认只代表管理员已人工核对并知悉该问题，不会自动删除、修复或改写任何业务数据。");
        if (issueCount == null) {
            item.put("status", "warning");
            item.put("severity", "warning");
            item.put("message", "巡检查询未完成");
        } else if (issueCount > 0) {
            item.put("status", "warning");
            item.put("severity", "warning");
            item.put("message", "发现 " + issueCount + " 条需人工确认的数据引用");
            fillConfirmation(item, key, issueCount);
        } else {
            item.put("status", "healthy");
            item.put("severity", "healthy");
            item.put("message", "未发现异常引用");
            item.put("confirmed", false);
        }
        return item;
    }

    private void fillConfirmation(Map<String, Object> item, String key, Long issueCount) {
        MaintenanceConfirmation confirmation = maintenanceConfirmationMapper.findTopByItemKeyOrderByConfirmedAtDesc(key).orElse(null);
        boolean confirmed = confirmation != null && issueCount.equals(confirmation.getIssueCount());
        item.put("confirmed", confirmed);
        if (confirmation != null) {
            item.put("lastConfirmedAt", confirmation.getConfirmedAt() == null ? null : confirmation.getConfirmedAt().toString());
            item.put("lastConfirmedBy", confirmation.getConfirmedBy());
            item.put("lastConfirmedCount", confirmation.getIssueCount());
            item.put("confirmationNote", confirmation.getNote());
        }
        if (confirmed) {
            item.put("message", "已人工确认 " + issueCount + " 条数据引用，数据仍未被自动修改");
        }
    }

    private Map<String, Object> action(String label, String status, String detail) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("label", label);
        item.put("status", status);
        item.put("detail", detail);
        item.put("time", LocalDateTime.now().toString());
        return item;
    }

    private Long countSafely(Supplier<Long> supplier) {
        try {
            return supplier.get();
        } catch (Exception e) {
            return null;
        }
    }

    private Long parseLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception e) {
            return null;
        }
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) return e.getClass().getSimpleName();
        return message.length() > 120 ? message.substring(0, 120) + "..." : message;
    }

    private List<AnalysisListItemDTO> toAnalysisList(List<AnalysisResult> source) {
        List<AnalysisListItemDTO> list = new ArrayList<>();
        for (AnalysisResult ar : source) {
            AnalysisListItemDTO dto = new AnalysisListItemDTO();
            dto.setId(ar.getId());
            dto.setResumeId(ar.getResumeId());
            dto.setJobId(ar.getJobId());
            if (ar.getJobId() != null) {
                Job job = getJobById(ar.getJobId());
                if (job != null) dto.setJobName(job.getJobName());
            }
            dto.setScore(ar.getScore());
            dto.setSummary(ar.getSummary());
            dto.setCreateTime(ar.getCreateTime());
            if (ar.getResumeId() != null) {
                Resume r = resumeMapper.findById(ar.getResumeId()).orElse(null);
                if (r != null && r.getUserId() != null) {
                    dto.setUserId(r.getUserId());
                    User u = userMapper.findById(r.getUserId()).orElse(null);
                    if (u != null) {
                        dto.setUsername(u.getUsername() != null && !u.getUsername().isBlank() ? u.getUsername() : (u.getPhone() != null ? u.getPhone() : u.getEmail()));
                    }
                }
            }
            list.add(dto);
        }
        return list;
    }

    private boolean canAccessAnalysis(AnalysisResult ar, User currentUser) {
        if (currentUser == null) return false;
        String role = normalizeRole(currentUser.getRole());
        if (isSystemAdmin(role)) return true;
        if (!isEnterpriseAdmin(role)) return true;
        Long jobId = ar.getJobId();
        if (jobId == null) return false;
        Job job = getJobById(jobId);
        return job != null && currentUser.getId() != null && currentUser.getId().equals(job.getOwnerId());
    }

    private String normalizeRole(String role) {
        return role == null ? "user" : role.trim().toLowerCase();
    }

    private boolean isSystemAdmin(String role) {
        return "system_admin".equals(role) || "admin".equals(role);
    }

    private boolean isEnterpriseAdmin(String role) {
        return "enterprise_admin".equals(role);
    }
}
