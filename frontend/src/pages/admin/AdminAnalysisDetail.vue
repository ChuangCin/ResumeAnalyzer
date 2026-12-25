<script setup>
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
import { adminGetAnalysisDetail, adminGetResumePreviewUrl, adminSendMessage } from '../../api/api'
import { ArrowLeft, Bell, Document } from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()
const analysisId = computed(() => route.params.id)
const analysisBasePath = computed(() => route.path.startsWith('/enterprise-admin') ? '/enterprise-admin/analysis' : '/system-admin/analysis')
const isEnterprisePage = computed(() => route.path.startsWith('/enterprise-admin'))

const detail = ref(null)
const loading = ref(false)
const error = ref('')
const pdfLoading = ref(false)
const sendDialog = ref(false)
const sendLoading = ref(false)
const sendError = ref('')
const sendSuccess = ref('')
const sendTitle = ref('面试通知')
const sendContent = ref('')
const radarChartRef = ref(null)
let radarInstance = null
let radarResizeObserver = null

const advantages = computed(() => {
  const h = detail.value?.highlights
  if (!h || typeof h !== 'string') return []
  return h.split(/[,，。、；;]/).map(s => s.trim()).filter(Boolean)
})

const scoreItems = computed(() => {
  if (!detail.value) return []
  const d = detail.value
  return [
    { label: '项目经验', value: d.experienceScore ?? 0, max: 40 },
    { label: '技能匹配', value: d.skillScore ?? 0, max: 20 },
    { label: '内容完整性', value: d.completenessScore ?? 0, max: 15 },
    { label: '结构清晰度', value: d.structureScore ?? 0, max: 15 },
    { label: '表达专业性', value: d.expressionScore ?? 0, max: 10 }
  ]
})

function percentage(value, max) {
  if (!max || max <= 0) return 0
  const n = Number(value)
  return Number.isFinite(n) ? Math.max(0, Math.min(100, Math.round((n / max) * 100))) : 0
}

function disposeRadarChart() {
  if (radarResizeObserver) {
    radarResizeObserver.disconnect()
    radarResizeObserver = null
  }
  if (radarInstance) {
    radarInstance.dispose()
    radarInstance = null
  }
}

function initRadarChart() {
  if (!radarChartRef.value || !detail.value) return
  disposeRadarChart()

  radarInstance = echarts.init(radarChartRef.value)
  const d = detail.value
  const maxValues = [10, 20, 15, 15, 40]
  const rawValues = [
    d.expressionScore ?? 0,
    d.skillScore ?? 0,
    d.completenessScore ?? 0,
    d.structureScore ?? 0,
    d.experienceScore ?? 0
  ]
  const values = rawValues.map((v, i) => (maxValues[i] > 0 ? (Number(v) / maxValues[i]) * 100 : 0))
  const indicators = [
    { name: '表达专业性', max: 100 },
    { name: '技能匹配', max: 100 },
    { name: '内容完整性', max: 100 },
    { name: '结构清晰度', max: 100 },
    { name: '项目经验', max: 100 }
  ]

  radarInstance.setOption({
    tooltip: {
      trigger: 'item',
      formatter: () =>
        indicators
          .map((ind, i) => `${ind.name}: ${rawValues[i]}/${maxValues[i]}`)
          .join('<br/>')
    },
    radar: {
      indicator: indicators,
      shape: 'polygon',
      splitNumber: 4,
      axisName: {
        color: '#64748b',
        fontSize: 12
      },
      splitArea: {
        areaStyle: { color: ['rgba(148,163,184,0.06)', 'rgba(148,163,184,0.12)'] }
      },
      splitLine: {
        lineStyle: { color: 'rgba(148,163,184,0.3)' }
      },
      axisLine: {
        lineStyle: { color: 'rgba(148,163,184,0.4)' }
      }
    },
    series: [
      {
        type: 'radar',
        data: [
          {
            value: values,
            name: '综合评分',
            areaStyle: { color: 'rgba(99,102,241,0.32)' },
            lineStyle: { color: '#6366f1', width: 2 },
            itemStyle: { color: '#6366f1' }
          }
        ]
      }
    ]
  })
  radarInstance.resize()
  radarResizeObserver = new ResizeObserver(() => resizeRadarChart())
  radarResizeObserver.observe(radarChartRef.value)
}

