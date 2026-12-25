package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.LoginDTO;
import com.resume.analyzer.dto.RegisterDTO;
import com.resume.analyzer.dto.UpdateProfileDTO;
import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.KnowledgeDoc;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.entity.User;
import com.resume.analyzer.mapper.AnalysisMapper;
import com.resume.analyzer.mapper.CompanyInfoMapper;
import com.resume.analyzer.mapper.JobMapper;
import com.resume.analyzer.mapper.KnowledgeChunkMapper;
import com.resume.analyzer.mapper.KnowledgeDocMapper;
import com.resume.analyzer.mapper.MatchResultMapper;
import com.resume.analyzer.mapper.MessageMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import com.resume.analyzer.mapper.UserMapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

@Service
public class UserService {

    private final UserMapper userMapper;
    private final CacheService cacheService;
    private final MinioService minioService;
    private final ResumeMapper resumeMapper;
    private final AnalysisMapper analysisMapper;
    private final MatchResultMapper matchResultMapper;
    private final JobMapper jobMapper;
    private final MessageMapper messageMapper;
    private final KnowledgeDocMapper knowledgeDocMapper;
    private final KnowledgeChunkMapper knowledgeChunkMapper;
    private final KnowledgeVectorStore knowledgeVectorStore;
    private final CompanyInfoMapper companyInfoMapper;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public UserService(
            UserMapper userMapper,
            CacheService cacheService,
            MinioService minioService,
            ResumeMapper resumeMapper,
            AnalysisMapper analysisMapper,
            MatchResultMapper matchResultMapper,
            JobMapper jobMapper,
            MessageMapper messageMapper,
            KnowledgeDocMapper knowledgeDocMapper,
            KnowledgeChunkMapper knowledgeChunkMapper,
            KnowledgeVectorStore knowledgeVectorStore,
            CompanyInfoMapper companyInfoMapper) {
        this.userMapper = userMapper;
        this.cacheService = cacheService;
        this.minioService = minioService;
        this.resumeMapper = resumeMapper;
        this.analysisMapper = analysisMapper;
        this.matchResultMapper = matchResultMapper;
        this.jobMapper = jobMapper;
        this.messageMapper = messageMapper;
        this.knowledgeDocMapper = knowledgeDocMapper;
        this.knowledgeChunkMapper = knowledgeChunkMapper;
        this.knowledgeVectorStore = knowledgeVectorStore;
        this.companyInfoMapper = companyInfoMapper;
    }

    private static final String SYSTEM_ADMIN_REGISTER_CODE = "SYS2026";
    private static final String ENTERPRISE_ADMIN_REGISTER_CODE = "ENT2026";

    // 注册：使用手机号、邮箱、密码；账号为手机号或邮箱
    public Result<User> register(RegisterDTO dto) {
        if (dto.getPhone() == null || dto.getPhone().trim().isEmpty()) {
            return Result.error("请输入手机号（账号）");
        }
        if (dto.getEmail() == null || dto.getEmail().trim().isEmpty()) {
            return Result.error("请输入邮箱");
        }
        if (dto.getPassword() == null || dto.getPassword().isEmpty()) {
            return Result.error("请输入密码");
        }
        String phone = dto.getPhone().trim();
        String email = dto.getEmail().trim();
        if (userMapper.findByPhone(phone) != null) {
            return Result.error("该手机号已注册");
        }
        if (userMapper.findByEmail(email) != null) {
            return Result.error("该邮箱已注册");
        }

        User user = new User();
        user.setPhone(phone);
        user.setEmail(email);
        user.setPassword(encoder.encode(dto.getPassword()));
        user.setUsername(dto.getUsername() != null && !dto.getUsername().isBlank() ? dto.getUsername().trim() : phone);
        String code = dto.getAdminCode() != null ? dto.getAdminCode().trim() : null;
        String requestRole = dto.getRole() != null ? dto.getRole().trim().toLowerCase() : "user";
        if ("system_admin".equals(requestRole)) {
            if (!SYSTEM_ADMIN_REGISTER_CODE.equalsIgnoreCase(code)) {
                return Result.error("机构授权码错误");
            }
            user.setRole("system_admin");
        } else if ("enterprise_admin".equals(requestRole)) {
            if (!ENTERPRISE_ADMIN_REGISTER_CODE.equalsIgnoreCase(code)) {
                return Result.error("机构授权码错误");
            }
            user.setRole("enterprise_admin");
        } else {
            user.setRole("user");
        }

        userMapper.save(user);
        user.setPassword(null);
        return Result.success(user);
    }

