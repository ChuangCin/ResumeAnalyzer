<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAnalysisByResumeId, getAnalysisTaskStatus, retryAnalysisTask, getMatchByResumeId, runMatchForResume, getMatchRunStatus, startPdfExportWithRadar, getPdfExportTask, getResumeById } from '../api/api'
import { escapeHtml, formatAiRichText } from '../utils/formatAiRichText'
import * as echarts from 'echarts'
import { ArrowLeft, Download, Document, Position } from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()
const resumeId = computed(() => route.params.id || '1')

const activeTab = ref('analysis')
const loading = ref(false)
const error = ref('')
const taskStatus = ref('')
const taskStageText = ref('')
const taskProgress = ref(0)
const analysis = ref(null)
const resumeInfo = ref(null)
const radarChartRef = ref(null)
let chartInstance = null

const matchLoading = ref(false)
const matchError = ref('')
const matchList = ref([])
const matchRunning = ref(false)
const matchBarChartRef = ref(null)
let matchBarChartInstance = null
const MATCH_TOP_LIMIT = 10
const matchPreference = ref({
  expectedSalary: '',
  preferredCity: '',
  salaryPriority: 'medium',
  cityPriority: 'medium'
})
const preferenceApplied = ref(false)
const preferenceScopeIds = ref(new Set())

const priorityOptions = [
  { label: '高', value: 'high' },
  { label: '中', value: 'medium' },
  { label: '低', value: 'low' }
]

function preferenceResultKey(id = resumeId.value) {
  return `matchPreferenceResult:${localStorage.getItem('userId') || ''}:${id}`
}

function matchRowKey(row) {
  return String(row?.jobId ?? row?.id ?? '')
}

function matchFinalScore(row) {
  const preferenceScore = Number(row?.preferenceFinalScore)
  if (preferenceApplied.value && Number.isFinite(preferenceScore) && preferenceScore > 0) return preferenceScore
  const finalScore = Number(row?.finalScore)
  if (Number.isFinite(finalScore) && finalScore > 0) return finalScore
  const matchScore = Number(row?.matchScore)
  return Number.isFinite(matchScore) ? matchScore : 0
}

function confidenceLevel(row) {
  const level = row?.confidenceLevel
  if (level) return level
  const score = matchFinalScore(row)
  if (score >= 85) return 'high'
  if (score >= 70) return 'medium'
  if (score >= 55) return 'low'
  return 'weak'
}

function confidenceText(row) {
  if (row?.confidenceText) return row.confidenceText
  const score = matchFinalScore(row)
  if (score >= 85) return '高信心推荐'
  if (score >= 70) return '较高信心'
  if (score >= 55) return '可作为备选'
  return '谨慎参考'
}

const validMatchList = computed(() => {
  const list = Array.isArray(matchList.value) ? matchList.value : []
  return list
    .filter(row => !preferenceApplied.value || preferenceScopeIds.value.has(row.id || row.jobId))
    .filter(row => matchFinalScore(row) > 0)
    .sort((a, b) => matchFinalScore(b) - matchFinalScore(a))
    .slice(0, MATCH_TOP_LIMIT)
})

function hasSalaryPreference(preference = matchPreference.value) {
  const expected = Number(preference?.expectedSalary)
  return Number.isFinite(expected) && expected > 0
}

function hasCityPreference(preference = matchPreference.value) {
  return !!String(preference?.preferredCity || '').trim()
}

function hasAnyPreference(preference = matchPreference.value) {
  return hasSalaryPreference(preference) || hasCityPreference(preference)
}

function currentMatchOptions() {
  return {
    expectedSalary: matchPreference.value.expectedSalary,
    preferredCity: matchPreference.value.preferredCity,
    salaryPriority: matchPreference.value.salaryPriority,
    cityPriority: matchPreference.value.cityPriority
  }
}

function normalizeCity(v) {
  return String(v || '').trim().toLowerCase()
}

function scoreCityPreference(jobCity, preferredCity) {
  const target = normalizeCity(preferredCity)
  const city = normalizeCity(jobCity)
  if (!target) return null
  if (!city) return 20
  if (city === target) return 100
  if (city.includes(target) || target.includes(city)) return 85
  return 35
}

function scoreSalaryPreference(salaryMin, salaryMax, expectedSalary) {
  const expected = Number(expectedSalary)
  if (!Number.isFinite(expected) || expected <= 0) return null
  const min = Number(salaryMin)
  const max = Number(salaryMax)
  if (!Number.isFinite(min) || !Number.isFinite(max) || min <= 0 || max <= 0 || min > max) return 45
  if (expected >= min && expected <= max) return 100
  if (expected < min) {
    const ratio = (min - expected) / min
    return Math.max(20, Math.round(95 - ratio * 120))
  }
  const ratio = (expected - max) / expected
  return Math.max(20, Math.round(95 - ratio * 120))
}

function priorityWeight(priority) {
  if (priority === 'high') return 3
  if (priority === 'low') return 1
  return 2
}

function computePreferenceScore(row) {
  let totalWeight = 4
  let weighted = matchFinalScoreWithoutPreference(row) * 4
  const salaryScore = scoreSalaryPreference(row?.salaryMin, row?.salaryMax, matchPreference.value.expectedSalary)
  const cityScore = scoreCityPreference(row?.jobCity, matchPreference.value.preferredCity)
  if (salaryScore != null) {
    const weight = priorityWeight(matchPreference.value.salaryPriority)
    totalWeight += weight
    weighted += salaryScore * weight
  }
  if (cityScore != null) {
    const weight = priorityWeight(matchPreference.value.cityPriority)
    totalWeight += weight
    weighted += cityScore * weight
  }
  return {
    preferenceFinalScore: Math.round(weighted / Math.max(1, totalWeight)),
    preferenceSalaryScore: salaryScore,
    preferenceCityScore: cityScore
  }
}

function matchFinalScoreWithoutPreference(row) {
  const finalScore = Number(row?.finalScore)
  if (Number.isFinite(finalScore) && finalScore > 0) return finalScore
  const matchScore = Number(row?.matchScore)
  return Number.isFinite(matchScore) ? matchScore : 0
}