async function scheduleRadarChart() {
  await nextTick()
  requestAnimationFrame(() => {
    initRadarChart()
    setTimeout(() => resizeRadarChart(), 80)
  })
}

async function fetchDetail() {
  const id = analysisId.value
  if (!id) return
  loading.value = true
  error.value = ''
  detail.value = null
  disposeRadarChart()
  try {
    const data = await adminGetAnalysisDetail(id)
    detail.value = data
    loading.value = false
    await scheduleRadarChart()
  } catch (e) {
    error.value = e.message || '加载详情失败'
    loading.value = false
  }
}

function formatTime(t) {
  if (!t) return '--'
  const d = new Date(t)
  return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN')
}

async function openPdf() {
  const resumeId = detail.value?.resumeId
  if (!resumeId) return
  pdfLoading.value = true
  try {
    const data = await adminGetResumePreviewUrl(resumeId)
    if (!data?.previewUrl) {
      ElMessage.warning('当前简历暂无可预览链接')
      return
    }
    window.open(data.previewUrl, '_blank', 'noopener,noreferrer')
  } catch (e) {
    ElMessage.error(e.message || '打开简历失败')
  } finally {
    pdfLoading.value = false
  }
}

function openSendDialog() {
  if (!detail.value?.resumeId) {
    ElMessage.warning('缺少简历信息，无法发送邀请')
    return
  }
  const jobName = detail.value.jobName || (detail.value.jobId ? `岗位 ${detail.value.jobId}` : '相关岗位')
  const username = detail.value.username || '同学'
  sendTitle.value = '面试通知'
  sendContent.value = `您好，${username}。${jobName} 岗位已查看您的简历，现邀请您参加面试。请您收到后在系统消息中确认是否参加。`
  sendError.value = ''
  sendSuccess.value = ''
  sendDialog.value = true
}

async function submitSend() {
  const senderId = localStorage.getItem('userId')
  if (!senderId) {
    sendError.value = '请先登录'
    return
  }
  const title = (sendTitle.value || '').trim()
  if (!title) {
    sendError.value = '请输入通知标题'
    return
  }
  sendLoading.value = true
  sendError.value = ''
  sendSuccess.value = ''
  try {
    await adminSendMessage(senderId, {
      receiverId: detail.value?.userId,
      resumeId: detail.value?.resumeId,
      jobId: detail.value?.jobId,
      title,
      content: (sendContent.value || '').trim()
    })
    sendSuccess.value = '已发送面试通知'
    ElMessage.success('已发送面试邀请')
    setTimeout(() => {
      sendDialog.value = false
      sendSuccess.value = ''
    }, 800)
  } catch (e) {
    sendError.value = e.message || '发送失败'
  } finally {
    sendLoading.value = false
  }
}

function resizeRadarChart() {
  radarInstance?.resize()
}

watch(analysisId, () => fetchDetail(), { immediate: true })

window.addEventListener('resize', resizeRadarChart)

