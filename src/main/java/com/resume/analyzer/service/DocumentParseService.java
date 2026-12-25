package com.resume.analyzer.service;

import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.xml.sax.ContentHandler;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.*;

@Service
public class DocumentParseService {

    private final int maxContentLength;
    private final long parseTimeoutMs;

    public DocumentParseService(
            @Value("${tika.max-content-length:200000}") int maxContentLength,
            @Value("${tika.parse-timeout-ms:8000}") long parseTimeoutMs
    ) {
        this.maxContentLength = Math.max(1, maxContentLength);
        this.parseTimeoutMs = Math.max(1000, parseTimeoutMs);
    }

    public String parse(InputStream inputStream, String fileName, String contentType) {
        Objects.requireNonNull(inputStream, "inputStream 不能为空");

        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r);
            t.setName("tika-parse");
            t.setDaemon(true);
            return t;
        });

        Future<String> future = executor.submit(() -> doParse(inputStream, fileName, contentType));
        try {
            return future.get(parseTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new RuntimeException("文档解析超时，请稍后重试");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new RuntimeException("文档解析失败: " + cause.getMessage(), cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("文档解析被中断");
        } finally {
            executor.shutdownNow();
        }
    }

    private String doParse(InputStream inputStream, String fileName, String contentType) throws Exception {
        Parser parser = new AutoDetectParser();

        Metadata metadata = new Metadata();
        metadata.set(Metadata.CONTENT_ENCODING, StandardCharsets.UTF_8.name());
        if (fileName != null && !fileName.isBlank()) {
            metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, fileName);
        }
        if (contentType != null && !contentType.isBlank()) {
            metadata.set(Metadata.CONTENT_TYPE, contentType);
        }

        // 限制正文长度，避免 OOM
        ContentHandler handler = new BodyContentHandler(maxContentLength);

        ParseContext context = new ParseContext();
        context.set(Parser.class, parser);

        // 禁用嵌入资源提取（图片/附件）
        context.set(org.apache.tika.extractor.EmbeddedDocumentExtractor.class, new NoOpEmbeddedDocumentExtractor());

        // PDF 专用配置：关闭 inline images 提取
        PDFParserConfig pdfConfig = new PDFParserConfig();
        pdfConfig.setExtractInlineImages(false);
        context.set(PDFParserConfig.class, pdfConfig);

        // PDF/Office 等解析器常需可重复读或临时落盘；直接用 Multipart 流可能导致正文为空
        try (TikaInputStream tis = TikaInputStream.get(inputStream)) {
            parser.parse(tis, handler, metadata, context);
        }
        return handler.toString();
    }
}
