import { API_BASE_URL } from './axios'
import { del, downloadBlob, get, post, put, uploadFile } from './request'

export const apiBaseUrl = API_BASE_URL

export function avatarUrl(avatar) {
  if (!avatar) return null
  return `${API_BASE_URL}/avatars/${encodeURIComponent(avatar)}`
}

/** 当前登录用户头像在 localStorage 的 key（按用户隔离，避免管理员/用户互相覆盖） */
export function avatarStorageKey(userId) {
  return userId ? `avatar_${userId}` : null
}

export function register(payload) {
  return post('/user/register', payload)
}

export function login(payload) {
  return post('/user/login', payload)
}

export function getUserInfo(userId) {
  return get(`/user/${encodeURIComponent(userId)}`)
}

export function updateUserProfile(userId, payload) {
  return put(`/user/${encodeURIComponent(userId)}`, payload)
}

export function getCompanyInfo(ownerId) {
  return get(`/company-info?ownerId=${encodeURIComponent(ownerId)}`)
}

export function saveCompanyInfo(ownerId, payload) {
  return post(`/company-info?ownerId=${encodeURIComponent(ownerId)}`, payload)
}

export function uploadAvatar(userId, file) {
  const form = new FormData()
  form.append('file', file)
  form.append('userId', userId)
  return post(`/user/${encodeURIComponent(userId)}/avatar`, form)
}

export function deleteAccount(userId) {
  return del(`/user/${encodeURIComponent(userId)}/account?userId=${encodeURIComponent(userId)}`)
}

/** 岗位简要列表（id, jobName），用于消息页展示岗位名称 */
export function getJobSummaryList() {
  return get('/jobs/summary')
}

// ---------- 管理员接口 ----------
export function adminListUsers() {
  return get('/admin/users')
}

