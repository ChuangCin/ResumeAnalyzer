package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.ApplyResumeDTO;
import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.Message;
import com.resume.analyzer.entity.Resume;
import com.resume.analyzer.entity.User;
import com.resume.analyzer.mapper.MessageMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import com.resume.analyzer.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ResumeApplyService {

    private final ResumeMapper resumeMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final AdminService adminService;

    public ResumeApplyService(ResumeMapper resumeMapper, UserMapper userMapper, MessageMapper messageMapper, AdminService adminService) {
        this.resumeMapper = resumeMapper;
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.adminService = adminService;
    }

    public Result<Message> apply(Long userId, ApplyResumeDTO dto) {
        if (userId == null) return Result.error("请先登录");
        if (dto == null || dto.getResumeId() == null || dto.getJobId() == null) return Result.error("缺少简历或岗位信息");
        Resume resume = resumeMapper.findById(dto.getResumeId()).orElse(null);
        if (resume == null || !userId.equals(resume.getUserId())) return Result.error("简历不存在或无权操作");
        Job job = adminService.getJobById(dto.getJobId());
        if (job == null) return Result.error("岗位不存在");
        if (job.getOwnerId() == null) return Result.error("该岗位未绑定企业管理员");
        User admin = userMapper.findById(job.getOwnerId()).orElse(null);
        if (admin == null) return Result.error("岗位所属管理员不存在");
        String title = resume.getFileName() != null ? "投递简历：" + resume.getFileName() : "投递简历";
        String content = "用户投递了简历，请查看简历记录。\n[简历ID: " + resume.getId() + "]\n[岗位ID: " + job.getId() + "]";
        Message msg = new Message();
        msg.setSenderId(userId);
        msg.setReceiverId(admin.getId());
        msg.setResumeId(resume.getId());
        msg.setJobId(job.getId());
        msg.setTitle(title);
        msg.setContent(content);
        msg.setType("resume_apply");
        msg.setStatus("pending");
        msg.setCreateTime(LocalDateTime.now());
        messageMapper.save(msg);
        return Result.success(msg);
    }

    public Result<List<Message>> listForAdmin(Long adminId) {
        if (adminId == null) return Result.error("请先登录");
        List<Long> ownedJobs = adminService.listOwnedJobIds(adminId);
        if (ownedJobs.isEmpty()) return Result.success(List.of());
        return Result.success(messageMapper.findAll().stream()
                .filter(m -> adminId.equals(m.getReceiverId()))
                .filter(m -> "resume_apply".equalsIgnoreCase(m.getType()))
                .filter(m -> m.getJobId() != null && ownedJobs.contains(m.getJobId()))
                .sorted((a, b) -> b.getCreateTime().compareTo(a.getCreateTime()))
                .toList());
    }

    public Result<Map<String, Object>> pageForAdmin(Long adminId, long page, long size) {
        List<Message> list = listForAdmin(adminId).getData();
        int from = (int) Math.max(0, (page - 1) * size);
        int to = Math.min(list.size(), from + (int) size);
        List<Message> slice = from >= list.size() ? List.of() : list.subList(from, to);
        Map<String, Object> data = new HashMap<>();
        data.put("list", slice);
        data.put("total", list.size());
        return Result.success(data);
    }

    public Result<List<Message>> listByResume(Long resumeId, Long userId) {
        if (resumeId == null || userId == null) return Result.error("参数错误");
        Resume resume = resumeMapper.findById(resumeId).orElse(null);
        if (resume == null || !userId.equals(resume.getUserId())) return Result.error("无权访问");
        return Result.success(messageMapper.findBySenderIdAndResumeIdOrderByCreateTimeDesc(userId, resumeId));
    }
}