    // 登录：账号为邮箱或手机号 + 密码
    public Result<User> login(LoginDTO dto) {
        if (dto.getAccount() == null || dto.getAccount().trim().isEmpty()) {
            return Result.error("请输入邮箱或手机号");
        }
        if (dto.getPassword() == null || dto.getPassword().isEmpty()) {
            return Result.error("请输入密码");
        }
        String account = dto.getAccount().trim();
        User user = userMapper.findByPhone(account);
        if (user == null) {
            user = userMapper.findByEmail(account);
        }
        if (user == null) {
            return Result.error("用户不存在");
        }
        if (!encoder.matches(dto.getPassword(), user.getPassword())) {
            return Result.error("密码错误");
        }
        String actualRole = user.getRole() == null ? "user" : user.getRole().trim().toLowerCase();
        String requestRole = dto.getRole() != null ? dto.getRole().trim().toLowerCase() : "user";
        if (!actualRole.equals(requestRole)) {
            if ("user".equals(actualRole)) {
                return Result.error("该账号为普通用户，请使用普通用户入口登录");
            }
            if ("system_admin".equals(actualRole)) {
                return Result.error("该账号为系统管理员，请使用系统管理员入口登录");
            }
            if ("enterprise_admin".equals(actualRole)) {
                return Result.error("该账号为企业管理员，请使用企业管理员入口登录");
            }
            return Result.error("账号角色不匹配，请使用正确入口登录");
        }
        user.setPassword(null);
        return Result.success(user);
    }

    public Result<User> getById(Long id) {
        if (id == null) return Result.error("用户不存在");
        User user = cacheService.getUserInfo(id, User.class);
        if (user == null) {
            user = userMapper.findById(id).orElse(null);
            if (user == null) return Result.error("用户不存在");
            user.setPassword(null);
            cacheService.setUserInfo(id, user);
        }
        return Result.success(user);
    }

    public Result<User> updateProfile(Long id, UpdateProfileDTO dto) {
        User user = userMapper.findById(id).orElse(null);
        if (user == null) {
            return Result.error("用户不存在");
        }
        if (dto.getUsername() != null) {
            user.setUsername(dto.getUsername().trim().isBlank() ? null : dto.getUsername().trim());
        }
        if (dto.getPhone() != null) {
            String phone = dto.getPhone().trim();
            if (!phone.isEmpty()) {
                User byPhone = userMapper.findByPhone(phone);
                if (byPhone != null && !byPhone.getId().equals(id)) {
                    return Result.error("该手机号已被其他用户使用");
                }
                user.setPhone(phone);
            }
        }
        if (dto.getEmail() != null) {
            String email = dto.getEmail().trim();
            if (!email.isEmpty()) {
                User byEmail = userMapper.findByEmail(email);
                if (byEmail != null && !byEmail.getId().equals(id)) {
                    return Result.error("该邮箱已被其他用户使用");
                }
                user.setEmail(email);
            }
        }
        if (dto.getPassword() != null && !dto.getPassword().isBlank()) {
            user.setPassword(encoder.encode(dto.getPassword()));
        }
        userMapper.save(user);
        user.setPassword(null);
        cacheService.evictUserInfo(id);
        return Result.success(user);
    }

