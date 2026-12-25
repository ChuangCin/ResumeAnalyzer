# 提示词工程（`classpath:prompts/`）

本目录为**唯一维护入口**：简历分析、岗位匹配、知识库问答的 System/User 提示词均从此加载，由 `PromptTemplateService` 读取并做 `{占位符}` 替换。

## 文件一览

| 文件 | 用途 |
|------|------|
| `resume-analysis-system.st` | 简历分析：角色、审计标准、评分维度、**与后端一致的 JSON Schema** |
| `resume-analysis-user.st` | 简历正文 `{resumeText}` + 技术优化基准表 |
| `job-match-system.st` | 岗位匹配：评估原则与 JSON Schema |
| `job-match-user.st` | `{jobDescription}` + `{resumeContent}` |
| `knowledgebase-query-system.st` | RAG：仅用检索内容、Markdown 流式格式规范 |
| `knowledgebase-query-user.st` | `{context}` + `{question}` |
| `knowledgebase-nocontext-system.st` | 无检索片段时的 system（通识回答，不冒充知识库） |
| `knowledgebase-nocontext-user.st` | `{question}` |

## 占位符约定

- 使用半角花括号：`{resumeText}`、`{context}`、`{question}`、`{jobDescription}`、`{resumeContent}`。
- 简历/岗位/JD 中若出现 `{xxx}` 字样，可能误伤替换；极罕见，必要时可改为 `[[placeholder]]` 并改 `PromptTemplateService`。

## 修改简历分析 JSON 时

后端解析见 `AnalysisService`、`ResumeAnalysisStreamConsumer.AnalysisResultWriter`：须保持 `summary`、`highlights`、`scores` 五字段、`totalScore`、`suggestions.high/medium/low` 结构一致。
