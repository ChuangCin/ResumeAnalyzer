package com.resume.analyzer.service;

import com.resume.analyzer.utils.PdfUtil;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

@Service
public class ResumeParseService {

    private static final int MIN_MEANINGFUL_TEXT = 30;

    private final DocumentParseService documentParseService;
    private final TextCleaningService textCleaningService;

    public ResumeParseService(DocumentParseService documentParseService, TextCleaningService textCleaningService) {
        this.documentParseService = documentParseService;
        this.textCleaningService = textCleaningService;
    }

    /**
     * 从内存解析：避免多次读取 MultipartFile 流；PDF 在 Tika 正文过短时回退 PDFBox。
     */
    public String parseAndClean(byte[] fileBytes, String fileName, String contentType) {
        if (fileBytes == null || fileBytes.length == 0) {
            return "";
        }
        String raw = documentParseService.parse(new ByteArrayInputStream(fileBytes), fileName, contentType);
        String cleaned = textCleaningService.clean(raw);
        if (cleaned.length() < MIN_MEANINGFUL_TEXT && isPdf(fileName, contentType)) {
            try {
                String fallback = textCleaningService.clean(
                        PdfUtil.parsePdf(new ByteArrayInputStream(fileBytes)));
                if (fallback.length() > cleaned.length()) {
                    cleaned = fallback;
                }
            } catch (Exception ignored) {
                // 保持 Tika 结果
            }
        }
        return cleaned;
    }

    public String parseAndClean(InputStream inputStream, String fileName, String contentType) throws IOException {
        if (inputStream == null) {
            return "";
        }
        return parseAndClean(inputStream.readAllBytes(), fileName, contentType);
    }

    private static boolean isPdf(String fileName, String contentType) {
        if (contentType != null && contentType.toLowerCase().contains("pdf")) {
            return true;
        }
        return fileName != null && fileName.toLowerCase().endsWith(".pdf");
    }
}