    /** 上传头像：仅允许本人上传，支持 jpg/png/gif/webp；优先存 MinIO，失败则落盘；用户信息缓存失效 */
    public Result<User> uploadAvatar(Long userId, MultipartFile file) {
        if (userId == null) return Result.error("请先登录");
        if (file == null || file.isEmpty()) return Result.error("请选择头像文件");
        User user = userMapper.findById(userId).orElse(null);
        if (user == null) return Result.error("用户不存在");
        String original = file.getOriginalFilename();
        if (original == null || original.isEmpty()) return Result.error("无效文件名");
        String ext = "";
        int i = original.lastIndexOf('.');
        if (i > 0) ext = original.substring(i).toLowerCase();
        if (!ext.matches("\\.(jpg|jpeg|png|gif|webp)")) return Result.error("仅支持 JPG、PNG、GIF、WEBP 格式");
        String filename = userId + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + ext;
        String objectKey = "avatars/" + filename;
        String oldAvatar = user.getAvatar();

        try {
            minioService.uploadFile(file, objectKey);
            if (oldAvatar != null && !oldAvatar.isEmpty()) {
                try {
                    minioService.deleteFile("avatars/" + oldAvatar);
                } catch (Exception ignored) { }
            }
        } catch (Exception e) {
            String dir = System.getProperty("user.dir") + "/uploads/avatars/";
            File dirFile = new File(dir);
            if (!dirFile.exists()) dirFile.mkdirs();
            String path = dir + filename;
            try {
                file.transferTo(new File(path));
            } catch (IOException io) {
                return Result.error("保存文件失败");
            }
        }

        user.setAvatar(filename);
        userMapper.save(user);
        user.setPassword(null);
        cacheService.evictUserInfo(userId);
        return Result.success(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public Result<Void> deleteAccount(Long userId) {
        if (userId == null) return Result.error("请先登录");
        User user = userMapper.findById(userId).orElse(null);
        if (user == null) return Result.error("用户不存在");
        String role = user.getRole() == null ? "user" : user.getRole().trim().toLowerCase();
        if ("system_admin".equals(role)) {
            return Result.error("系统管理员账号暂不支持自助注销");
        }
        if (!("user".equals(role) || "enterprise_admin".equals(role) || "admin".equals(role))) {
            return Result.error("当前账号角色不支持注销");
        }

        List<Resume> resumes = resumeMapper.findByUserIdOrderByUploadTimeDesc(userId);
        List<Long> resumeIds = resumes.stream().map(Resume::getId).filter(java.util.Objects::nonNull).toList();
        List<KnowledgeDoc> docs = knowledgeDocMapper.findByUserIdOrderByUploadTimeDesc(userId);
        List<Long> chunkIds = knowledgeChunkMapper.findAllIdsByUserId(userId);
        List<Job> ownedJobs = jobMapper.findByOwnerId(userId);
        List<Long> jobIds = ownedJobs.stream().map(Job::getId).filter(java.util.Objects::nonNull).toList();

        resumes.forEach(r -> deleteStoredFileQuietly(r.getFilePath()));
        docs.forEach(d -> deleteStoredFileQuietly(d.getFilePath()));
        deleteAvatarQuietly(user.getAvatar());

        if (!chunkIds.isEmpty()) {
            knowledgeVectorStore.deleteByChunkIds(chunkIds);
        }
        knowledgeChunkMapper.deleteByUserId(userId);
        knowledgeDocMapper.deleteByUserId(userId);

        if (!resumeIds.isEmpty()) {
            analysisMapper.deleteByResumeIdIn(resumeIds);
            matchResultMapper.deleteByResumeIdIn(resumeIds);
        }
        if (!jobIds.isEmpty()) {
            messageMapper.deleteByJobIdIn(jobIds);
            analysisMapper.deleteByJobIdIn(jobIds);
            matchResultMapper.deleteByJobIdIn(jobIds);
        }
        messageMapper.deleteBySenderIdOrReceiverId(userId, userId);
        resumeMapper.deleteByUserId(userId);
        companyInfoMapper.deleteByOwnerId(userId);
        if (!jobIds.isEmpty()) {
            jobMapper.deleteByOwnerId(userId);
        }

        cacheService.evictUserInfo(userId);
        cacheService.delete(CacheService.unreadCountKey(userId));
        cacheService.delete("job:list");
        jobIds.forEach(id -> {
            cacheService.delete("job:id:" + id);
            cacheService.deleteByPattern("match:*:" + id);
        });
        resumeIds.forEach(id -> cacheService.deleteByPattern("match:" + id + ":*"));

        userMapper.delete(user);
        return Result.success(null);
    }

    private void deleteAvatarQuietly(String avatar) {
        if (avatar == null || avatar.isBlank()) return;
        deleteStoredFileQuietly("avatars/" + avatar);
        deleteLocalUploadQuietly("uploads/avatars/" + avatar);
    }

    private void deleteStoredFileQuietly(String path) {
        if (path == null || path.isBlank()) return;
        if (path.startsWith("resume/") || path.startsWith("knowledge/") || path.startsWith("avatars/")) {
            try {
                minioService.deleteFile(path);
            } catch (Exception ignored) { }
            return;
        }
        deleteLocalUploadQuietly(path);
    }

    private void deleteLocalUploadQuietly(String path) {
        if (path == null || path.isBlank()) return;
        try {
            File file = new File(path);
            if (!file.isAbsolute()) {
                file = new File(System.getProperty("user.dir"), path);
            }
            File uploadsDir = new File(System.getProperty("user.dir"), "uploads").getCanonicalFile();
            File target = file.getCanonicalFile();
            if (target.getPath().startsWith(uploadsDir.getPath()) && target.isFile()) {
                target.delete();
            }
        } catch (Exception ignored) { }
    }
}