function applyPreferenceToTopMatches() {
  if (!validMatchList.value.length || !hasAnyPreference()) return
  const topIds = new Set(validMatchList.value.map(row => row.id || row.jobId))
  preferenceScopeIds.value = topIds
  const syncedRows = []
  matchList.value = matchList.value.map(row => {
    const key = row.id || row.jobId
    if (!topIds.has(key)) return row
    const computed = computePreferenceScore(row)
    const updated = {
      ...row,
      ...computed,
      finalScore: computed.preferenceFinalScore,
      salaryMatchScore: computed.preferenceSalaryScore ?? row.salaryMatchScore,
      cityMatchScore: computed.preferenceCityScore ?? row.cityMatchScore,
      expectedSalary: hasSalaryPreference() ? Number(matchPreference.value.expectedSalary) : row.expectedSalary,
      preferredCity: hasCityPreference() ? matchPreference.value.preferredCity : row.preferredCity,
      salaryPriority: matchPreference.value.salaryPriority,
      cityPriority: matchPreference.value.cityPriority
    }
    syncedRows.push(updated)
    return updated
  })
  preferenceApplied.value = true
  savePreferenceResult(syncedRows)
}

function resetPreferenceApplied() {
  preferenceApplied.value = false
  preferenceScopeIds.value = new Set()
  matchList.value = matchList.value.map(row => {
    const copy = { ...row }
    delete copy.preferenceFinalScore
    delete copy.preferenceSalaryScore
    delete copy.preferenceCityScore
    return copy
  })
}

function savePreferenceResult(rows) {
  if (!rows?.length) return
  localStorage.setItem(preferenceResultKey(), JSON.stringify({
    resumeId: resumeId.value,
    updatedAt: Date.now(),
    preference: { ...matchPreference.value },
    rows: [...rows].sort((a, b) => matchFinalScore(b) - matchFinalScore(a)).slice(0, MATCH_TOP_LIMIT)
  }))
}

function clearPreferenceResult() {
  localStorage.removeItem(preferenceResultKey())
}

function applyStoredPreferenceResult(list) {
  try {
    const raw = localStorage.getItem(preferenceResultKey())
    if (!raw) return list
    const payload = JSON.parse(raw)
    const rows = Array.isArray(payload?.rows) ? payload.rows : []
    if (!rows.length) return list
    if (payload.preference && typeof payload.preference === 'object') {
      matchPreference.value = {
        expectedSalary: payload.preference.expectedSalary || '',
        preferredCity: payload.preference.preferredCity || '',
        salaryPriority: payload.preference.salaryPriority || 'medium',
        cityPriority: payload.preference.cityPriority || 'medium'
      }
    }
    const storedByKey = new Map(rows.map(row => [matchRowKey(row), row]))
    const scope = new Set()
    const merged = list.map(row => {
      const stored = storedByKey.get(matchRowKey(row))
      if (!stored) return row
      const id = row.id || row.jobId
      scope.add(id)
      return { ...row, ...stored, id: row.id, jobId: row.jobId ?? stored.jobId }
    })
    preferenceScopeIds.value = scope
    preferenceApplied.value = scope.size > 0
    return merged
  } catch (_) {
    return list
  }
}

function displaySalaryScore(row) {
  if (preferenceApplied.value && row?.preferenceSalaryScore != null) return row.preferenceSalaryScore
  return row?.salaryMatchScore ?? '--'
}

function displayCityScore(row) {
  if (preferenceApplied.value && row?.preferenceCityScore != null) return row.preferenceCityScore
  return row?.cityMatchScore ?? '--'
}

function hydratePreferenceFromMatches(list) {
  const withPreference = Array.isArray(list)
    ? list.find(item => item?.expectedSalary || item?.preferredCity)
    : null
  if (!withPreference) return
  if ((!matchPreference.value.expectedSalary || Number(matchPreference.value.expectedSalary) <= 0) && withPreference.expectedSalary) {
    matchPreference.value.expectedSalary = withPreference.expectedSalary
  }
  if (!matchPreference.value.preferredCity && withPreference.preferredCity) {
    matchPreference.value.preferredCity = withPreference.preferredCity
  }
  if (withPreference.salaryPriority) matchPreference.value.salaryPriority = withPreference.salaryPriority
  if (withPreference.cityPriority) matchPreference.value.cityPriority = withPreference.cityPriority
}

const scoreItems = computed(() => {
  if (!analysis.value) return []
  const a = analysis.value
  const items = [
    { label: '项目经验', value: a.experienceScore ?? 0, max: 40, color: '#8b5cf6' },
    { label: '技能匹配', value: a.skillScore ?? 0, max: 20, color: '#3b82f6' },
    { label: '内容完整性', value: a.completenessScore ?? 0, max: 15, color: '#22c55e' },
    { label: '结构清晰度', value: a.structureScore ?? 0, max: 15, color: '#06b6d4' },
    { label: '表达专业性', value: a.expressionScore ?? 0, max: 10, color: '#f59e0b' }
  ]
  return items
})

const advantages = computed(() => {
  const h = analysis.value?.highlights
  if (!h || typeof h !== 'string') return []
  return h
    .split(/[,，。、；;]/)
    .map(s => s.trim())
    .filter(Boolean)
})

// 改进建议：高/中/低，兼容 category 字段
const suggestionHigh = computed(() => {
  const arr = analysis.value?.suggestions?.high
  return Array.isArray(arr) ? arr : []
})
const suggestionMedium = computed(() => {
  const arr = analysis.value?.suggestions?.medium
  return Array.isArray(arr) ? arr : []
})
const suggestionLow = computed(() => {
  const arr = analysis.value?.suggestions?.low
  return Array.isArray(arr) ? arr : []
})
const suggestionTotal = computed(() => {
  return suggestionHigh.value.length + suggestionMedium.value.length + suggestionLow.value.length
})

function normalizeAnalysis(raw) {
  if (!raw || typeof raw !== 'object') return raw
  if (typeof raw.suggestions === 'string') {
    try {
      raw = { ...raw, suggestions: JSON.parse(raw.suggestions) }
    } catch (_) {
      raw = { ...raw, suggestions: { high: [], medium: [], low: [] } }
    }
  }
  return raw
}

async function ensureAnalysis(id) {
  const deadline = Date.now() + 120000
  while (Date.now() < deadline) {
    const statusResp = await getAnalysisTaskStatus(id)
    const st = statusResp?.status || 'PENDING'
    taskStatus.value = st
    taskStageText.value = statusResp?.stageText || statusLabel(st)
    taskProgress.value = Number.isFinite(Number(statusResp?.progress)) ? Number(statusResp.progress) : progressOfStatus(st)
    if (st === 'COMPLETED') {
      const data = await getAnalysisByResumeId(id)
      const raw = Array.isArray(data) ? data[0] : data
      return normalizeAnalysis(raw)
    }
    if (st === 'FAILED') {
      throw new Error(statusResp?.errorMsg || '分析任务失败，请点击重试')
    }
    await new Promise(r => setTimeout(r, 1200))
  }
  throw new Error('分析处理中，请稍后刷新')
}

