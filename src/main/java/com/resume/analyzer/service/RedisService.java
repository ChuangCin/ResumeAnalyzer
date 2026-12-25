package com.resume.analyzer.service;

import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * 基于 Spring Data Redis 的通用封装。
 * 说明：旧版迁移中的 Redisson API（KeysScanOptions/StreamMessageId）在当前项目并未引入依赖，
 * 因此统一改为 Spring Redis 实现，避免符号冲突。
 */
@Service
public class RedisService {

    private final RedisTemplate<String, Object> redisTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final Map<String, java.util.concurrent.locks.ReentrantLock> localLocks = new ConcurrentHashMap<>();

    public RedisService(RedisTemplate<String, Object> redisTemplate, StringRedisTemplate stringRedisTemplate) {
        this.redisTemplate = redisTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public <T> void set(String key, T value) {
        redisTemplate.opsForValue().set(key, value);
    }

    public <T> void set(String key, T value, Duration ttl) {
        redisTemplate.opsForValue().set(key, value, ttl);
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key) {
        return (T) redisTemplate.opsForValue().get(key);
    }

    public <T> T getOrLoad(String key, Duration ttl, Function<String, T> loader) {
        T value = get(key);
        if (value != null) return value;
        T loaded = loader.apply(key);
        if (loaded != null) set(key, loaded, ttl);
        return loaded;
    }

    public boolean delete(String key) {
        Boolean ok = redisTemplate.delete(key);
        return Boolean.TRUE.equals(ok);
    }

    public boolean exists(String key) {
        Boolean ok = redisTemplate.hasKey(key);
        return Boolean.TRUE.equals(ok);
    }

    public boolean expire(String key, Duration ttl) {
        Boolean ok = redisTemplate.expire(key, ttl);
        return Boolean.TRUE.equals(ok);
    }

    public long getTimeToLive(String key) {
        Long ttl = redisTemplate.getExpire(key, TimeUnit.MILLISECONDS);
        return ttl == null ? -1L : ttl;
    }

    @SuppressWarnings("unchecked")
    public <K, V> void hSet(String key, K field, V value) {
        redisTemplate.opsForHash().put(key, field, value);
    }

    @SuppressWarnings("unchecked")
    public <K, V> V hGet(String key, K field) {
        return (V) redisTemplate.opsForHash().get(key, field);
    }

    @SuppressWarnings("unchecked")
    public <K, V> Map<K, V> hGetAll(String key) {
        return (Map<K, V>) (Map<?, ?>) redisTemplate.opsForHash().entries(key);
    }

    public <K, V> boolean hDelete(String key, K field) {
        Long n = redisTemplate.opsForHash().delete(key, field);
        return n != null && n > 0;
    }

    public <K> boolean hExists(String key, K field) {
        Boolean ok = redisTemplate.opsForHash().hasKey(key, field);
        return Boolean.TRUE.equals(ok);
    }

    public java.util.concurrent.locks.ReentrantLock getLock(String lockKey) {
        return localLocks.computeIfAbsent(lockKey, k -> new java.util.concurrent.locks.ReentrantLock());
    }

    public boolean tryLock(String lockKey, long waitTime, long leaseTime, TimeUnit unit) {
        try {
            return getLock(lockKey).tryLock(waitTime, unit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public void unlock(String lockKey) {
        java.util.concurrent.locks.ReentrantLock lock = getLock(lockKey);
        if (lock.isHeldByCurrentThread()) lock.unlock();
    }

    public <T> T executeWithLock(String lockKey, long waitTime, long leaseTime, TimeUnit unit, LockedOperation<T> operation) {
        boolean locked = tryLock(lockKey, waitTime, leaseTime, unit);
        if (!locked) throw new RuntimeException("获取锁失败: " + lockKey);
        try {
            return operation.execute();
        } finally {
            unlock(lockKey);
        }
    }

    @FunctionalInterface
    public interface LockedOperation<T> {
        T execute();
    }

    @FunctionalInterface
    public interface StreamMessageProcessor {
        void process(RecordId messageId, Map<String, String> data);
    }

    public boolean streamConsumeMessages(
            String streamKey,
            String groupName,
            String consumerName,
            int count,
            long blockTimeoutMs,
            StreamMessageProcessor processor) {
        List<MapRecord<String, Object, Object>> records = stringRedisTemplate.opsForStream().read(
                org.springframework.data.redis.connection.stream.Consumer.from(groupName, consumerName),
                StreamReadOptions.empty().count(count).block(Duration.ofMillis(Math.max(1L, blockTimeoutMs))),
                StreamOffset.create(streamKey, ReadOffset.lastConsumed())
        );
        if (records == null || records.isEmpty()) return false;
        for (MapRecord<String, Object, Object> r : records) {
            Map<String, String> msg = toStringMap(r.getValue());
            processor.process(r.getId(), msg);
        }
        return true;
    }

    public void createStreamGroup(String streamKey, String groupName) {
        try {
            stringRedisTemplate.opsForStream().createGroup(streamKey, ReadOffset.latest(), groupName);
        } catch (Exception ignored) {
            // 组已存在或 stream 不存在时忽略（由生产者首次 XADD 建 stream）
        }
    }

    public String streamAdd(String streamKey, Map<String, String> message) {
        return streamAdd(streamKey, message, 0);
    }

    public String streamAdd(String streamKey, Map<String, String> message, int maxLen) {
        RecordId id = stringRedisTemplate.opsForStream()
                .add(StreamRecords.newRecord().ofMap(message).withStreamKey(streamKey));
        if (maxLen > 0) {
            try {
                stringRedisTemplate.opsForStream().trim(streamKey, maxLen, true);
            } catch (Exception ignored) {
            }
        }
        return id == null ? "" : id.getValue();
    }

    public Map<RecordId, Map<String, String>> streamReadGroup(
            String streamKey, String groupName, String consumerName, int count) {
        List<MapRecord<String, Object, Object>> list = stringRedisTemplate.opsForStream().read(
                org.springframework.data.redis.connection.stream.Consumer.from(groupName, consumerName),
                StreamReadOptions.empty().count(Math.max(1, count)),
                StreamOffset.create(streamKey, ReadOffset.lastConsumed())
        );
        if (list == null || list.isEmpty()) return Collections.emptyMap();
        Map<RecordId, Map<String, String>> out = new java.util.LinkedHashMap<>();
        for (MapRecord<String, Object, Object> r : list) {
            out.put(r.getId(), toStringMap(r.getValue()));
        }
        return out;
    }

    public void streamAck(String streamKey, String groupName, RecordId... ids) {
        if (ids == null || ids.length == 0) return;
        stringRedisTemplate.opsForStream().acknowledge(streamKey, groupName, ids);
    }

    public long streamLen(String streamKey) {
        Long n = stringRedisTemplate.opsForStream().size(streamKey);
        return n == null ? 0L : n;
    }

    public long increment(String key) {
        Long n = stringRedisTemplate.opsForValue().increment(key);
        return n == null ? 0L : n;
    }

    public long decrement(String key) {
        Long n = stringRedisTemplate.opsForValue().decrement(key);
        return n == null ? 0L : n;
    }

    public <T> void listRightPush(String key, T value) {
        redisTemplate.opsForList().rightPush(key, value);
    }

    @SuppressWarnings("unchecked")
    public <T> List<T> listGetAll(String key) {
        Long size = redisTemplate.opsForList().size(key);
        if (size == null || size <= 0) return List.of();
        return (List<T>) (List<?>) redisTemplate.opsForList().range(key, 0, size - 1);
    }

    public long deleteByPattern(String pattern) {
        Set<String> keys = stringRedisTemplate.keys(pattern);
        if (keys == null || keys.isEmpty()) return 0L;
        Long n = stringRedisTemplate.delete(keys);
        return n == null ? 0L : n;
    }

    public Iterable<String> findKeysByPattern(String pattern) {
        Set<String> keys = stringRedisTemplate.keys(pattern);
        return keys == null ? List.of() : keys;
    }

    private static Map<String, String> toStringMap(Map<Object, Object> map) {
        Map<String, String> out = new java.util.HashMap<>();
        for (Map.Entry<Object, Object> e : map.entrySet()) {
            out.put(String.valueOf(e.getKey()), e.getValue() == null ? "" : String.valueOf(e.getValue()));
        }
        return out;
    }
}
