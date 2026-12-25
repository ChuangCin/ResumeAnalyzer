package com.resume.analyzer.dto;

import lombok.Data;

import java.util.List;

@Data
public class QaStreamRequest {
    private Long userId;
    private String question;
    private List<Long> docIds;
}