function statusLabel(status) {
  if (status === 'PENDING') return '排队中'
  if (status === 'PROCESSING') return '准备分析'
  if (status === 'AI_ANALYZING') return 'AI 分析中'
  if (status === 'SAVING') return '保存分析结果'
  if (status === 'COMPLETED') return '分析完成'
  if (status === 'FAILED') return '分析失败'
  return '排队中'
}

function progressOfStatus(status) {
  if (status === 'PENDING') return 15
  if (status === 'PROCESSING') return 30
  if (status === 'AI_ANALYZING') return 65
  if (status === 'SAVING') return 90
  if (status === 'COMPLETED') return 100
  if (status === 'FAILED') return 100
  return 10
}

async function handleRetryAnalysis() {
  try {
    await retryAnalysisTask(resumeId.value)
    error.value = ''
    taskStatus.value = 'PENDING'
    await fetchAnalysis(resumeId.value)
  } catch (e) {
    error.value = e.message || '重试失败'
  }
}

async function fetchAnalysis(id) {
  if (!id) return
  loading.value = true
  error.value = ''
  taskStatus.value = ''
  taskStageText.value = ''
  taskProgress.value = 0
  analysis.value = null
  resumeInfo.value = null

  try {
    const [raw, resume] = await Promise.all([ensureAnalysis(id), getResumeById(id).catch(() => null)])
    resumeInfo.value = resume && typeof resume === 'object' ? resume : null
    if (raw && typeof raw === 'object') {
      analysis.value = raw
      if (activeTab.value === 'match') fetchMatch(id)
    } else {
      throw new Error('无分析数据')
    }
  } catch (e) {
    error.value = e.message || '加载分析结果失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function formatTime(t) {
  if (!t) return '--'
  const d = new Date(t)
  if (isNaN(d.getTime())) return t
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  const h = String(d.getHours()).padStart(2, '0')
  const min = String(d.getMinutes()).padStart(2, '0')
  return `${y}/${m}/${day} ${h}:${min}`
}

function percentage(value, max) {
  if (!max || max <= 0) return 0
  return Math.round((value / max) * 100)
}

function initRadarChart() {
  if (!radarChartRef.value || !analysis.value) return
  if (chartInstance) chartInstance.dispose()

  chartInstance = echarts.init(radarChartRef.value)
  const a = analysis.value

  const maxValues = [10, 20, 15, 15, 40]
  const rawValues = [
    a.expressionScore ?? 0,
    a.skillScore ?? 0,
    a.completenessScore ?? 0,
    a.structureScore ?? 0,
    a.experienceScore ?? 0
  ]
  const values = rawValues.map((v, i) => (maxValues[i] > 0 ? (v / maxValues[i]) * 100 : 0))

  const indicators = [
    { name: '表达专业性', max: 100 },
    { name: '技能匹配', max: 100 },
    { name: '内容完整性', max: 100 },
    { name: '结构清晰度', max: 100 },
    { name: '项目经验', max: 100 }
  ]

  chartInstance.setOption({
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
      alignTicks: false,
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
            areaStyle: { color: 'rgba(139,92,246,0.35)' },
            lineStyle: { color: '#8b5cf6', width: 2 },
            itemStyle: { color: '#8b5cf6' }
          }
        ]
      }
    ]
  })
}

function resizeChart() {
  chartInstance?.resize()
}

const matchAverageScore = computed(() => {
  const list = validMatchList.value
  if (!list.length) return null
  const sum = list.reduce((s, m) => s + matchFinalScore(m), 0)
  return Math.round(sum / list.length)
})

async function fetchMatch(id) {
  if (!id) return
  matchLoading.value = true
  matchError.value = ''
  matchList.value = []
  try {
    const data = await getMatchByResumeId(id)
    const list = Array.isArray(data) ? data : []
    matchList.value = applyStoredPreferenceResult(list)
    hydratePreferenceFromMatches(matchList.value)
  } catch (e) {
    matchError.value = e.message || '加载岗位匹配失败'
  } finally {
    matchLoading.value = false
  }
}

async function waitMatchFinished(id, options = {}) {
  const deadline = Date.now() + 180000
  while (Date.now() < deadline) {
    const status = await getMatchRunStatus(id, options)
    if (status?.failed) throw new Error(status.error || '匹配失败')
    if (status?.completed && !status?.running) return status
    await new Promise(resolve => setTimeout(resolve, 1500))
  }
  throw new Error('岗位匹配仍在处理中，请稍后刷新')
}

async function runMatchAndRefresh() {
  const id = resumeId.value
  if (!id || matchRunning.value) return
  matchRunning.value = true
  matchError.value = ''
  try {
    resetPreferenceApplied()
    clearPreferenceResult()
    await runMatchForResume(id)
    await waitMatchFinished(id)
    await fetchMatch(id)
  } catch (e) {
    matchError.value = e.message || '提交岗位匹配失败'
  } finally {
    matchRunning.value = false
  }
}

function initMatchBarChart() {
  if (!matchBarChartRef.value || !validMatchList.value?.length) return
  if (matchBarChartInstance) matchBarChartInstance.dispose()
  matchBarChartInstance = echarts.init(matchBarChartRef.value)
  const names = validMatchList.value.map((m, i) => `${i + 1}. ${m.jobName || '岗位'}`)
  const scores = validMatchList.value.map(m => matchFinalScore(m))
  matchBarChartInstance.setOption({
    tooltip: {
      trigger: 'axis',
      formatter(params) {
        const p = Array.isArray(params) ? params[0] : params
        const row = validMatchList.value[p?.dataIndex || 0]
        if (!row) return ''
        return [
          `<strong>${row.jobName || '岗位'}</strong>`,
          `最终匹配分：${matchFinalScore(row)}`,
          `岗位匹配分：${row.matchScore ?? '--'}`,
          `技能命中分：${row.skillMatchScore ?? '--'}`,
          `硬性条件分：${row.hardRequirementScore ?? '--'}`,
          `薪资匹配分：${displaySalaryScore(row)}`,
          `城市匹配分：${displayCityScore(row)}`,
          `建议可信度：${confidenceText(row)}`
        ].join('<br/>')
      }
    },
    grid: { left: '6%', right: '4%', top: '8%', bottom: '20%', containLabel: true },
    xAxis: {
      type: 'category',
      data: names,
      axisLabel: {
        rotate: names.length > 4 ? 28 : 0,
        width: 90,
        overflow: 'truncate'
      }
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      axisLabel: { formatter: '{value}' }
    },
    series: [
      {
        type: 'bar',
        data: scores,
        label: {
          show: true,
          position: 'top',
          color: '#475569',
          fontWeight: 700
        },
        itemStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: '#8b5cf6' },
            { offset: 1, color: '#6366f1' }
          ])
        },
        barWidth: '50%'
      }
    ]
  })
}

