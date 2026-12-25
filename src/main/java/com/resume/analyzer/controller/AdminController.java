package com.resume.analyzer.controller;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.dto.AnalysisListItemDTO;
import com.resume.analyzer.dto.SendMessageDTO;
import com.resume.analyzer.dto.UpdateProfileDTO;
import com.resume.analyzer.entity.Job;
import com.resume.analyzer.entity.Message;
import com.resume.analyzer.entity.User;
import com.resume.analyzer.service.AdminService;
import com.resume.analyzer.service.MessageService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminService adminService;
    private final MessageService messageService;

    public AdminController(AdminService adminService, MessageService messageService) {
        this.adminService = adminService;
        this.messageService = messageService;
    }

    @GetMapping("/users")
    public Result<List<User>> listUsers() {
        return adminService.listUsers();
    }

    @GetMapping("/users/page")
    public Result<Map<String, Object>> pageUsers(@RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "10") long size) {
        return adminService.pageUsers(page, size);
    }

    @PutMapping("/users/{id}")
    public Result<User> updateUser(@PathVariable Long id, @RequestBody UpdateProfileDTO dto) {
        return adminService.updateUser(id, dto);
    }

    @DeleteMapping("/users/{id}")
    public Result<Void> deleteUser(@PathVariable Long id) {
        return adminService.deleteUser(id);
    }

    @GetMapping("/jobs")
    public Result<List<Job>> listJobs(@RequestParam Long userId) {
        return adminService.listJobsForAdmin(adminService.getUserById(userId));
    }

    @GetMapping("/jobs/page")
    public Result<Map<String, Object>> pageJobs(@RequestParam Long userId, @RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "10") long size) {
        return adminService.pageJobsForAdmin(adminService.getUserById(userId), page, size);
    }

    @PostMapping("/jobs")
    public Result<Job> createJob(@RequestBody Job job, @RequestParam Long userId) {
        return adminService.createJob(job, adminService.getUserById(userId));
    }

    @PutMapping("/jobs/{id}")
    public Result<Job> updateJob(@PathVariable Long id, @RequestBody Job job, @RequestParam Long userId) {
        return adminService.updateJob(id, job, adminService.getUserById(userId));
    }

    @DeleteMapping("/jobs/{id}")
    public Result<Void> deleteJob(@PathVariable Long id, @RequestParam Long userId) {
        return adminService.deleteJob(id, adminService.getUserById(userId));
    }

    @GetMapping("/analysis")
    public Result<List<AnalysisListItemDTO>> listAnalysis(@RequestParam Long userId) {
        return adminService.listAnalysisForAdmin(adminService.getUserById(userId));
    }

    @GetMapping("/analysis/page")
    public Result<Map<String, Object>> pageAnalysis(@RequestParam Long userId, @RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "10") long size) {
        return adminService.pageAnalysisForAdmin(adminService.getUserById(userId), page, size);
    }

    @GetMapping("/analysis/{id}")
    public Result<java.util.Map<String, Object>> getAnalysisDetail(@PathVariable Long id, @RequestParam Long userId) {
        return adminService.getAnalysisDetailForAdmin(id, adminService.getUserById(userId));
    }

    @GetMapping("/stats")
    public Result<Map<String, Object>> getStats() {
        return adminService.getStats();
    }

    @GetMapping("/maintenance/status")
    public Result<Map<String, Object>> maintenanceStatus(@RequestParam Long userId) {
        return adminService.maintenanceStatus(userId);
    }

    @PostMapping("/maintenance")
    public Result<Map<String, Object>> maintenance(@RequestParam Long userId) {
        return adminService.maintenance(userId);
    }

    @PostMapping("/maintenance/confirm")
    public Result<Map<String, Object>> confirmMaintenanceIssue(@RequestParam Long userId, @RequestBody Map<String, Object> body) {
        return adminService.confirmMaintenanceIssue(userId, body);
    }

    @PostMapping("/messages")
    public Result<Message> sendMessage(@RequestParam Long senderId, @RequestBody SendMessageDTO dto) {
        return messageService.sendFromAdmin(senderId, dto);
    }

    @GetMapping("/messages")
    public Result<List<Message>> listSentMessages(@RequestParam Long senderId) {
        return messageService.listSentByAdmin(senderId);
    }

    @GetMapping("/messages/inquiries")
    public Result<List<Message>> listInquiries(@RequestParam Long adminId) {
        return messageService.listInquiriesForAdmin(adminId);
    }

    @GetMapping("/messages/inquiries/unread-count")
    public Result<Long> getInquiryUnreadCount(@RequestParam Long adminId) {
        return messageService.getAdminInquiryUnreadCount(adminId);
    }

    @PostMapping("/messages/inquiry/{id}/reply")
    public Result<Message> replyToInquiry(@PathVariable Long id, @RequestParam Long adminId, @RequestBody Map<String, String> body) {
        String content = body != null && body.containsKey("content") ? body.get("content") : "";
        return messageService.adminReplyToInquiry(adminId, id, content);
    }

    @DeleteMapping("/messages/{id}")
    public Result<Void> deleteMessage(@PathVariable Long id, @RequestParam Long adminId) {
        return messageService.deleteForAdmin(id, adminId);
    }
}
