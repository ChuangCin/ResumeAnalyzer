package com.resume.analyzer.service;

import com.resume.analyzer.entity.KnowledgeChunk;
import com.resume.analyzer.mapper.KnowledgeChunkMapper;
import com.resume.analyzer.mapper.KnowledgeDocMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * RAG：向量检索（Redis Stack）+ 关键词检索混合排序（参考 resources/knowledgebase 中 Query/Vector 服务思路：
 * 多路召回、去重、控制 topK），最终由 DeepSeek 流式生成。
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);
    private static final String NO_RESULT_RESPONSE = "抱歉，在当前知识库中未检索到相关信息。请换一个更具体的关键词，或先确认文档已完成索引。";
    private static final int SHORT_QUERY_LENGTH = 4;
    private static final int TOP_K_SHORT = 20;
    private static final int TOP_K_MEDIUM = 12;
    private static final int TOP_K_LONG = 8;
    private static final double MIN_SCORE_SHORT = 0.25d;
    private static final double MIN_SCORE_DEFAULT = 0.28d;
    private static final Pattern WORD_BOUND = Pattern.compile("\\s+|[\\p{P}\\p{S}]");
    private static final Pattern CJK_PATTERN = Pattern.compile("[\\p{IsHan}]");

    private final KnowledgeChunkMapper knowledgeChunkMapper;
    private final KnowledgeDocMapper knowledgeDocMapper;
    private final KnowledgeService knowledgeService;
    private final EmbeddingService embeddingService;
    private final KnowledgeVectorStore vectorStore;
    private final DeepSeekStreamService deepSeekStreamService;
    private final PromptTemplateService promptTemplateService;
    private final PromptSanitizer promptSanitizer;

    private static final String KB_SYSTEM = "knowledgebase-query-system.st";
    private static final String KB_USER = "knowledgebase-query-user.st";
    private static final String KB_NOCTX_SYSTEM = "knowledgebase-nocontext-system.st";
    private static final String KB_NOCTX_USER = "knowledgebase-nocontext-user.st";

    public RagService(KnowledgeChunkMapper knowledgeChunkMapper,
                      KnowledgeDocMapper knowledgeDocMapper,
                      KnowledgeService knowledgeService,
                      EmbeddingService embeddingService,
                      KnowledgeVectorStore vectorStore,
                      DeepSeekStreamService deepSeekStreamService,
                      PromptTemplateService promptTemplateService,
                      PromptSanitizer promptSanitizer) {
        this.knowledgeChunkMapper = knowledgeChunkMapper;
        this.knowledgeDocMapper = knowledgeDocMapper;
        this.knowledgeService = knowledgeService;
        this.embeddingService = embeddingService;
        this.vectorStore = vectorStore;
        this.deepSeekStreamService = deepSeekStreamService;
        this.promptTemplateService = promptTemplateService;
        this.promptSanitizer = promptSanitizer;
    }

    private static final int SOURCE_PREVIEW_LEN = 200;

    /**
     * 流式回答：先检索相关分块，若有 onSources 则先回调「参考来源」预览及当前用户知识库条数，再流式生成。
     * onSources 接收 Map：snippets(List<String>), chunkCount(long)，便于前端区分「知识库为空」与「未检索到相关片段」。
     */
    public void streamAnswer(Long userId, String question, List<Long> selectedDocIds, Consumer<String> onChunk,
                            Consumer<Map<String, Object>> onSources) throws IOException {
        if (userId == null || question == null || question.isBlank()) {
            onChunk.accept("请先登录并输入问题。");
            return;
        }
        long chunkCount = knowledgeChunkMapper.countByUserId(userId);
        long uploadedDocCount = knowledgeDocMapper.countByUserIdAndStatus(userId, "uploaded");
        long processingDocCount = knowledgeDocMapper.countByUserIdAndStatus(userId, "processing");
        boolean indexingTriggered = false;
        // 方案 B：如果该用户还没有任何 chunk，但存在待索引文档，则自动触发一次索引构建
        if (chunkCount == 0 && uploadedDocCount > 0) {
            indexingTriggered = knowledgeService.triggerIndexingIfNeeded(userId);
        }
        Set<Long> docFilter = normalizeDocFilter(selectedDocIds);
        QueryContext queryContext = buildQueryContext(question.trim());
        List<String> contextContents = retrieveContext(userId, queryContext, docFilter);
        log.info("RAG 本次问答注入 {} 条参考资料，candidateQueries={}, topK={}, minScore={}",
            contextContents.size(), queryContext.candidateQueries(), queryContext.searchParams().topK(), queryContext.searchParams().minScore());
        if (onSources != null) {
            List<String> previews = contextContents.isEmpty() ? List.of()
                : contextContents.stream()
                    .map(s -> s == null ? "" : (s.length() <= SOURCE_PREVIEW_LEN ? s : s.substring(0, SOURCE_PREVIEW_LEN) + "…"))
                    .toList();
            onSources.accept(Map.of(
                "snippets", previews,
                "chunkCount", chunkCount,
                "uploadedDocCount", uploadedDocCount,
                "processingDocCount", processingDocCount,
                "indexingTriggered", indexingTriggered
            ));
        }
        if (contextContents.isEmpty() && chunkCount > 0) {
            log.info("RAG 用户 {} 知识库共 {} 条，但本次检索未命中相关片段", userId, chunkCount);
            onChunk.accept(NO_RESULT_RESPONSE);
            return;
        } else if (contextContents.isEmpty()) {
            if (processingDocCount > 0) {
                onChunk.accept("知识库文档正在索引中，请稍后再试。");
                return;
            }
            if (uploadedDocCount > 0) {
                log.info("RAG 用户 {} 尚未生成 chunk（uploadedDocCount={}），已触发索引构建={}", userId, uploadedDocCount, indexingTriggered);
                onChunk.accept(indexingTriggered ? "知识库索引任务已触发，请稍后再提问。" : "知识库文档尚未完成索引，请稍后再试。");
                return;
            } else {
                log.debug("RAG 用户 {} 知识库无内容（chunkCount=0, uploadedDocCount=0）", userId);
            }
        }
        RagPromptBundle bundle = buildRagPrompts(question.trim(), contextContents);
        deepSeekStreamService.streamChat(bundle.system(), bundle.user(), onChunk);
    }

    /**
     * 检索上下文：向量 + 关键词混合（去重、向量优先排序），无命中则返回空列表以走「无上下文」提示词。
     */
    private List<String> retrieveContext(Long userId, QueryContext queryContext, Set<Long> docFilter) {
        long dbChunkCount = knowledgeChunkMapper.countByUserId(userId);
        if (dbChunkCount == 0) {
            log.info("RAG 检索: 该用户在库中无任何分块，跳过向量检索（避免 Redis 孤儿键误命中，对齐元数据与向量一致）");
            return List.of();
        }

        boolean embeddingEnabled = embeddingService.isEnabled();
        boolean vectorAvailable = vectorStore.isAvailable();
        log.info("RAG 检索 userId={}, dbChunkCount={}, embeddingEnabled={}, vectorStoreAvailable={}",
            userId, dbChunkCount, embeddingEnabled, vectorAvailable);

        for (String candidateQuestion : queryContext.candidateQueries()) {
            if (candidateQuestion == null || candidateQuestion.isBlank()) continue;
            SearchParams params = queryContext.searchParams();
            List<String> fromVector = new ArrayList<>();
            if (embeddingEnabled && vectorAvailable) {
                vectorStore.setVectorDim(embeddingService.getDim());
                vectorStore.ensureIndex();
                float[] queryVec = embeddingService.embed(candidateQuestion);
                if (queryVec != null) {
                    int candidates = Math.max(params.topK() * 3, params.topK() + 8);
                    List<KnowledgeVectorStore.VectorHit> rawHits = vectorStore.searchHits(userId, queryVec, candidates, params.minScore());
                    for (KnowledgeVectorStore.VectorHit h : rawHits) {
                        boolean exists = docFilter.isEmpty()
                            ? knowledgeChunkMapper.existsByIdAndUserId(h.chunkId(), userId)
                            : knowledgeChunkMapper.existsByIdAndUserIdAndKnowledgeDocIdIn(h.chunkId(), userId, docFilter);
                        if (exists) {
                            fromVector.add(h.content());
                            if (fromVector.size() >= params.topK()) break;
                        }
                    }
                    if (rawHits.size() > fromVector.size()) {
                        log.info("RAG 向量检索: 已过滤不在库中的分块 id，候选 {} -> 有效 {} 条", rawHits.size(), fromVector.size());
                    }
                    log.info("RAG 向量检索: query='{}', dim={}, 有效命中 {} 条（topK={}, minScore={}）",
                        candidateQuestion, queryVec.length, fromVector.size(), params.topK(), params.minScore());
                } else {
                    log.warn("RAG 检索: 问题 embedding 返回 null，跳过向量检索");
                }
            }

            List<KnowledgeChunk> kwChunks = retrieveTopChunksByKeyword(userId, candidateQuestion, params.topK(), docFilter);
            List<String> fromKeyword = kwChunks.stream()
                .map(KnowledgeChunk::getContent)
                .filter(c -> c != null && !c.isBlank())
                .map(String::trim)
                .toList();

            List<String> merged = mergeContexts(fromVector, fromKeyword, params.topK());
            log.info("RAG 混合检索: query='{}'，向量 {} 条 + 关键词 {} 条 → 去重合并后 {} 条",
                candidateQuestion, fromVector.size(), fromKeyword.size(), merged.size());
            if (!merged.isEmpty()) {
                return merged;
            }
        }
        return List.of();
    }

    /** 向量结果优先，再补充关键词命中；按归一化正文去重 */
    private static List<String> mergeContexts(List<String> vectorHits, List<String> keywordHits, int topK) {
        List<String> out = new ArrayList<>(Math.min(topK, vectorHits.size() + keywordHits.size()));
        Set<String> seenNorm = new HashSet<>();
        for (String s : vectorHits) {
            if (s == null || s.isBlank()) continue;
            String norm = normalizeForDedupe(s);
            if (seenNorm.add(norm)) {
                out.add(s.trim());
                if (out.size() >= topK) return out;
            }
        }
        for (String s : keywordHits) {
            if (s == null || s.isBlank()) continue;
            String norm = normalizeForDedupe(s);
            if (seenNorm.add(norm)) {
                out.add(s.trim());
                if (out.size() >= topK) return out;
            }
        }
        return out;
    }

    private static String normalizeForDedupe(String s) {
        return s.trim().replaceAll("\\s+", " ");
    }

    /**
     * 关键词检索：按问题词在块中命中数排序；中文场景采用 contains 匹配，避免仅靠英文分词导致零命中。
     */
    private List<KnowledgeChunk> retrieveTopChunksByKeyword(Long userId, String question, int topK, Set<Long> docFilter) {
        List<KnowledgeChunk> all = docFilter.isEmpty()
            ? knowledgeChunkMapper.findByUserIdOrderByKnowledgeDocIdAscSortOrderAsc(userId)
            : knowledgeChunkMapper.findByUserIdAndKnowledgeDocIdInOrderByKnowledgeDocIdAscSortOrderAsc(userId, docFilter);
        if (all.isEmpty()) return all;
        List<String> queryTerms = toQueryTerms(question);
        if (queryTerms.isEmpty()) return List.of();

        List<ScoredChunk> scored = new ArrayList<>();
        for (KnowledgeChunk c : all) {
            String content = c.getContent();
            if (content == null || content.isBlank()) continue;
            String normalizedContent = content.toLowerCase(Locale.ROOT);
            long score = queryTerms.stream().filter(normalizedContent::contains).count();
            scored.add(new ScoredChunk(c, score));
        }
        return scored.stream()
            .filter(sc -> sc.score() > 0)
            .sorted(Comparator.comparingLong(ScoredChunk::score).reversed())
            .limit(topK)
            .map(ScoredChunk::chunk)
            .toList();
    }

    private static Set<String> toTerms(String text) {
        if (text == null || text.isBlank()) return Set.of();
        return Arrays.stream(WORD_BOUND.split(text))
            .map(String::trim)
            .filter(s -> s.length() > 0)
            .map(s -> s.toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    }

    private static List<String> toQueryTerms(String question) {
        Set<String> base = toTerms(question);
        if (base.isEmpty()) return List.of();
        Set<String> expanded = new LinkedHashSet<>(base);
        for (String term : base) {
            if (containsCjk(term)) {
                if (term.length() >= 2) {
                    for (int i = 0; i <= term.length() - 2; i++) {
                        expanded.add(term.substring(i, i + 2));
                    }
                }
                if (term.length() >= 3) {
                    for (int i = 0; i <= term.length() - 3; i++) {
                        expanded.add(term.substring(i, i + 3));
                    }
                }
            }
        }
        return expanded.stream()
            .filter(s -> s.length() >= 2)
            .toList();
    }

    private static boolean containsCjk(String text) {
        return text != null && CJK_PATTERN.matcher(text).find();
    }

    private static Set<Long> normalizeDocFilter(List<Long> selectedDocIds) {
        if (selectedDocIds == null || selectedDocIds.isEmpty()) return Set.of();
        return selectedDocIds.stream()
            .filter(Objects::nonNull)
            .filter(id -> id > 0)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static QueryContext buildQueryContext(String question) {
        String normalized = question == null ? "" : question.trim();
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        candidates.add(normalized);
        String expanded = buildKeywordCandidate(normalized);
        if (!expanded.isBlank()) {
            candidates.add(expanded);
        }
        return new QueryContext(new ArrayList<>(candidates), resolveSearchParams(normalized));
    }

    private static String buildKeywordCandidate(String question) {
        List<String> terms = toQueryTerms(question);
        if (terms.isEmpty()) return "";
        return terms.stream().limit(12).collect(Collectors.joining(" "));
    }

    private static SearchParams resolveSearchParams(String question) {
        int compactLength = question == null ? 0 : question.replaceAll("\\s+", "").length();
        if (compactLength <= SHORT_QUERY_LENGTH) {
            return new SearchParams(TOP_K_SHORT, MIN_SCORE_SHORT);
        }
        if (compactLength <= 12) {
            return new SearchParams(TOP_K_MEDIUM, MIN_SCORE_DEFAULT);
        }
        return new SearchParams(TOP_K_LONG, MIN_SCORE_DEFAULT);
    }

    private RagPromptBundle buildRagPrompts(String question, List<String> contextContents) {
        if (contextContents == null || contextContents.isEmpty()) {
            String system = promptTemplateService.load(KB_NOCTX_SYSTEM);
            String user = promptTemplateService.render(KB_NOCTX_USER, Map.of(
                "question", promptSanitizer.sanitizeAndWrap("question", question)
            ));
            return new RagPromptBundle(system, user);
        }
        String contextBlock = promptSanitizer.sanitizeAndWrap("knowledge-context", buildContextBlock(contextContents));
        String system = promptTemplateService.load(KB_SYSTEM);
        String user = promptTemplateService.render(KB_USER, Map.of(
                "context", contextBlock,
                "question", promptSanitizer.sanitizeAndWrap("question", question)
        ));
        return new RagPromptBundle(system, user);
    }

    private static String buildContextBlock(List<String> contextContents) {
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < contextContents.size(); i++) {
            String content = contextContents.get(i);
            if (content != null && !content.isBlank()) {
                context.append("【").append(i + 1).append("】 ").append(content.trim()).append("\n\n");
            }
        }
        return context.toString();
    }

    private record RagPromptBundle(String system, String user) {}

    private record ScoredChunk(KnowledgeChunk chunk, long score) {}

    private record SearchParams(int topK, double minScore) {}

    private record QueryContext(List<String> candidateQueries, SearchParams searchParams) {}
}