function resizeMatchBarChart() {
  matchBarChartInstance?.resize()
}

const exportPdfLoading = ref(false)
const exportPdfTip = ref('')

function buildPdfHtml() {
  const a = analysis.value
  if (!a) return ''
  const chartDataUrl = chartInstance ? chartInstance.getDataURL({ type: 'png', pixelRatio: 2 }) : ''
  const scoreRows = scoreItems.value
    .map(
      item =>
        `<tr><td style="padding:6px 12px;border-bottom:1px solid #e2e8f0;">${item.label}</td><td style="padding:6px 12px;border-bottom:1px solid #e2e8f0;">${item.value}/${item.max}</td></tr>`
    )
    .join('')
  const advantageTags = advantages.value
    .map(v => `<span style="display:inline-block;margin:4px 6px 4px 0;padding:4px 10px;font-size:12px;color:#166534;background:#dcfce7;border-radius:999px;">${escapeHtml(v)}</span>`)
    .join('')
  const highList = suggestionHigh.value
    .map(
      item =>
        `<div style="margin-bottom:12px;padding:12px;border-left:3px solid #dc2626;background:#fef2f2;border-radius:8px;">
          ${item.category ? `<span style="font-size:11px;color:#fff;background:#dc2626;padding:2px 6px;border-radius:4px;">${formatAiRichText(item.category)}</span><br/>` : ''}
          <div style="font-size:13px;font-weight:600;margin-bottom:4px;">${formatAiRichText(item.title || '')}</div>
          <div style="font-size:12px;color:#475569;line-height:1.5;">${formatAiRichText(item.content || '', true)}</div>
        </div>`
    )
    .join('')
  const mediumList = suggestionMedium.value
    .map(
      item =>
        `<div style="margin-bottom:12px;padding:12px;border-left:3px solid #eab308;background:#fffbeb;border-radius:8px;">
          ${item.category ? `<span style="font-size:11px;color:#1e293b;background:#eab308;padding:2px 6px;border-radius:4px;">${formatAiRichText(item.category)}</span><br/>` : ''}
          <div style="font-size:13px;font-weight:600;margin-bottom:4px;">${formatAiRichText(item.title || '')}</div>
          <div style="font-size:12px;color:#475569;line-height:1.5;">${formatAiRichText(item.content || '', true)}</div>
        </div>`
    )
    .join('')
  const lowList = suggestionLow.value
    .map(
      item =>
        `<div style="margin-bottom:12px;padding:12px;border-left:3px solid #3b82f6;background:#eff6ff;border-radius:8px;">
          ${item.category ? `<span style="font-size:11px;color:#fff;background:#3b82f6;padding:2px 6px;border-radius:4px;">${formatAiRichText(item.category)}</span><br/>` : ''}
          <div style="font-size:13px;font-weight:600;margin-bottom:4px;">${formatAiRichText(item.title || '')}</div>
          <div style="font-size:12px;color:#475569;line-height:1.5;">${formatAiRichText(item.content || '', true)}</div>
        </div>`
    )
    .join('')

  return `
    <div style="font-family:system-ui,'PingFang SC',sans-serif;padding:24px;color:#1e293b;width:752px;min-height:400px;box-sizing:border-box;">
      <h1 style="font-size:20px;margin:0 0 20px;color:#0f766e;">简历分析报告</h1>
      <p style="font-size:12px;color:#64748b;margin:0 0 16px;">分析时间：${escapeHtml(formatTime(a.createTime))}</p>

      <h2 style="font-size:16px;margin:16px 0 8px;color:#334155;">一、核心评价</h2>
      <p style="font-size:14px;line-height:1.7;color:#475569;margin:0 0 12px;padding:12px;background:#f8fafc;border-radius:8px;">${escapeHtml(a.summary || '').replace(/\n/g, '<br/>')}</p>
      <p style="font-size:18px;font-weight:700;color:#0f766e;margin:0 0 16px;">综合得分：${a.score ?? 0}/100</p>

      <h2 style="font-size:16px;margin:16px 0 8px;color:#334155;">二、优势亮点</h2>
      <div style="margin-bottom:16px;">${advantageTags || '—'}</div>

      <h2 style="font-size:16px;margin:16px 0 8px;color:#334155;">三、多维评分</h2>
      ${chartDataUrl ? `<img src="${chartDataUrl}" style="max-width:100%;height:auto;margin-bottom:12px;" alt="雷达图" />` : ''}
      <table style="width:100%;border-collapse:collapse;font-size:13px;">
        <thead><tr style="background:#f8fafc;"><th style="padding:8px 12px;text-align:left;">维度</th><th style="padding:8px 12px;text-align:left;">得分</th></tr></thead>
        <tbody>${scoreRows}</tbody>
      </table>

      ${suggestionTotal.value > 0 ? `
      <h2 style="font-size:16px;margin:20px 0 8px;color:#334155;">四、改进建议（${suggestionTotal.value}条）</h2>
      ${suggestionHigh.value.length ? `<h3 style="font-size:14px;margin:12px 0 6px;color:#dc2626;">高优先级（${suggestionHigh.value.length}）</h3>${highList}` : ''}
      ${suggestionMedium.value.length ? `<h3 style="font-size:14px;margin:12px 0 6px;color:#eab308;">中优先级（${suggestionMedium.value.length}）</h3>${mediumList}` : ''}
      ${suggestionLow.value.length ? `<h3 style="font-size:14px;margin:12px 0 6px;color:#3b82f6;">低优先级（${suggestionLow.value.length}）</h3>${lowList}` : ''}
      ` : ''}
    </div>
  `
}

async function exportAnalysisPdf() {
  if (!analysis.value) return
  exportPdfLoading.value = true
  exportPdfTip.value = '已提交生成任务，正在后台生成（内容多时可能需要几秒）…'
  try {
    const radarImageDataUrl = chartInstance ? chartInstance.getDataURL({ type: 'png', pixelRatio: 2, backgroundColor: '#ffffff' }) : ''
    const res = await startPdfExportWithRadar(resumeId.value, radarImageDataUrl)
    const taskId = res?.taskId
    if (!taskId) throw new Error('未返回任务ID')

    const start = Date.now()
    while (Date.now() - start < 60000) {
      await new Promise(r => setTimeout(r, 1200))
      const task = await getPdfExportTask(taskId)
      const status = task?.status || task?.status === '' ? task.status : task?.status
      if (task?.downloadUrl) {
        window.open(task.downloadUrl, '_blank')
        exportPdfTip.value = ''
        return
      }
      if (status === 'FAILED') {
        throw new Error(task?.error || '生成失败')
      }
      exportPdfTip.value = status === 'RUNNING' ? '生成中…' : '排队中…'
    }
    throw new Error('生成超时，请稍后重试')
  } catch (e) {
    console.error('导出 PDF 失败:', e)
    exportPdfTip.value = e?.message || '导出失败'
  } finally {
    exportPdfLoading.value = false
    setTimeout(() => { if (exportPdfTip.value) exportPdfTip.value = '' }, 5000)
  }
}

