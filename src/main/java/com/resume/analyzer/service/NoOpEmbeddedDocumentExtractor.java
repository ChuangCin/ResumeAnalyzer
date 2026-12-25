package com.resume.analyzer.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.tika.extractor.EmbeddedDocumentExtractor;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.xml.sax.ContentHandler;

import java.io.InputStream;

/**
 * 禁用嵌入资源提取：跳过图片/附件，避免噪音与额外内存开销。
 */
@Slf4j
public class NoOpEmbeddedDocumentExtractor implements EmbeddedDocumentExtractor {
    @Override
    public boolean shouldParseEmbedded(Metadata metadata) {
        String resourceName = metadata == null ? null : metadata.get(TikaCoreProperties.RESOURCE_NAME_KEY);
        if (resourceName != null && !resourceName.isBlank()) {
            log.debug("Skip embedded document: {}", resourceName);
        }
        return false;
    }

    @Override
    public void parseEmbedded(InputStream stream, ContentHandler handler, Metadata metadata, boolean outputHtml) {
        // shouldParseEmbedded 返回 false 后通常不会被调用，这里保留空实现作为兜底。
    }
}