/** 分页查询用户，返回 { list, total } */
export function adminListUsersPage(page = 1, size = 6) {
  return get(`/admin/users/page?page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
}

export function adminUpdateUser(id, payload) {
  return put(`/admin/users/${encodeURIComponent(id)}`, payload)
}

export function adminDeleteUser(id) {
  return del(`/admin/users/${encodeURIComponent(id)}`)
}

export function adminListJobs() {
  const userId = localStorage.getItem('userId')
  return get(`/admin/jobs?userId=${encodeURIComponent(userId)}`)
}

/** 分页查询岗位，返回 { list, total } */
export function adminListJobsPage(page = 1, size = 10) {
  const userId = localStorage.getItem('userId')
  return get(`/admin/jobs/page?userId=${encodeURIComponent(userId)}&page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
}

export function adminCreateJob(payload) {
  const userId = localStorage.getItem('userId')
  return post(`/admin/jobs?userId=${encodeURIComponent(userId)}`, payload)
}

export function adminUpdateJob(id, payload) {
  const userId = localStorage.getItem('userId')
  return put(`/admin/jobs/${encodeURIComponent(id)}?userId=${encodeURIComponent(userId)}`, payload)
}

export function adminDeleteJob(id) {
  const userId = localStorage.getItem('userId')
  return del(`/admin/jobs/${encodeURIComponent(id)}?userId=${encodeURIComponent(userId)}`)
}

export function adminListAnalysis() {
  return get('/admin/analysis')
}

/** 分页查询简历分析结果，返回 { list, total } */
export function adminListAnalysisPage(userId, page = 1, size = 10) {
  return get(`/admin/analysis/page?userId=${encodeURIComponent(userId)}&page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
}

export function adminGetAnalysisDetail(analysisId) {
  const userId = localStorage.getItem('userId')
  return get(`/admin/analysis/${encodeURIComponent(analysisId)}?userId=${encodeURIComponent(userId)}`)
}

export function adminGetStats() {
  return get('/admin/stats')
}

export function adminMaintenanceStatus(userId = localStorage.getItem('userId')) {
  return get(`/admin/maintenance/status?userId=${encodeURIComponent(userId)}`)
}

export function adminMaintenance(userId = localStorage.getItem('userId')) {
  return post(`/admin/maintenance?userId=${encodeURIComponent(userId)}`)
}

export function adminConfirmMaintenanceIssue(payload, userId = localStorage.getItem('userId')) {
  return post(`/admin/maintenance/confirm?userId=${encodeURIComponent(userId)}`, payload)
}

export function uploadResume(file, config = {}) {
  const userId = localStorage.getItem('userId')
  if (!userId) {
    return Promise.reject(new Error('请先登录'))
  }
  return uploadFile('/resume/upload', file, { data: { userId }, config })
}

const ANALYSIS_TIMEOUT = 120000

export function startAnalysis(resumeId, jobId) {
  const qs = jobId != null ? `?jobId=${encodeURIComponent(jobId)}` : ''
  return post(`/analysis/${encodeURIComponent(resumeId)}${qs}`, null, { timeout: ANALYSIS_TIMEOUT })
}

export function getAnalysisByResumeId(resumeId) {
  return get(`/analysis/resume/${encodeURIComponent(resumeId)}`, { timeout: ANALYSIS_TIMEOUT })
}

export function getAnalysisTaskStatus(resumeId) {
  const userId = localStorage.getItem('userId')
  if (!userId) return Promise.reject(new Error('请先登录'))
  return get(`/analysis/task/${encodeURIComponent(resumeId)}?userId=${encodeURIComponent(userId)}`, { timeout: ANALYSIS_TIMEOUT })
}

export function retryAnalysisTask(resumeId) {
  const userId = localStorage.getItem('userId')
  if (!userId) return Promise.reject(new Error('请先登录'))
  return post(`/analysis/task/${encodeURIComponent(resumeId)}/retry?userId=${encodeURIComponent(userId)}`, null, { timeout: ANALYSIS_TIMEOUT })
}

const MATCH_TIMEOUT = 180000

export function getMatchByResumeId(resumeId) {
  return get(`/match/resume/${encodeURIComponent(resumeId)}`)
}

function buildMatchRunQuery({ expectedSalary, preferredCity, salaryPriority, cityPriority } = {}) {
  const params = new URLSearchParams()
  if (Number.isFinite(Number(expectedSalary)) && Number(expectedSalary) > 0) {
    params.set('expectedSalary', String(Number(expectedSalary)))
    if ((salaryPriority || '').trim()) params.set('salaryPriority', (salaryPriority || '').trim())
  }
  if ((preferredCity || '').trim()) {
    params.set('preferredCity', (preferredCity || '').trim())
    if ((cityPriority || '').trim()) params.set('cityPriority', (cityPriority || '').trim())
  }
  return params.toString()
}

/** 一键匹配：后端提交后台任务，前端轮询状态后读取 Top10 结果 */
export function runMatchForResume(resumeId, options = {}) {
  const qs = buildMatchRunQuery(options)
  const url = `/match/resume/${encodeURIComponent(resumeId)}/run${qs ? `?${qs}` : ''}`
  return post(url, null, { timeout: 15000 })
}

export function getMatchRunStatus(resumeId, options = {}) {
  const qs = buildMatchRunQuery(options)
  return get(`/match/resume/${encodeURIComponent(resumeId)}/run-status${qs ? `?${qs}` : ''}`)
}

export function applyResume(userId, payload) {
  return post(`/resume-apply?userId=${encodeURIComponent(userId)}`, payload)
}

export function adminListAppliedResumes(adminId, page = 1, size = 10) {
  return get(`/resume-apply/admin/page?adminId=${encodeURIComponent(adminId)}&page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
}

export function adminListAppliedResumesAll(adminId) {
  return get(`/resume-apply/admin?adminId=${encodeURIComponent(adminId)}`)
}

export function listResumeApplications(resumeId, userId) {
  return get(`/resume-apply/${encodeURIComponent(resumeId)}?userId=${encodeURIComponent(userId)}`)
}

export function adminListAppliedResumesPage(adminId, page = 1, size = 10) {
  return get(`/resume-apply/admin/page?adminId=${encodeURIComponent(adminId)}&page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
}

export function getResumeList(userId) {
  return get(`/resume/list?userId=${encodeURIComponent(userId)}`)
}

/** 分页查询简历列表，返回 { list, total } */
export function getResumeListPage(userId, page = 1, size = 10) {
  return get(`/resume/list/page?userId=${encodeURIComponent(userId)}&page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`)
}

export function deleteResume(resumeId, userId) {
  return del(`/resume/${encodeURIComponent(resumeId)}?userId=${encodeURIComponent(userId)}`)
}

export function getResumeById(resumeId) {
  const userId = localStorage.getItem('userId')
  if (!userId) return Promise.reject(new Error('请先登录'))
  return get(`/resume/${encodeURIComponent(resumeId)}?userId=${encodeURIComponent(userId)}`)
}

export function getResumePreviewUrl(resumeId) {
  const userId = localStorage.getItem('userId')
  if (!userId) return Promise.reject(new Error('请先登录'))
  return get(`/resume/${encodeURIComponent(resumeId)}/preview-url?userId=${encodeURIComponent(userId)}`)
}

export function adminGetResumePreviewUrl(resumeId) {
  const adminId = localStorage.getItem('userId')
  if (!adminId) return Promise.reject(new Error('请先登录'))
  return get(`/resume/admin/${encodeURIComponent(resumeId)}/preview-url?adminId=${encodeURIComponent(adminId)}`)
}

export function downloadPdf(id) {
  return downloadBlob(`/pdf/${encodeURIComponent(id)}`)
}

// ---------- PDF 异步导出 ----------
export function startPdfExport(resumeId) {
  const userId = localStorage.getItem('userId')
  if (!userId) return Promise.reject(new Error('请先登录'))
  return post('/pdf/export', { resumeId: Number(resumeId) || resumeId, userId: Number(userId) || userId })
}

export function startPdfExportWithRadar(resumeId, radarImageDataUrl) {
  const userId = localStorage.getItem('userId')
  if (!userId) return Promise.reject(new Error('请先登录'))
  return post('/pdf/export', {
    resumeId: Number(resumeId) || resumeId,
    userId: Number(userId) || userId,
    radarImageDataUrl: radarImageDataUrl || ''
  })
}

export function getPdfExportTask(taskId) {
  return get(`/pdf/task/${encodeURIComponent(taskId)}`)
}

// ---------- 消息（用户端）----------
export function getMessageList(userId) {
  return get(`/message/list?userId=${encodeURIComponent(userId)}`)
}

/** 未读消息数（Redis 缓存） */
export function getUnreadCount(userId) {
  return get(`/message/unread-count?userId=${encodeURIComponent(userId)}`)
}

/** 进入消息页时调用，清零未读 */
export function markMessagesRead(userId) {
  return post(`/message/read?userId=${encodeURIComponent(userId)}`)
}

export function getMyInquiries(userId) {
  return get(`/message/my-inquiries?userId=${encodeURIComponent(userId)}`)
}

export function sendInquiry(userId, payload) {
  return post(`/message/inquiry?userId=${encodeURIComponent(userId)}`, payload)
}

export function acceptMessage(messageId, userId) {
  return put(`/message/${encodeURIComponent(messageId)}/accept?userId=${encodeURIComponent(userId)}`)
}

export function declineMessage(messageId, userId) {
  return put(`/message/${encodeURIComponent(messageId)}/decline?userId=${encodeURIComponent(userId)}`)
}

export function deleteMessage(messageId, userId) {
  return del(`/message/${encodeURIComponent(messageId)}?userId=${encodeURIComponent(userId)}`)
}

// ---------- 消息（管理员端）----------
export function adminSendMessage(senderId, payload) {
  return post(`/admin/messages?senderId=${encodeURIComponent(senderId)}`, payload)
}

export function adminSendInterviewMessage(senderId, payload) {
  return post(`/admin/messages?senderId=${encodeURIComponent(senderId)}`, payload)
}

export function adminListSentMessages(senderId) {
  return get(`/admin/messages?senderId=${encodeURIComponent(senderId)}`)
}

export function adminListInquiries(adminId) {
  return get(`/admin/messages/inquiries?adminId=${encodeURIComponent(adminId)}`)
}

/** 管理员未回复咨询数量（小红点） */
export function adminGetInquiryUnreadCount(adminId) {
  return get(`/admin/messages/inquiries/unread-count?adminId=${encodeURIComponent(adminId)}`)
}

export function adminReplyToInquiry(inquiryId, adminId, content) {
  return post(`/admin/messages/inquiry/${encodeURIComponent(inquiryId)}/reply?adminId=${encodeURIComponent(adminId)}`, { content })
}

export function adminDeleteMessage(messageId, adminId) {
  return del(`/admin/messages/${encodeURIComponent(messageId)}?adminId=${encodeURIComponent(adminId)}`)
}

// ---------- 知识库管理 ----------
/** 知识库文档列表（当前用户） */
export function getKnowledgeDocList(userId) {
  return get(`/knowledge/list?userId=${encodeURIComponent(userId)}`)
}

/** 上传知识库文档（PDF、DOCX、Markdown 等），异步分块与向量化 */
export function uploadKnowledgeDoc(userId, file) {
  return uploadFile('/knowledge/upload', file, { data: { userId: Number(userId) || userId } })
}

/** 手动触发一次索引构建（方案 B） */
export function triggerKnowledgeIndex(userId) {
  return post(`/knowledge/trigger-index?userId=${encodeURIComponent(userId)}`)
}

/** 删除知识库文档 */
export function deleteKnowledgeDoc(docId, userId) {
  return del(`/knowledge/${encodeURIComponent(docId)}?userId=${encodeURIComponent(userId)}`)
}

/** 知识库统计（文档数、分块数等） */
export function getKnowledgeStats(userId) {
  return get(`/knowledge/stats?userId=${encodeURIComponent(userId)}`)
}

/** 基于知识库的流式问答（SSE），POST 问题，返回 ReadableStream；onChunk(text), onSources(snippets[]), onDone(), onError(err) */
export function qaStream(userId, question, docIds = [], { onChunk, onSources, onDone, onError }) {
  const token = localStorage.getItem('token')
  const url = `${API_BASE_URL}/qa/stream`
  fetch(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: token ? `Bearer ${token}` : ''
    },
    body: JSON.stringify({ userId: Number(userId) || userId, question, docIds })
  })
    .then(async res => {
      if (!res.ok) throw new Error(res.statusText || '请求失败')
      const reader = res.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          if (onDone) onDone()
          return
        }
        buffer += decoder.decode(value, { stream: true })
        const lines = buffer.split('\n')
        buffer = lines.pop() || ''
        for (const line of lines) {
          if (line.startsWith('data: ')) {
            const data = line.slice(6).trim()
            if (data === '[DONE]') continue
            try {
              const parsed = JSON.parse(data)
              if (parsed.type === 'sources' && onSources) onSources({
                snippets: parsed.snippets || [],
                chunkCount: parsed.chunkCount ?? 0,
                uploadedDocCount: parsed.uploadedDocCount ?? 0,
                indexingTriggered: parsed.indexingTriggered ?? false
              })
              else if (parsed.content && onChunk) onChunk(parsed.content)
            } catch (_) {}
          }
        }
      }
    })
    .catch(err => {
      if (onError) onError(err)
    })
}