function switchTab(tab) {
  activeTab.value = tab
  if (tab === 'match') {
    fetchMatch(resumeId.value)
  }
}

onMounted(() => {
  fetchAnalysis(resumeId.value)
  window.addEventListener('resize', resizeChart)
  window.addEventListener('resize', resizeMatchBarChart)
})

onUnmounted(() => {
  window.removeEventListener('resize', resizeChart)
  window.removeEventListener('resize', resizeMatchBarChart)
  chartInstance?.dispose()
  matchBarChartInstance?.dispose()
})

watch(
  () => [resumeId.value, analysis.value, activeTab.value],
  async () => {
    if (activeTab.value === 'analysis' && analysis.value) {
      await nextTick()
      initRadarChart()
    }
  },
  { flush: 'post' }
)

watch(
  () => [activeTab.value, validMatchList.value],
  async () => {
    if (activeTab.value === 'match' && validMatchList.value?.length) {
      await nextTick()
      initMatchBarChart()
    }
  },
  { flush: 'post' }
)
</script>

<template>
  <div class="analysis-page">
    <!-- Header -->
    <header class="analysis-header">
      <div class="header-left">
        <el-icon class="back-icon" @click="router.push('/upload')"><ArrowLeft /></el-icon>
        <div class="file-info">
          <div class="file-name">{{ resumeInfo?.fileName || '未命名简历' }}</div>
          <div class="upload-time">
            <el-icon><Document /></el-icon>
            上传于 {{ analysis ? formatTime(analysis.createTime) : '--' }}
          </div>
        </div>
      </div>
    </header>

    <!-- Tabs -->
    <div class="analysis-tabs">
      <div
        class="tab-item"
        :class="{ 'tab-item--active': activeTab === 'analysis' }"
        @click="switchTab('analysis')"
      >
        <el-icon><Document /></el-icon>
        简历分析
      </div>
      <div
        class="tab-item"
        :class="{ 'tab-item--active': activeTab === 'match' }"
        @click="switchTab('match')"
      >
        <el-icon><Position /></el-icon>
        岗位匹配
      </div>
    </div>

    <!-- Main: 简历分析 -->
    <template v-if="activeTab === 'analysis'">
      <div v-if="error" class="analysis-error">
        <div>{{ error }}</div>
        <button
          v-if="taskStatus === 'FAILED'"
          type="button"
          class="btn-export"
          style="margin-top: 10px"
          @click="handleRetryAnalysis"
        >
          手动重试
        </button>
      </div>

      <div v-else-if="loading" class="analysis-main analysis-main--loading">
      <div class="card-left">
        <div class="analysis-stage-card">
          <div class="analysis-stage-row">
            <span>{{ taskStageText || statusLabel(taskStatus || 'PENDING') }}</span>
            <strong>{{ Math.round(taskProgress || progressOfStatus(taskStatus || 'PENDING')) }}%</strong>
          </div>
          <div class="analysis-stage-track">
            <div class="analysis-stage-fill" :style="{ width: Math.min(100, Math.max(0, taskProgress || progressOfStatus(taskStatus || 'PENDING'))) + '%' }" />
          </div>
          <p class="analysis-stage-desc">当前状态：{{ taskStatus || 'PENDING' }}</p>
        </div>
        <div class="skeleton" style="height: 24px; width: 30%; border-radius: 8px; margin-bottom: 12px" />
        <div class="skeleton" style="height: 60px; width: 100%; border-radius: 12px; margin-bottom: 12px" />
        <div class="skeleton" style="height: 48px; width: 25%; border-radius: 8px; margin-bottom: 12px" />
        <div class="skeleton" style="height: 80px; width: 100%; border-radius: 12px" />
      </div>
      <div class="card-right">
        <div class="skeleton" style="height: 260px; width: 100%; border-radius: 16px; margin-bottom: 16px" />
        <div class="skeleton" style="height: 12px; width: 100%; border-radius: 6px; margin-bottom: 12px" />
        <div class="skeleton" style="height: 12px; width: 90%; border-radius: 6px; margin-bottom: 12px" />
      </div>
    </div>

    <div v-else-if="analysis" class="analysis-main">
      <!-- 左侧：核心评价 -->
      <div class="card-left">
        <div class="card-title-row">
          <h3 class="card-title">
            <el-icon><Document /></el-icon>
            核心评价
          </h3>
          <button class="btn-export" :disabled="exportPdfLoading" @click="exportAnalysisPdf">
            <el-icon v-if="!exportPdfLoading"><Download /></el-icon>
            {{ exportPdfLoading ? '导出中...' : '导出分析结果' }}
          </button>
        </div>
        <p v-if="exportPdfTip" class="muted-text" style="margin: 0 0 10px">{{ exportPdfTip }}</p>

        <p class="core-summary">{{ analysis.summary }}</p>

        <div class="score-row-main">
          <div class="score-big">
            <span class="score-value">{{ analysis.score }}</span>
            <span class="score-max">/100</span>
          </div>
          <div class="score-time">分析时间：{{ formatTime(analysis.createTime) }}</div>
        </div>

        <h4 class="section-label">优势亮点</h4>
        <div class="tag-list">
          <span v-for="(item, i) in advantages" :key="i" class="tag-chip">{{ item }}</span>
        </div>
      </div>

      <!-- 右侧：雷达图 + 进度条 -->
      <div class="card-right">
        <h3 class="card-title">
          <el-icon><Document /></el-icon>
          多维评分
        </h3>

        <div ref="radarChartRef" class="radar-chart" />

        <div class="score-bars">
          <div v-for="(item, i) in scoreItems" :key="i" class="score-bar-row">
            <div class="score-bar-label">
              <span>{{ item.label }}</span>
              <span>{{ item.value }}/{{ item.max }}</span>
            </div>
            <div class="score-bar-track">
              <div
                class="score-bar-fill"
                :style="{
                  width: percentage(item.value, item.max) + '%',
                  background: item.color
                }"
              />
            </div>
          </div>
        </div>
      </div>

      <!-- 改进建议：高 / 中 / 低 -->
      <div v-if="suggestionTotal > 0" class="suggestions-wrap">
        <h3 class="suggestions-main-title">改进建议（{{ suggestionTotal }}条）</h3>

        <section v-if="suggestionHigh.length" class="suggestions-block suggestions-block--high">
          <h4 class="suggestions-block-title">高优先级（{{ suggestionHigh.length }}）</h4>
          <div v-for="(item, i) in suggestionHigh" :key="'high-' + i" class="suggestion-card suggestion-card--high">
            <span v-if="item.category" class="suggestion-tag suggestion-tag--high" v-html="formatAiRichText(item.category)"></span>
            <h5 class="suggestion-title" v-html="formatAiRichText(item.title)" />
            <p class="suggestion-content" v-html="formatAiRichText(item.content, true)" />
          </div>
        </section>

        <section v-if="suggestionMedium.length" class="suggestions-block suggestions-block--medium">
          <h4 class="suggestions-block-title">中优先级（{{ suggestionMedium.length }}）</h4>
          <div v-for="(item, i) in suggestionMedium" :key="'medium-' + i" class="suggestion-card suggestion-card--medium">
            <span v-if="item.category" class="suggestion-tag suggestion-tag--medium" v-html="formatAiRichText(item.category)"></span>
            <h5 class="suggestion-title" v-html="formatAiRichText(item.title)" />
            <p class="suggestion-content" v-html="formatAiRichText(item.content, true)" />
          </div>
        </section>

        <section v-if="suggestionLow.length" class="suggestions-block suggestions-block--low">
          <h4 class="suggestions-block-title">低优先级（{{ suggestionLow.length }}）</h4>
          <div v-for="(item, i) in suggestionLow" :key="'low-' + i" class="suggestion-card suggestion-card--low">
            <span v-if="item.category" class="suggestion-tag suggestion-tag--low" v-html="formatAiRichText(item.category)"></span>
            <h5 class="suggestion-title" v-html="formatAiRichText(item.title)" />
            <p class="suggestion-content" v-html="formatAiRichText(item.content, true)" />
          </div>
        </section>
      </div>
    </div>
    </template>

    <!-- Main: 岗位匹配 -->
    <div v-if="activeTab === 'match'" class="match-panel">
      <div v-if="matchLoading" class="match-loading">加载岗位匹配中...</div>
      <div v-else-if="matchError" class="analysis-error">{{ matchError }}</div>
      <div v-else class="match-content">
        <div class="match-hero">
          <div class="match-heading">
            <h3 class="card-title match-title">
              <el-icon><Position /></el-icon>
              Top 10 岗位匹配
            </h3>
            <p class="match-subtitle">按最终匹配分排序，可加入薪资和城市偏好重新计算。</p>
          </div>
          <div class="match-hero-actions">
            <div v-if="validMatchList.length" class="match-score-card">
              <div class="match-score-label">Top10 平均分</div>
              <div class="score-big">
                <span class="score-value">{{ matchAverageScore }}</span>
                <span class="score-max">/100</span>
              </div>
            </div>
            <button
              v-if="validMatchList.length"
              type="button"
              class="match-run-btn match-run-btn--ghost"
              :disabled="matchRunning || !hasAnyPreference()"
              @click="applyPreferenceToTopMatches"
            >
              按照偏好匹配
            </button>
            <button type="button" class="match-run-btn match-run-btn--side" :disabled="matchRunning" @click="runMatchAndRefresh">
              {{ matchRunning ? '匹配中...' : (validMatchList.length ? '重新匹配' : '开始匹配岗位') }}
            </button>
          </div>
        </div>

        <div class="match-preference">
          <div class="match-preference-title">
            <span>匹配偏好</span>
            <small>不填写时按简历与岗位完整匹配；填写后会把薪资、城市和优先级纳入最终评分。</small>
          </div>
          <div class="match-preference-form">
            <div class="match-preference-field">
              <label>期望薪资（K/月）</label>
              <div class="match-preference-combo">
                <input
                  v-model.number="matchPreference.expectedSalary"
                  type="number"
                  min="1"
                  step="1"
                  class="match-preference-input"
                  placeholder="例如 25"
                />
                <select v-model="matchPreference.salaryPriority" class="match-preference-priority" :disabled="!hasSalaryPreference()">
                  <option v-for="item in priorityOptions" :key="item.value" :value="item.value">优先级{{ item.label }}</option>
                </select>
              </div>
            </div>
            <div class="match-preference-field">
              <label>期望工作城市</label>
              <div class="match-preference-combo">
                <input
                  v-model.trim="matchPreference.preferredCity"
                  type="text"
                  class="match-preference-input"
                  placeholder="例如 上海"
                />
                <select v-model="matchPreference.cityPriority" class="match-preference-priority" :disabled="!hasCityPreference()">
                  <option v-for="item in priorityOptions" :key="item.value" :value="item.value">优先级{{ item.label }}</option>
                </select>
              </div>
            </div>
          </div>
        </div>

        <div v-if="!validMatchList.length" class="match-empty">
          <p>暂无岗位匹配结果</p>
          <button type="button" class="match-run-btn" :disabled="matchRunning" @click="runMatchAndRefresh">
            {{ matchRunning ? '匹配中...' : '开始匹配岗位' }}
          </button>
        </div>

        <template v-else>

        <div ref="matchBarChartRef" class="match-bar-chart" />

        <div class="match-detail-head">
          <h4 class="section-label">匹配明细</h4>
          <span class="match-score-desc">仅展示匹配度最高的 {{ validMatchList.length }} 个岗位</span>
        </div>

        <div class="match-card-list">
          <article v-for="(row, i) in validMatchList" :key="row.id || i" class="match-job-card">
            <div class="match-rank">{{ i + 1 }}</div>
            <div class="match-job-main">
              <div class="match-job-top">
                <div>
                  <h5 class="match-job-title">{{ row.jobName || '--' }}</h5>
                  <div class="match-job-meta">
                    <span v-if="row.jobCity">{{ row.jobCity }}</span>
                    <span v-if="row.salaryMin || row.salaryMax">{{ row.salaryMin || '--' }}-{{ row.salaryMax || '--' }}</span>
                  </div>
                </div>
                <div class="match-job-score">
                  <span class="match-job-score-num">{{ matchFinalScore(row) }}</span>
                  <span class="match-job-score-unit">/100</span>
                </div>
              </div>

              <div class="match-score-pills">
                <span class="match-pill match-pill--main">岗位 {{ row.matchScore ?? '--' }}</span>
                <span class="match-pill">技能 {{ row.skillMatchScore ?? '--' }}</span>
                <span class="match-pill">硬性 {{ row.hardRequirementScore ?? '--' }}</span>
                <span class="match-pill">薪资 {{ displaySalaryScore(row) }}</span>
                <span class="match-pill">城市 {{ displayCityScore(row) }}</span>
                <span class="match-confidence" :class="'match-confidence--' + confidenceLevel(row)">
                  {{ confidenceText(row) }}
                </span>
              </div>

              <div class="match-detail-grid">
                <section>
                  <div class="match-detail-title">匹配优势</div>
                  <ul v-if="row.advantages?.length" class="match-list">
                    <li v-for="(a, j) in row.advantages.slice(0, 3)" :key="j">{{ a }}</li>
                  </ul>
                  <span v-else class="match-muted">暂无</span>
                </section>
                <section>
                  <div class="match-detail-title">主要不足</div>
                  <ul v-if="row.disadvantages?.length" class="match-list">
                    <li v-for="(d, j) in row.disadvantages.slice(0, 3)" :key="j">{{ d }}</li>
                  </ul>
                  <span v-else class="match-muted">暂无</span>
                </section>
                <section>
                  <div class="match-detail-title">投递建议</div>
                  <ul v-if="row.suggestions?.length" class="match-list">
                    <li v-for="(s, j) in row.suggestions.slice(0, 3)" :key="j">{{ s }}</li>
                  </ul>
                  <span v-else class="match-muted">暂无</span>
                </section>
              </div>
            </div>
          </article>
        </div>
        </template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.analysis-page {
  width: 100%;
  max-width: 1120px;
  margin: 0 auto;
  padding: 24px 16px 40px;
}

