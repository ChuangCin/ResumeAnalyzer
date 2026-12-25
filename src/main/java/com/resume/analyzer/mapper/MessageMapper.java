package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.Message;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MessageMapper extends BaseMapperPlus<Message> {

    default List<Message> findByReceiverIdOrderByCreateTimeDesc(Long receiverId) {
        return selectList(new QueryWrapper<Message>().eq("receiver_id", receiverId).orderByDesc("create_time"));
    }

    default List<Message> findVisibleByReceiverIdOrderByCreateTimeDesc(Long receiverId) {
        return selectList(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId)
                .and(q -> q.isNull("receiver_deleted").or().eq("receiver_deleted", false))
                .orderByDesc("create_time"));
    }

    default List<Message> findBySenderIdOrderByCreateTimeDesc(Long senderId) {
        return selectList(new QueryWrapper<Message>().eq("sender_id", senderId).orderByDesc("create_time"));
    }

    default List<Message> findByReceiverIdAndTypeOrderByCreateTimeDesc(Long receiverId, String type) {
        return selectList(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId).eq("type", type).orderByDesc("create_time"));
    }

    default List<Message> findBySenderIdAndTypeOrderByCreateTimeDesc(Long senderId, String type) {
        return selectList(new QueryWrapper<Message>()
                .eq("sender_id", senderId).eq("type", type).orderByDesc("create_time"));
    }

    default List<Message> findVisibleBySenderIdAndTypeOrderByCreateTimeDesc(Long senderId, String type) {
        return selectList(new QueryWrapper<Message>()
                .eq("sender_id", senderId)
                .eq("type", type)
                .and(q -> q.isNull("sender_deleted").or().eq("sender_deleted", false))
                .orderByDesc("create_time"));
    }

    default List<Message> findBySenderIdAndJobIdOrderByCreateTimeDesc(Long senderId, Long jobId) {
        return selectList(new QueryWrapper<Message>()
                .eq("sender_id", senderId).eq("job_id", jobId).orderByDesc("create_time"));
    }

    default List<Message> findBySenderIdAndResumeIdOrderByCreateTimeDesc(Long senderId, Long resumeId) {
        return selectList(new QueryWrapper<Message>()
                .eq("sender_id", senderId).eq("resume_id", resumeId).orderByDesc("create_time"));
    }

    default List<Message> findByReceiverIdAndJobIdOrderByCreateTimeDesc(Long receiverId, Long jobId) {
        return selectList(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId).eq("job_id", jobId).orderByDesc("create_time"));
    }

    default List<Message> findByReceiverIdAndResumeIdOrderByCreateTimeDesc(Long receiverId, Long resumeId) {
        return selectList(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId).eq("resume_id", resumeId).orderByDesc("create_time"));
    }

    default void deleteBySenderIdOrReceiverId(Long senderId, Long receiverId) {
        delete(new QueryWrapper<Message>().and(q -> q.eq("sender_id", senderId).or().eq("receiver_id", receiverId)));
    }

    default void deleteByJobIdIn(List<Long> jobIds) {
        if (jobIds != null && !jobIds.isEmpty()) delete(new QueryWrapper<Message>().in("job_id", jobIds));
    }

    default long countByReceiverId(Long receiverId) {
        return selectCount(new QueryWrapper<Message>().eq("receiver_id", receiverId));
    }

    default long countVisibleByReceiverId(Long receiverId) {
        return selectCount(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId)
                .and(q -> q.isNull("receiver_deleted").or().eq("receiver_deleted", false)));
    }

    default long countByReceiverIdAndTypeAndStatus(Long receiverId, String type, String status) {
        return selectCount(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId).eq("type", type).eq("status", status));
    }

    default long countVisibleByReceiverIdAndTypeAndStatus(Long receiverId, String type, String status) {
        return selectCount(new QueryWrapper<Message>()
                .eq("receiver_id", receiverId)
                .eq("type", type)
                .eq("status", status)
                .and(q -> q.isNull("receiver_deleted").or().eq("receiver_deleted", false)));
    }

    @Select("SELECT COUNT(*) FROM message m "
            + "WHERE m.sender_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM user u WHERE u.id = m.sender_id)")
    long countWithoutExistingSender();

    @Select("SELECT COUNT(*) FROM message m "
            + "WHERE m.receiver_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM user u WHERE u.id = m.receiver_id)")
    long countWithoutExistingReceiver();
}
