package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.SendInquiryDTO;
import com.resume.analyzer.dto.SendMessageDTO;
import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.Message;
import com.resume.analyzer.entity.User;
import com.resume.analyzer.mapper.MessageMapper;
import com.resume.analyzer.mapper.ResumeMapper;
import com.resume.analyzer.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class MessageService {

    private final MessageMapper messageMapper;
    private final ResumeMapper resumeMapper;
    private final UserMapper userMapper;
    private final CacheService cacheService;
    private final AdminService adminService;

    public MessageService(MessageMapper messageMapper, ResumeMapper resumeMapper, UserMapper userMapper, CacheService cacheService, AdminService adminService) {
        this.messageMapper = messageMapper;
        this.resumeMapper = resumeMapper;
        this.userMapper = userMapper;
        this.cacheService = cacheService;
        this.adminService = adminService;
    }

    public Result<List<Message>> listReceivedByUser(Long userId) {
        if (userId == null) return Result.error("请先登录");
        return Result.success(messageMapper.findVisibleByReceiverIdOrderByCreateTimeDesc(userId));
    }

    public Result<Message> acceptInvitation(Long messageId, Long userId) {
        if (userId == null) return Result.error("请先登录");
        Message msg = messageMapper.findById(messageId).orElse(null);
        if (msg == null) return Result.error("消息不存在");
        if (!msg.getReceiverId().equals(userId)) return Result.error("无权操作该消息");
        if ("accepted".equalsIgnoreCase(msg.getStatus())) return Result.success(msg);
        msg.setStatus("accepted");
        messageMapper.save(msg);
        return Result.success(msg);
    }

    public Result<Message> declineInvitation(Long messageId, Long userId) {
        if (userId == null) return Result.error("请先登录");
        Message msg = messageMapper.findById(messageId).orElse(null);
        if (msg == null) return Result.error("消息不存在");
        if (!msg.getReceiverId().equals(userId)) return Result.error("无权操作该消息");
        msg.setStatus("declined");
        messageMapper.save(msg);
        return Result.success(msg);
    }

    public Result<Message> sendFromAdmin(Long adminId, SendMessageDTO dto) {
        if (adminId == null) return Result.error("请先登录");
        User admin = userMapper.findById(adminId).orElse(null);
        String role = admin == null || admin.getRole() == null ? "user" : admin.getRole().trim().toLowerCase();
        if (admin == null || !("enterprise_admin".equals(role) || "admin".equals(role))) {
            return Result.error("仅企业管理员可发送通知");
        }

        Long receiverId = dto.getReceiverId();
        if (receiverId == null && dto.getResumeId() != null) {
            com.resume.analyzer.entity.Resume resume = resumeMapper.findById(dto.getResumeId()).orElse(null);
            if (resume != null) receiverId = resume.getUserId();
        }
        if (receiverId == null) return Result.error("请选择接收用户");
        User receiver = userMapper.findById(receiverId).orElse(null);
        if (receiver == null) return Result.error("接收用户不存在");
        if (receiver.getId().equals(adminId)) return Result.error("不能给自己发消息");
        String title = dto.getTitle() != null ? dto.getTitle().trim() : "";
        String content = dto.getContent() != null ? dto.getContent().trim() : "";
        if (title.isEmpty()) return Result.error("请输入通知标题");
        Message msg = new Message();
        msg.setSenderId(adminId);
        msg.setReceiverId(receiverId);
        msg.setTitle(title);
        msg.setContent(content);
        msg.setJobId(dto.getJobId());
        msg.setResumeId(dto.getResumeId());
        msg.setType("interview");
        msg.setStatus("pending");
        msg.setCreateTime(LocalDateTime.now());
        messageMapper.save(msg);
        cacheService.incrementUnreadCount(receiverId);
        return Result.success(msg);
    }

    public Result<List<Message>> listSentByAdmin(Long adminId) {
        if (adminId == null) return Result.error("请先登录");
        User admin = userMapper.findById(adminId).orElse(null);
        String role = admin == null || admin.getRole() == null ? "user" : admin.getRole().trim().toLowerCase();
        if (admin == null || !("enterprise_admin".equals(role) || "admin".equals(role))) {
            return Result.error("仅企业管理员可查看消息");
        }
        List<Long> ownedJobIds = adminService.listOwnedJobIds(adminId);
        if (ownedJobIds.isEmpty()) return Result.success(List.of());
        return Result.success(messageMapper.findAll().stream()
                .filter(m -> m.getSenderId() != null && m.getSenderId().equals(adminId))
                .filter(m -> !Boolean.TRUE.equals(m.getSenderDeleted()))
                .filter(m -> m.getJobId() == null || ownedJobIds.contains(m.getJobId()))
                .toList());
    }

    public Result<Message> userSendInquiry(Long userId, SendInquiryDTO dto) {
        if (userId == null) return Result.error("请先登录");
        User user = userMapper.findById(userId).orElse(null);
        if (user == null) return Result.error("用户不存在");
        Long jobId = dto.getJobId();
        if (jobId == null) return Result.error("请先选择咨询的岗位");
        Job job = adminService.getJobById(jobId);
        if (job == null) return Result.error("咨询岗位不存在");
        if (job.getOwnerId() == null) return Result.error("该岗位暂未绑定管理员");
        User admin = userMapper.findById(job.getOwnerId()).orElse(null);
        if (admin == null) return Result.error("岗位所属管理员不存在");
        String role = admin.getRole() == null ? "user" : admin.getRole().trim().toLowerCase();
        if (!("enterprise_admin".equals(role) || "system_admin".equals(role) || "admin".equals(role))) {
            return Result.error("岗位所属账号不是管理员");
        }
        String title = dto.getTitle() != null ? dto.getTitle().trim() : "岗位咨询";
        if (title.isEmpty()) title = "岗位咨询";
        String content = dto.getContent() != null ? dto.getContent().trim() : "";
        content = "[岗位ID: " + dto.getJobId() + "]\n" + content;
        Message msg = new Message();
        msg.setSenderId(userId);
        msg.setReceiverId(admin.getId());
        msg.setJobId(dto.getJobId());
        msg.setTitle(title);
        msg.setContent(content);
        msg.setType("inquiry");
        msg.setStatus("pending");
        msg.setCreateTime(LocalDateTime.now());
        messageMapper.save(msg);
        return Result.success(msg);
    }

    public Result<List<Message>> listMyInquiries(Long userId) {
        if (userId == null) return Result.error("请先登录");
        return Result.success(messageMapper.findVisibleBySenderIdAndTypeOrderByCreateTimeDesc(userId, "inquiry"));
    }

    public Result<List<Message>> listInquiriesForAdmin(Long adminId) {
        if (adminId == null) return Result.error("请先登录");
        User admin = userMapper.findById(adminId).orElse(null);
        String role = admin == null || admin.getRole() == null ? "user" : admin.getRole().trim().toLowerCase();
        if (admin == null || !("enterprise_admin".equals(role) || "admin".equals(role))) {
            return Result.error("仅企业管理员可查看咨询");
        }
        List<Long> ownedJobIds = adminService.listOwnedJobIds(adminId);
        if (ownedJobIds.isEmpty()) return Result.success(List.of());
        return Result.success(messageMapper.findAll().stream()
                .filter(m -> m.getReceiverId() != null && m.getReceiverId().equals(adminId))
                .filter(m -> !Boolean.TRUE.equals(m.getReceiverDeleted()))
                .filter(m -> m.getType() != null && m.getType().equalsIgnoreCase("inquiry"))
                .filter(m -> m.getJobId() != null && ownedJobIds.contains(m.getJobId()))
                .sorted((a, b) -> b.getCreateTime().compareTo(a.getCreateTime()))
                .toList());
    }

    public Result<Message> adminReplyToInquiry(Long adminId, Long inquiryMessageId, String content) {
        if (adminId == null) return Result.error("请先登录");
        Message inquiry = messageMapper.findById(inquiryMessageId).orElse(null);
        if (inquiry == null) return Result.error("咨询记录不存在");
        if (!"inquiry".equalsIgnoreCase(inquiry.getType())) return Result.error("该消息不是咨询");
        if (!inquiry.getReceiverId().equals(adminId)) return Result.error("无权回复该咨询");
        String replyContent = content != null ? content.trim() : "";
        Message reply = new Message();
        reply.setSenderId(adminId);
        reply.setReceiverId(inquiry.getSenderId());
        reply.setJobId(inquiry.getJobId());
        reply.setTitle("回复： " + (inquiry.getTitle() != null ? inquiry.getTitle() : "您的咨询"));
        reply.setContent(replyContent);
        reply.setType("inquiry_reply");
        reply.setStatus("accepted");
        reply.setCreateTime(LocalDateTime.now());
        messageMapper.save(reply);
        inquiry.setStatus("replied");
        messageMapper.save(inquiry);
        cacheService.incrementUnreadCount(inquiry.getSenderId());
        return Result.success(reply);
    }

    public Result<Long> getUnreadCount(Long userId) {
        if (userId == null) return Result.error("请先登录");
        Long cached = cacheService.getUnreadCount(userId);
        if (cached != null) return Result.success(cached);
        cacheService.setUnreadCount(userId, 0L);
        return Result.success(0L);
    }

    public Result<Void> markMessagesRead(Long userId) {
        if (userId == null) return Result.error("请先登录");
        cacheService.setUnreadCount(userId, 0L);
        return Result.success(null);
    }

    public Result<Long> getAdminInquiryUnreadCount(Long adminId) {
        if (adminId == null) return Result.success(0L);
        long count = messageMapper.countVisibleByReceiverIdAndTypeAndStatus(adminId, "inquiry", "pending");
        return Result.success(count);
    }

    public Result<Void> deleteForUser(Long messageId, Long userId) {
        if (userId == null) return Result.error("请先登录");
        return deleteForParticipant(messageId, userId);
    }

    public Result<Void> deleteForAdmin(Long messageId, Long adminId) {
        if (adminId == null) return Result.error("请先登录");
        User admin = userMapper.findById(adminId).orElse(null);
        String role = admin == null || admin.getRole() == null ? "user" : admin.getRole().trim().toLowerCase();
        if (admin == null || !("enterprise_admin".equals(role) || "admin".equals(role))) {
            return Result.error("仅企业管理员可删除消息");
        }
        return deleteForParticipant(messageId, adminId);
    }

    private Result<Void> deleteForParticipant(Long messageId, Long participantId) {
        if (messageId == null) return Result.error("消息不存在");
        Message msg = messageMapper.findById(messageId).orElse(null);
        if (msg == null) return Result.error("消息不存在");

        boolean asReceiver = msg.getReceiverId() != null && msg.getReceiverId().equals(participantId);
        boolean asSender = msg.getSenderId() != null && msg.getSenderId().equals(participantId);
        if (!asReceiver && !asSender) return Result.error("无权删除该消息");

        if (asReceiver) {
            msg.setReceiverDeleted(true);
            Long cached = cacheService.getUnreadCount(participantId);
            if (cached != null && cached > 0) {
                cacheService.setUnreadCount(participantId, Math.max(0L, cached - 1L));
            }
        }
        if (asSender) {
            msg.setSenderDeleted(true);
        }

        if (Boolean.TRUE.equals(msg.getReceiverDeleted()) && Boolean.TRUE.equals(msg.getSenderDeleted())) {
            messageMapper.delete(msg);
        } else {
            messageMapper.save(msg);
        }
        return Result.success(null);
    }
}