.analysis-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
  padding: 0 4px;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.back-icon {
  font-size: 20px;
  color: #64748b;
  cursor: pointer;
}

.back-icon:hover {
  color: #334155;
}

.file-name {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}

.upload-time {
  font-size: 12px;
  color: #64748b;
  display: flex;
  align-items: center;
  gap: 4px;
}

.analysis-tabs {
  display: flex;
  gap: 8px;
  margin-bottom: 20px;
}

.tab-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 10px 16px;
  border-radius: 12px;
  font-size: 14px;
  color: #64748b;
  background: #f1f5f9;
  cursor: pointer;
}

.tab-item--active {
  color: #4f46e5;
  background: rgba(79, 70, 229, 0.1);
  font-weight: 500;
}

.tab-badge {
  background: #ef4444;
  color: #fff;
  font-size: 11px;
  padding: 2px 6px;
  border-radius: 999px;
}

.analysis-error {
  padding: 16px;
  color: #ef4444;
  background: #fef2f2;
  border-radius: 12px;
}

.analysis-main {
  display: grid;
  grid-template-columns: 1.2fr 1fr;
  gap: 20px;
}

.analysis-main--loading .card-left,
.analysis-main--loading .card-right {
  background: #fff;
  border-radius: 20px;
  padding: 24px;
  box-shadow: 0 4px 20px rgba(15, 23, 42, 0.08);
}