onUnmounted(() => {
  window.removeEventListener('resize', resizeRadarChart)
  disposeRadarChart()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-header admin-detail-header">
      <button type="button" class="admin-back-btn" @click="router.push(analysisBasePath)">
        <el-icon><ArrowLeft /></el-icon>
        返回分析列表
      </button>
      <button
        v-if="isEnterprisePage && detail"
        type="button"
        class="admin-invite-btn"
        @click="openSendDialog"
      >
        <el-icon><Bell /></el-icon>
        发送面试邀请
      </button>
    </div>

    <div v-if="error" class="admin-error">{{ error }}</div>
    <div v-else-if="loading" class="admin-loading">加载中…</div>

    <template v-else-if="detail">
      <div class="admin-card admin-detail-card">
        <div class="admin-detail-row">
          <span class="admin-detail-label">用户名</span>
          <span class="admin-detail-value">{{ detail.username || '--' }}</span>
        </div>
        <div class="admin-detail-row">
          <span class="admin-detail-label">关联岗位</span>
          <span class="admin-detail-value">{{ detail.jobName || detail.jobId || '--' }}</span>
        </div>
        <div class="admin-detail-row admin-detail-score-row">
          <span class="admin-detail-label">综合得分</span>
          <span
            class="admin-detail-score"
            :class="(detail.score >= 80 ? 'admin-detail-score--high' : detail.score >= 60 ? 'admin-detail-score--mid' : 'admin-detail-score--low')"
          >
            {{ detail.score ?? '--' }} / 100
          </span>
        </div>
        <div class="admin-detail-row">
          <span class="admin-detail-label">分析时间</span>
          <span class="admin-detail-value">{{ formatTime(detail.createTime) }}</span>
        </div>
        <div class="admin-detail-block">
          <h4 class="admin-detail-block-title">核心评价摘要</h4>
          <p class="admin-detail-summary">{{ detail.summary || '--' }}</p>
        </div>
        <div v-if="advantages.length" class="admin-detail-block">
          <h4 class="admin-detail-block-title">优势亮点</h4>
          <div class="admin-detail-tags">
            <span v-for="(item, i) in advantages" :key="i" class="admin-detail-tag">{{ item }}</span>
          </div>
        </div>
        <div class="admin-detail-block">
          <h4 class="admin-detail-block-title">多维评分</h4>
          <div class="admin-score-panel">
            <div ref="radarChartRef" class="admin-radar-chart"></div>
            <div class="admin-detail-bars">
              <div v-for="(item, i) in scoreItems" :key="i" class="admin-detail-bar">
                <div class="admin-detail-bar-head">
                  <span class="admin-detail-bar-label">{{ item.label }}</span>
                  <span class="admin-detail-bar-value">{{ item.value }}/{{ item.max }}</span>
                </div>
                <div class="admin-detail-bar-track">
                  <div class="admin-detail-bar-fill" :style="{ width: percentage(item.value, item.max) + '%' }"></div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="admin-card admin-detail-card">
        <h4 class="admin-detail-block-title">简历</h4>
        <p class="admin-detail-desc">查看该用户上传的简历文件（PDF）</p>
        <button type="button" class="primary-btn" :disabled="!detail.resumeId || pdfLoading" @click="openPdf">
          <el-icon><Document /></el-icon>
          {{ pdfLoading ? '打开中...' : '查看简历 PDF' }}
        </button>
      </div>

    </template>

    <Teleport to="body">
      <div v-if="sendDialog" class="admin-modal-mask" @click.self="sendDialog = false">
        <div class="admin-send-box">
          <div class="admin-send-head">
            <h3>发送面试邀请</h3>
            <button type="button" class="admin-send-close" @click="sendDialog = false">关闭</button>
          </div>
          <div class="admin-send-tip">
            将向候选人 {{ detail?.username || '--' }} 发送面试通知
          </div>
          <div class="admin-send-row">
            <label>通知标题</label>
            <input v-model="sendTitle" class="admin-send-input" type="text" placeholder="请输入标题" />
          </div>
          <div class="admin-send-row">
            <label>通知内容</label>
            <textarea v-model="sendContent" class="admin-send-input admin-send-textarea" rows="4" placeholder="请输入通知内容"></textarea>
          </div>
          <p v-if="sendError" class="admin-send-error">{{ sendError }}</p>
          <p v-if="sendSuccess" class="admin-send-success">{{ sendSuccess }}</p>
          <div class="admin-send-actions">
            <button type="button" class="admin-btn" @click="sendDialog = false">取消</button>
            <button type="button" class="admin-btn admin-btn--primary" :disabled="sendLoading" @click="submitSend">
              {{ sendLoading ? '发送中...' : '发送通知' }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.admin-detail-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.admin-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #fff;
  color: #475569;
  font-size: 14px;
  cursor: pointer;
}

.admin-back-btn:hover {
  background: #f8fafc;
  color: #334155;
}

.admin-invite-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border: 1px solid #4f46e5;
  border-radius: 10px;
  background: #4f46e5;
  color: #fff;
  font-size: 14px;
  cursor: pointer;
}

.admin-invite-btn:hover {
  background: #4338ca;
  border-color: #4338ca;
}

.admin-detail-card {
  margin-bottom: 20px;
}

.admin-detail-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

.admin-detail-label {
  font-size: 14px;
  color: #64748b;
  min-width: 90px;
}

.admin-detail-value {
  font-size: 14px;
  color: #1e293b;
}

.admin-detail-score-row .admin-detail-value { display: none; }
.admin-detail-score {
  font-size: 18px;
  font-weight: 600;
}

.admin-detail-score--high { color: #22c55e; }
.admin-detail-score--mid { color: #f59e0b; }
.admin-detail-score--low { color: #ef4444; }

.admin-detail-block {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid #f1f5f9;
}

.admin-detail-block-title {
  font-size: 14px;
  font-weight: 600;
  color: #334155;
  margin: 0 0 10px;
}

.admin-detail-summary {
  font-size: 14px;
  color: #475569;
  line-height: 1.6;
  margin: 0;
}

.admin-detail-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.admin-detail-tag {
  padding: 4px 12px;
  border-radius: 999px;
  background: #eef2ff;
  color: #4f46e5;
  font-size: 13px;
}

.admin-score-panel {
  display: grid;
  grid-template-columns: minmax(260px, 1fr) minmax(260px, 1fr);
  gap: 18px;
  align-items: center;
}

.admin-radar-chart {
  width: 100%;
  height: 280px;
  min-width: 0;
}

.admin-detail-bars {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.admin-detail-bar {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  color: #475569;
}

.admin-detail-bar-head {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.admin-detail-bar-label { font-weight: 500; }
.admin-detail-bar-value { color: #64748b; }

.admin-detail-bar-track {
  height: 8px;
  border-radius: 999px;
  background: #e2e8f0;
  overflow: hidden;
}

.admin-detail-bar-fill {
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #6366f1, #8b5cf6);
}

.admin-detail-desc {
  font-size: 14px;
  color: #64748b;
  margin: 0 0 12px;
}

.admin-modal-mask {
  position: fixed;
  inset: 0;
  z-index: 10000;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background: rgba(15, 23, 42, 0.45);
}

.admin-send-box {
  width: min(520px, 100%);
  padding: 18px;
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 25px 50px -12px rgba(15, 23, 42, 0.28);
}

.admin-send-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.admin-send-head h3 {
  margin: 0;
  font-size: 18px;
  color: #1e293b;
}

.admin-send-close {
  border: none;
  border-radius: 10px;
  background: #f1f5f9;
  color: #334155;
  padding: 8px 12px;
  cursor: pointer;
}

.admin-send-tip {
  margin-bottom: 14px;
  font-size: 13px;
  color: #64748b;
}

.admin-send-row {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 14px;
}

.admin-send-row label {
  font-size: 13px;
  font-weight: 600;
  color: #334155;
}

.admin-send-input {
  width: 100%;
  box-sizing: border-box;
  padding: 10px 12px;
  border: 1px solid #dbe2ea;
  border-radius: 10px;
  font-size: 14px;
  outline: none;
}

.admin-send-input:focus {
  border-color: #6366f1;
  box-shadow: 0 0 0 3px rgba(99, 102, 241, 0.12);
}

.admin-send-textarea {
  min-height: 100px;
  resize: vertical;
}

.admin-send-error,
.admin-send-success {
  margin: 0 0 10px;
  font-size: 13px;
}

.admin-send-error { color: #dc2626; }
.admin-send-success { color: #059669; }

.admin-send-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.admin-btn {
  border: none;
  border-radius: 10px;
  padding: 8px 12px;
  background: #f1f5f9;
  color: #334155;
  cursor: pointer;
  font-size: 13px;
}

.admin-btn--primary {
  background: #4f46e5;
  color: #fff;
}

.admin-btn--primary:disabled {
  opacity: 0.65;
  cursor: not-allowed;
}

@media (max-width: 860px) {
  .admin-score-panel {
    grid-template-columns: 1fr;
  }
}
</style>
