package com.resume.analyzer.service;

import com.resume.analyzer.common.Result;
import com.resume.analyzer.entity.KnowledgeChunk;
import com.resume.analyzer.entity.KnowledgeDoc;
import com.resume.analyzer.mapper.KnowledgeChunkMapper;
import com.resume.analyzer.mapper.KnowledgeDocMapper;
import com.resume.analyzer.utils.ChunkUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 知识库文档：上传、分块落库；若配置 embedding 则写入 Redis 向量库，供 RAG 语义检索。
 * 正文解析与简历上传一致：{@link ResumeParseService}（Tika + {@link TextCleaningService}，PDF 短正文 PDFBox 兜底）。
 */
@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);
    /** 参考知识库模块：单文件上限，避免超大文件拖垮解析与向量化 */
    private static final long MAX_KNOWLEDGE_FILE_BYTES = 50L * 1024 * 1024;

    private final KnowledgeDocMapper knowledgeDocMapper;
    private final KnowledgeChunkMapper knowledgeChunkMapper;
    private final MinioService minioService;
    private final EmbeddingService embeddingService;
    private final KnowledgeVectorStore vectorStore;
    private final KnowledgeVectorizeTaskService knowledgeVectorizeTaskService;
    private final ResumeParseService resumeParseService;
    private final FileHashService fileHashService;
    private final KnowledgeService self;

    @Value("${knowledge.vectorize.use-stream:true}")
    private boolean knowledgeVectorizeUseStream;

    public KnowledgeService(KnowledgeDocMapper knowledgeDocMapper,
                            KnowledgeChunkMapper knowledgeChunkMapper,
                            MinioService minioService,
                            EmbeddingService embeddingService,
                            KnowledgeVectorStore vectorStore,
                            KnowledgeVectorizeTaskService knowledgeVectorizeTaskService,
                            ResumeParseService resumeParseService,
                            FileHashService fileHashService,
                            @Lazy KnowledgeService self) {
        this.knowledgeDocMapper = knowledgeDocMapper;
        this.knowledgeChunkMapper = knowledgeChunkMapper;
        this.minioService = minioService;
        this.embeddingService = embeddingService;
        this.vectorStore = vectorStore;
        this.knowledgeVectorizeTaskService = knowledgeVectorizeTaskService;
        this.resumeParseService = resumeParseService;
        this.fileHashService = fileHashService;
        this.self = self;
    }

    public Result<List<KnowledgeDoc>> listByUserId(Long userId) {
        if (userId == null) return Result.error("请先登录");
        List<KnowledgeDoc> list = knowledgeDocMapper.findByUserIdOrderByUploadTimeDesc(userId);
        return Result.success(list);
    }

    public Result<KnowledgeDoc> upload(MultipartFile file, Long userId) throws IOException {
        if (userId == null) return Result.error("请先登录");
        if (file == null || file.isEmpty()) return Result.error("请选择文件");
        if (file.getSize() > MAX_KNOWLEDGE_FILE_BYTES) {
            return Result.error("文件过大，知识库单文件最大 50MB");
        }
        String original = file.getOriginalFilename();
        if (original == null || original.isBlank()) return Result.error("无效文件名");
        String safeName = sanitizeFileName(original);

        String ext = "";
        int i = safeName.lastIndexOf('.');
        if (i >= 0) ext = safeName.substring(i + 1).toLowerCase();
        if (!ext.matches("pdf|docx?|md|markdown|txt")) {
            return Result.error("仅支持 PDF、DOCX、Markdown、TXT 格式");
        }

        final byte[] fileBytes;
        try (InputStream is = file.getInputStream()) {
            fileBytes = is.readAllBytes();
        } catch (Exception e) {
            return Result.error("读取文件失败: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
        if (fileBytes.length <= 0) return Result.error("文件大小非法");

        String fileHash;
        try {
            fileHash = fileHashService.sha256Hex(fileBytes);
        } catch (Exception e) {
            return Result.error("计算文件Hash失败: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }

        KnowledgeDoc existed = knowledgeDocMapper.findTopByUserIdAndFileHashOrderByUploadTimeDesc(userId, fileHash);
        if (existed != null && canReuseKnowledgeDoc(existed)
                && (!"completed".equalsIgnoreCase(existed.getStatus())
                    || knowledgeChunkMapper.countByKnowledgeDocId(existed.getId()) > 0)) {
            log.info("检测到重复知识库文档，直接复用 docId={}, userId={}, hash={}", existed.getId(), userId, fileHash);
            return Result.success(existed);
        }

        String objectKey = "knowledge/" + userId + "/" + fileHash + "_" + safeName;
        try {
            minioService.uploadStream(new ByteArrayInputStream(fileBytes), fileBytes.length,
                file.getContentType() != null ? file.getContentType() : "application/octet-stream", objectKey);
        } catch (Exception e) {
            return Result.error("文件存储失败: " + (e.getMessage() != null ? e.getMessage() : "请检查 MinIO 配置"));
        }

        KnowledgeDoc doc = existed != null ? existed : new KnowledgeDoc();
        doc.setUserId(userId);
        doc.setFileName(safeName);
        doc.setFormat(ext);
        doc.setFilePath(objectKey);
        doc.setFileHash(fileHash);
        doc.setContentType(file.getContentType());
        // 上传后立即异步构建索引
        doc.setStatus("processing");
        doc.setErrorMsg(null);
        doc.setChunkCount(0);
        doc.setUploadTime(java.time.LocalDateTime.now());
        KnowledgeDoc saved = knowledgeDocMapper.save(doc);
        final Long savedId = saved.getId();
        final Long docUserId = saved.getUserId();
        final String filePath = saved.getFilePath();
        final String format = saved.getFormat();
        scheduleVectorize(savedId, docUserId, filePath, format);
        return Result.success(saved);
    }

    /**
     * 按需触发索引：为该用户找到最早的 uploaded 文档，标记 processing 并启动异步分块/向量化。
     * @return true 表示本次成功触发；false 表示无需触发或触发失败
     */
    public boolean triggerIndexingIfNeeded(Long userId) {
        if (userId == null) return false;
        // 已经有在建索引的文档时不重复触发
        boolean hasProcessing = knowledgeDocMapper.countByUserIdAndStatus(userId, "processing") > 0;
        if (hasProcessing) return false;
        List<KnowledgeDoc> pending = knowledgeDocMapper.findByUserIdAndStatusOrderByUploadTimeAsc(userId, "uploaded");
        if (pending == null || pending.isEmpty()) return false;
        KnowledgeDoc doc = pending.get(0);
        return triggerIndexingForDoc(doc.getId(), userId);
    }

    /** 触发单个文档构建索引（将状态置为 processing 并异步处理） */
    @Transactional(rollbackFor = Exception.class)
    public boolean triggerIndexingForDoc(Long docId, Long userId) {
        if (docId == null || userId == null) return false;
        KnowledgeDoc doc = knowledgeDocMapper.findById(docId).orElse(null);
        if (doc == null) return false;
        if (!userId.equals(doc.getUserId())) return false;
        if (!"uploaded".equalsIgnoreCase(doc.getStatus())) return false;
        doc.setStatus("processing");
        knowledgeDocMapper.save(doc);

        final String filePath = doc.getFilePath();
        final String format = doc.getFormat();
        scheduleVectorize(docId, userId, filePath, format);
        return true;
    }

    /**
     * 投递 Redis Stream 异步向量化；入队失败或未开启 Stream 时回退为 {@code CompletableFuture}（与旧行为一致，带超时）。
     */
    private void scheduleVectorize(Long docId, Long userId, String filePath, String format) {
        if (knowledgeVectorizeUseStream) {
            try {
                knowledgeVectorizeTaskService.enqueue(docId, userId, filePath, format, 0);
                return;
            } catch (Exception e) {
                log.warn("知识库向量化 Stream 入队失败 docId={}，回退线程池异步: {}", docId, e.getMessage());
            }
        }
        CompletableFuture
            .runAsync(() -> self.processDocChunks(docId, userId, filePath, format))
            .orTimeout(10, TimeUnit.MINUTES)
            .exceptionally(ex -> {
                self.markDocFailed(docId, "索引超时或异常: " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));
                return null;
            });
    }

    /**
     * Stream 重试前：清除失败任务残留分块与向量，并将状态置为 processing。
     */
    @Transactional(rollbackFor = Exception.class)
    public void prepareFailedDocForVectorizeRetry(Long docId, Long userId) {
        if (docId == null || userId == null) return;
        KnowledgeDoc doc = knowledgeDocMapper.findById(docId).orElse(null);
        if (doc == null || !userId.equals(doc.getUserId())) return;
        if (!"failed".equalsIgnoreCase(doc.getStatus())) return;
        List<Long> ids = knowledgeChunkMapper.findIdsByKnowledgeDocId(docId);
        if (!ids.isEmpty()) {
            vectorStore.deleteByChunkIds(ids);
            knowledgeChunkMapper.deleteByKnowledgeDocId(docId);
        }
        doc.setStatus("processing");
        doc.setChunkCount(0);
        knowledgeDocMapper.save(doc);
        log.info("知识库向量化重试前已清理旧分块 docId={}, removedChunks={}", docId, ids.size());
    }

    /**
     * 异步：从 MinIO 拉取文档 → 解析正文 → 分块落库 → 向量化写入 Redis（若已配置 embedding）→ 更新状态。
     */
    @Transactional(rollbackFor = Exception.class)
    public void processDocChunks(Long docId, Long userId, String filePath, String format) {
        try {
            KnowledgeDoc current = knowledgeDocMapper.findById(docId).orElse(null);
            if (current == null || !userId.equals(current.getUserId())) return;
            clearDocChunksAndVectors(docId);
            current.setStatus("processing");
            current.setErrorMsg(null);
            current.setChunkCount(0);
            knowledgeDocMapper.save(current);

            final boolean embeddingEnabled = embeddingService.isEnabled();
            final boolean vectorStoreAvailable = vectorStore.isAvailable();
            final int configuredDim = embeddingService.getDim();
            log.info("知识库索引阶段 docId={}, userId={}, embeddingEnabled={}, vectorStoreAvailable={}, configuredDim={}, filePath={}",
                docId, userId, embeddingEnabled, vectorStoreAvailable, configuredDim, filePath);
            if (embeddingEnabled && vectorStoreAvailable) {
                vectorStore.setVectorDim(configuredDim);
                vectorStore.ensureIndex();
                log.info("知识库索引阶段 docId={}, ensureIndex done", docId);
            }
            KnowledgeDoc docMeta = knowledgeDocMapper.findById(docId).orElse(null);
            String fileNameForParse = (docMeta != null && docMeta.getFileName() != null && !docMeta.getFileName().isBlank())
                ? docMeta.getFileName()
                : ("knowledge." + (format != null && !format.isBlank() ? format : "bin"));
            String contentTypeHint = guessContentType(format, fileNameForParse);

            try (InputStream is = minioService.getObjectStream(filePath)) {
                log.info("知识库索引阶段 docId={}, MinIO stream opened, parse=Tika+TextCleaning, fileName={}", docId, fileNameForParse);
                byte[] fileBytes = is.readAllBytes();
                String text = resumeParseService.parseAndClean(fileBytes, fileNameForParse, contentTypeHint);
                if (text == null) text = "";
                log.info("知识库索引构建开始 docId={}, userId={}, format={}, textLen={}", docId, userId, format, text.length());
                List<String> chunks = ChunkUtil.split(text);
                log.info("知识库索引阶段 docId={}, split done, chunkCount={}", docId, chunks != null ? chunks.size() : 0);
                int order = 0;
                int savedChunks = 0;
                List<KnowledgeChunk> savedList = new ArrayList<>();
                List<String> textsForEmbed = new ArrayList<>();
                for (String content : chunks) {
                    if (content == null || content.isBlank()) continue;
                    KnowledgeChunk chunk = KnowledgeChunk.of(docId, userId, content, order++);
                    chunk = knowledgeChunkMapper.save(chunk);
                    savedChunks++;
                    savedList.add(chunk);
                    textsForEmbed.add(content);
                }
                long embedCalls = 0;
                long embedOk = 0;
                long embedFail = 0;
                long vectorSaved = 0;
                Integer firstVectorSize = null;
                if (embeddingEnabled && vectorStoreAvailable && !textsForEmbed.isEmpty()) {
                    long t0 = System.nanoTime();
                    List<float[]> vectors = embeddingService.embedBatch(textsForEmbed);
                    long batchMs = (System.nanoTime() - t0) / 1_000_000;
                    log.info("知识库 embedding 批量调用 docId={}, userId={}, chunks={}, batchMs={}ms",
                        docId, userId, textsForEmbed.size(), batchMs);
                    int n = Math.min(savedList.size(), vectors.size());
                    for (int i = 0; i < n; i++) {
                        embedCalls++;
                        float[] vec = vectors.get(i);
                        KnowledgeChunk ch = savedList.get(i);
                        String content = textsForEmbed.get(i);
                        if (vec != null) {
                            embedOk++;
                            if (firstVectorSize == null) firstVectorSize = vec.length;
                            vectorStore.saveVector(ch.getId(), userId, content, vec);
                            vectorSaved++;
                        } else {
                            embedFail++;
                        }
                    }
                    if (vectors.size() != savedList.size()) {
                        log.warn("知识库 embedding 批量结果条数与分块不一致 docId={}, saved={}, vectors={}",
                            docId, savedList.size(), vectors.size());
                    }
                }
                if (embeddingEnabled && vectorStoreAvailable) {
                    log.info("知识库 embedding 汇总 docId={}, userId={}, configuredDim={}, embedCalls={}, ok={}, fail={}, firstVectorSize={}, vectorSaved={}",
                        docId, userId, configuredDim, embedCalls, embedOk, embedFail, firstVectorSize, vectorSaved);
                } else {
                    log.info("知识库 embedding 汇总 docId={}, userId={}, embeddingEnabled={}, vectorStoreAvailable={}, configuredDim={}, embedCalls=0",
                        docId, userId, embeddingEnabled, vectorStoreAvailable, configuredDim);
                }
                log.info("知识库索引构建完成 docId={}, userId={}, savedChunks={}", docId, userId, savedChunks);
                if (savedChunks <= 0) {
                    markDocFailed(docId, "解析结果为空或未生成分块");
                } else {
                    markDocCompleted(docId);
                }
            }
        } catch (Exception e) {
            log.warn("知识库索引构建失败 docId={}, userId={}, err={}", docId, userId, e.getMessage());
            clearDocChunksAndVectors(docId);
            markDocFailed(docId, e.getMessage());
        }
    }

    /** 在独立事务中更新文档状态为已完成（chunkCount 取实际数量） */
    @Transactional(rollbackFor = Exception.class)
    public void markDocCompleted(Long docId) {
        knowledgeDocMapper.findById(docId).ifPresent(doc -> {
            doc.setStatus("completed");
            doc.setErrorMsg(null);
            doc.setChunkCount((int) knowledgeChunkMapper.countByKnowledgeDocId(docId));
            knowledgeDocMapper.save(doc);
        });
    }

    @Transactional(rollbackFor = Exception.class)
    public void markDocFailed(Long docId, String reason) {
        knowledgeDocMapper.findById(docId).ifPresent(doc -> {
            doc.setStatus("failed");
            doc.setErrorMsg(shortError(reason));
            doc.setChunkCount(0);
            knowledgeDocMapper.save(doc);
        });
    }

    /** 强制重建索引：删除旧 chunk 与向量，置为 processing 并异步重新分块/向量化 */
    public boolean forceReindex(Long docId, Long userId) {
        if (docId == null || userId == null) return false;
        KnowledgeDoc doc = knowledgeDocMapper.findById(docId).orElse(null);
        if (doc == null) return false;
        if (!userId.equals(doc.getUserId())) return false;
        List<Long> chunkIds = knowledgeChunkMapper.findIdsByKnowledgeDocId(docId);
        vectorStore.deleteByChunkIds(chunkIds);
        knowledgeChunkMapper.deleteByKnowledgeDocId(docId);
        safeReconcileRedisVectorsAfterMutation(userId);
        doc.setStatus("processing");
        doc.setChunkCount(0);
        knowledgeDocMapper.save(doc);
        final String filePath = doc.getFilePath();
        final String format = doc.getFormat();
        scheduleVectorize(docId, userId, filePath, format);
        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    public Result<Void> delete(Long docId, Long userId) {
        if (userId == null) return Result.error("请先登录");
        try {
            KnowledgeDoc doc = knowledgeDocMapper.findById(docId).orElse(null);
            if (doc == null) return Result.error("文档不存在");
            if (!doc.getUserId().equals(userId)) return Result.error("无权删除");
            List<Long> chunkIds = knowledgeChunkMapper.findIdsByKnowledgeDocId(docId);
            vectorStore.deleteByChunkIds(chunkIds);
            knowledgeChunkMapper.deleteByKnowledgeDocId(docId);
            try {
                if (doc.getFilePath() != null && !doc.getFilePath().isEmpty()) {
                    minioService.deleteFile(doc.getFilePath());
                }
            } catch (Exception e) {
                log.warn("删除知识库文档时删除 MinIO 文件失败 docId={}, path={}, err={}",
                    docId, doc.getFilePath(), e.getMessage());
            }
            knowledgeDocMapper.delete(doc);
            safeReconcileRedisVectorsAfterMutation(userId);
            return Result.success(null);
        } catch (Exception e) {
            log.warn("删除知识库文档失败 docId={}, userId={}, err={}", docId, userId, e.getMessage());
            return Result.error("删除失败: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    /**
     * 删除/重建等变更后：按当前库表分块 id 清理 Redis 孤儿键；失败只打日志，不影响主流程。
     */
    private void safeReconcileRedisVectorsAfterMutation(Long userId) {
        if (userId == null) return;
        try {
            reconcileRedisVectorsForUser(userId);
        } catch (Exception e) {
            log.warn("删除/重建后同步清理 Redis 向量失败 userId={}: {}", userId, e.getMessage());
        }
    }

    /**
     * 按当前库中分块 id 集清理 Redis 中多余 chunk:*（与库表级联一致）。
     */
    private void reconcileRedisVectorsForUser(Long userId) {
        if (userId == null || !vectorStore.isAvailable()) return;
        Set<Long> validIds = new HashSet<>(knowledgeChunkMapper.findAllIdsByUserId(userId));
        int removed = vectorStore.purgeStaleVectorsForUser(userId, validIds);
        if (removed > 0) {
            log.info("已按库表同步清理 Redis 向量 userId={}, removedOrphanKeys={}, validChunkCount={}",
                userId, removed, validIds.size());
        }
    }

    public Result<Map<String, Object>> stats(Long userId) {
        if (userId == null) return Result.error("请先登录");
        long docCount = knowledgeDocMapper.countByUserId(userId);
        List<KnowledgeDoc> list = knowledgeDocMapper.findByUserIdOrderByUploadTimeDesc(userId);
        int chunkCount = list.stream().mapToInt(d -> d.getChunkCount() != null ? d.getChunkCount() : 0).sum();
        Map<String, Object> map = new HashMap<>();
        map.put("docCount", (int) docCount);
        map.put("chunkCount", chunkCount);
        map.put("processingCount", knowledgeDocMapper.countByUserIdAndStatus(userId, "processing"));
        map.put("completedCount", knowledgeDocMapper.countByUserIdAndStatus(userId, "completed"));
        map.put("failedCount", knowledgeDocMapper.countByUserIdAndStatus(userId, "failed"));
        return Result.success(map);
    }

    private void clearDocChunksAndVectors(Long docId) {
        List<Long> oldChunkIds = knowledgeChunkMapper.findIdsByKnowledgeDocId(docId);
        if (!oldChunkIds.isEmpty()) {
            vectorStore.deleteByChunkIds(oldChunkIds);
            knowledgeChunkMapper.deleteByKnowledgeDocId(docId);
            log.info("知识库索引前已清理旧分块 docId={}, removedChunks={}", docId, oldChunkIds.size());
        }
    }

    private static boolean canReuseKnowledgeDoc(KnowledgeDoc doc) {
        if (doc == null) return false;
        String status = doc.getStatus() == null ? "" : doc.getStatus().trim().toLowerCase();
        return status.equals("processing") || status.equals("completed") || status.equals("uploaded");
    }

    private static String shortError(String reason) {
        String msg = reason == null || reason.isBlank() ? "处理失败" : reason;
        return msg.length() > 900 ? msg.substring(0, 900) : msg;
    }

    private static String sanitizeFileName(String name) {
        String n = name == null ? "knowledge" : name.trim();
        if (n.isEmpty()) n = "knowledge";
        n = n.replace("\\", "_").replace("/", "_");
        n = n.replaceAll("[\\p{Cntrl}]+", "");
        n = n.replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]+", "_");
        n = n.replaceAll("_+", "_");
        if (n.length() > 120) n = n.substring(0, 120);
        return n;
    }

    /**
     * 为 Tika {@link org.apache.tika.metadata.Metadata#CONTENT_TYPE} 提供提示；为 null 时仍可按文件名做类型探测。
     */
    private static String guessContentType(String format, String fileName) {
        String ext = format;
        if (ext == null || ext.isBlank()) {
            if (fileName != null) {
                int i = fileName.lastIndexOf('.');
                if (i >= 0 && i < fileName.length() - 1) {
                    ext = fileName.substring(i + 1);
                }
            }
        }
        if (ext == null || ext.isBlank()) {
            return null;
        }
        ext = ext.toLowerCase();
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "doc" -> "application/msword";
            case "md", "markdown" -> "text/markdown; charset=UTF-8";
            case "txt" -> "text/plain; charset=UTF-8";
            default -> null;
        };
    }
}