.analysis-stage-card {
  margin-bottom: 18px;
  padding: 14px 16px;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  background: #f8fafc;
}

.analysis-stage-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
  color: #1e293b;
  font-size: 14px;
  font-weight: 600;
}

.analysis-stage-track {
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: #e2e8f0;
}

.analysis-stage-fill {
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #6366f1, #22c55e);
  transition: width 0.25s ease;
}

.analysis-stage-desc {
  margin: 8px 0 0;
  color: #64748b;
  font-size: 12px;
}

.card-left,
.card-right {
  background: #fff;
  border-radius: 20px;
  padding: 24px;
  box-shadow: 0 4px 20px rgba(15, 23, 42, 0.08);
}

.card-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}

.card-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
  margin: 0 0 16px;
}

.card-right .card-title {
  margin-bottom: 16px;
}

.btn-export {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border-radius: 10px;
  border: 1px solid #e2e8f0;
  background: #fff;
  font-size: 13px;
  color: #64748b;
  cursor: pointer;
}

.btn-export:hover {
  background: #f8fafc;
  color: #475569;
}

.core-summary {
  font-size: 14px;
  line-height: 1.7;
  color: #475569;
  margin: 0 0 16px;
  padding: 12px 14px;
  background: #f8fafc;
  border-radius: 12px;
}

.score-row-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.score-big {
  font-size: 32px;
  font-weight: 700;
  color: #0f766e;
}

.score-max {
  font-size: 18px;
  font-weight: 500;
  color: #94a3b8;
}

.score-time {
  font-size: 12px;
  color: #94a3b8;
}

.section-label {
  font-size: 14px;
  font-weight: 600;
  color: #334155;
  margin: 0 0 12px;
}

.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tag-chip {
  display: inline-block;
  padding: 6px 12px;
  font-size: 12px;
  color: #166534;
  background: #dcfce7;
  border-radius: 999px;
}

.radar-chart {
  width: 100%;
  height: 280px;
  margin-bottom: 20px;
}

.score-bars {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.score-bar-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.score-bar-label {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  color: #64748b;
}

.score-bar-track {
  height: 8px;
  border-radius: 999px;
  background: #e2e8f0;
  overflow: hidden;
}

.score-bar-fill {
  height: 100%;
  border-radius: inherit;
  transition: width 0.4s ease;
}

.skeleton {
  background: linear-gradient(90deg, #e2e8f0 25%, #f1f5f9 50%, #e2e8f0 75%);
  background-size: 200% 100%;
  animation: shimmer 1.2s infinite;
}

@keyframes shimmer {
  0% { background-position: 200% 0; }
  100% { background-position: -200% 0; }
}

/* 改进建议 */
.suggestions-wrap {
  grid-column: 1 / -1;
  margin-top: 8px;
}

.suggestions-main-title {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
  margin: 0 0 16px;
}

.suggestions-block {
  margin-bottom: 20px;
}

.suggestions-block:last-child {
  margin-bottom: 0;
}

.suggestions-block-title {
  font-size: 14px;
  font-weight: 600;
  color: #334155;
  margin: 0 0 12px;
}

.suggestion-card {
  background: #fff;
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 12px;
  border: 1px solid transparent;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.06);
}

.suggestion-card:last-child {
  margin-bottom: 0;
}

.suggestion-card--high {
  border-color: #fecaca;
  border-left: 3px solid #dc2626;
}

.suggestion-card--medium {
  border-color: #fde68a;
  border-left: 3px solid #eab308;
}

.suggestion-card--low {
  border-color: #bfdbfe;
  border-left: 3px solid #3b82f6;
}

.suggestion-tag {
  display: inline-block;
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 4px;
  color: #fff;
  margin-bottom: 8px;
}

.suggestion-tag--high {
  background: #dc2626;
}

.suggestion-tag--medium {
  background: #eab308;
  color: #1e293b;
}

.suggestion-tag--low {
  background: #3b82f6;
}

.suggestion-title {
  font-size: 14px;
  font-weight: 600;
  color: #1e293b;
  margin: 0 0 8px;
  line-height: 1.4;
}

.suggestion-title :deep(strong),
.suggestion-content :deep(strong) {
  font-weight: 700;
}

.suggestion-content {
  font-size: 13px;
  color: #475569;
  line-height: 1.6;
  margin: 0;
  white-space: pre-wrap;
}

/* 岗位匹配 */
.match-panel {
  background: #fff;
  border-radius: 20px;
  padding: 24px;
  box-shadow: 0 4px 20px rgba(15, 23, 42, 0.08);
}

.match-loading,
.match-empty {
  text-align: center;
  color: #64748b;
  padding: 48px 16px;
}

.match-empty p {
  margin: 0 0 14px;
}

.match-run-btn {
  flex: 0 0 auto;
  border: none;
  border-radius: 10px;
  padding: 8px 14px;
  background: #4f46e5;
  color: #fff;
  font-size: 13px;
  cursor: pointer;
}

.match-run-btn:hover:not(:disabled) {
  background: #4338ca;
}

.match-run-btn:disabled {
  opacity: 0.65;
  cursor: not-allowed;
}

.match-run-btn--ghost {
  color: #4f46e5;
  background: #eef2ff;
}

.match-run-btn--ghost:hover:not(:disabled) {
  background: #e0e7ff;
}

.match-content {
  width: 100%;
}

.match-hero {
  display: flex;
  justify-content: space-between;
  gap: 18px;
  align-items: flex-start;
  margin-bottom: 16px;
}

.match-heading {
  flex: 1;
  min-width: 0;
}

.match-hero-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.match-hero-actions .match-run-btn {
  width: 116px;
  height: 38px;
  padding: 0 12px;
  justify-content: center;
}

.match-title {
  margin-bottom: 6px;
}

.match-subtitle {
  margin: 0;
  color: #64748b;
  font-size: 13px;
}

.match-preference {
  margin: 0 0 18px;
  padding: 14px;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  background: #f8fafc;
}

.match-preference-title {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
  color: #1e293b;
  font-size: 14px;
  font-weight: 700;
}

.match-preference-title small {
  color: #64748b;
  font-size: 12px;
  font-weight: 400;
}

.match-preference-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.match-preference-field label {
  display: block;
  margin-bottom: 6px;
  color: #475569;
  font-size: 12px;
  font-weight: 600;
}

.match-preference-combo {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 116px;
  gap: 8px;
}

.match-preference-input,
.match-preference-priority {
  width: 100%;
  height: 38px;
  box-sizing: border-box;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  padding: 0 10px;
  color: #1e293b;
  background: #fff;
  font-size: 13px;
  outline: none;
}

.match-preference-input:focus,
.match-preference-priority:focus {
  border-color: #6366f1;
  box-shadow: 0 0 0 2px rgba(99, 102, 241, 0.14);
}

.match-preference-priority:disabled {
  color: #94a3b8;
  background: #f1f5f9;
}

.match-score-card {
  min-width: 150px;
  padding: 12px 14px;
  border-radius: 16px;
  background: linear-gradient(135deg, rgba(99, 102, 241, 0.1), rgba(14, 165, 233, 0.1));
  border: 1px solid rgba(99, 102, 241, 0.18);
  text-align: right;
}

.match-run-btn--side {
  min-width: 116px;
}

.match-score-label {
  color: #64748b;
  font-size: 12px;
  margin-bottom: 4px;
}

.match-score-row {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 24px;
}

.match-score-desc {
  font-size: 14px;
  color: #64748b;
}

.match-bar-chart {
  width: 100%;
  height: 320px;
  margin-bottom: 24px;
  border: 1px solid #eef2f7;
  border-radius: 16px;
  padding: 8px;
  background: #fbfdff;
}

.match-detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.match-card-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.match-job-card {
  display: grid;
  grid-template-columns: 42px minmax(0, 1fr);
  gap: 14px;
  padding: 16px;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.04);
}

.match-rank {
  width: 42px;
  height: 42px;
  border-radius: 14px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: #eef2ff;
  color: #4f46e5;
  font-weight: 800;
}

.match-job-main {
  min-width: 0;
}

.match-job-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 14px;
}

.match-job-title {
  margin: 0 0 5px;
  font-size: 16px;
  color: #0f172a;
  line-height: 1.35;
}

.match-job-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  color: #64748b;
  font-size: 12px;
}

.match-job-score {
  flex-shrink: 0;
  color: #4f46e5;
  font-weight: 800;
}

.match-job-score-num {
  font-size: 30px;
  line-height: 1;
}

.match-job-score-unit {
  font-size: 14px;
  color: #94a3b8;
}

.match-score-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 12px 0 14px;
}

.match-pill,
.match-confidence {
  display: inline-flex;
  align-items: center;
  min-height: 26px;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.match-pill {
  color: #475569;
  background: #f1f5f9;
}

.match-pill--main {
  color: #4f46e5;
  background: #eef2ff;
}

.match-confidence--high {
  color: #166534;
  background: #dcfce7;
}

.match-confidence--medium {
  color: #854d0e;
  background: #fef3c7;
}

.match-confidence--low {
  color: #075985;
  background: #e0f2fe;
}

.match-confidence--weak {
  color: #64748b;
  background: #f1f5f9;
}

.match-detail-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.match-detail-grid section {
  padding: 12px;
  border-radius: 12px;
  background: #f8fafc;
}

.match-detail-title {
  margin-bottom: 8px;
  color: #334155;
  font-size: 13px;
  font-weight: 800;
}

.match-list {
  margin: 0;
  padding-left: 16px;
  list-style: disc;
}

.match-list li {
  margin-bottom: 4px;
  color: #475569;
  font-size: 13px;
  line-height: 1.55;
}

.match-list li:last-child {
  margin-bottom: 0;
}

.match-muted {
  color: #94a3b8;
  font-size: 13px;
}

@media (max-width: 900px) {
  .analysis-main {
    grid-template-columns: 1fr;
  }

  .match-hero,
  .match-detail-head {
    flex-direction: column;
    align-items: stretch;
  }

  .match-hero-actions {
    justify-content: space-between;
  }

  .match-preference-title,
  .match-preference-form,
  .match-preference-combo {
    grid-template-columns: 1fr;
    flex-direction: column;
    align-items: stretch;
  }

  .match-score-card {
    text-align: left;
  }

  .match-run-btn--side {
    align-self: auto;
  }

  .match-job-card {
    grid-template-columns: 1fr;
  }

  .match-detail-grid {
    grid-template-columns: 1fr;
  }
}
</style>
