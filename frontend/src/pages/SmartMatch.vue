<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
import {
  ArrowRight,
  ChatDotSquare,
  Collection,
  Document,
  MagicStick,
  Message,
  UploadFilled,
  User,
  UserFilled,
  SwitchButton
} from '@element-plus/icons-vue'
import { avatarUrl, avatarStorageKey, getUnreadCount, applyResume } from '../api/api'
import {
  getResumeList,
  getMatchByResumeId,
  runMatchForResume,
  getMatchRunStatus,
  getAnalysisByResumeId,
  sendInquiry,
  listResumeApplications
} from '../api/api'
import ApplyResumeConfirm from '../components/ApplyResumeConfirm.vue'

const router = useRouter()
const route = useRoute()
const userId = computed(() => localStorage.getItem('userId'))
const headerAvatarUrl = computed(() => avatarUrl(userId.value ? localStorage.getItem(avatarStorageKey(userId.value)) : null))

function handleCommand(cmd) {
  if (cmd === 'profile') router.push('/profile')
  else if (cmd === 'messages') router.push('/messages')
  else if (cmd === 'logout') {
    const uid = userId.value
    if (uid) localStorage.removeItem(avatarStorageKey(uid) || '')
    localStorage.removeItem('token')
    localStorage.removeItem('userId')
    localStorage.removeItem('username')
    router.push('/login')
  }
}

const loading = ref(false)
const error = ref('')
const resumes = ref([])
const resumeMatches = ref({})
const resumeAnalysis = ref({})
const resumeApplications = ref({})
const resumePreferences = ref({})
const matchRunningId = ref(null)
const inquiryDialog = ref(false)
const inquiryJob = ref({ jobName: '', jobId: null })
const inquiryForm = ref({ title: '', content: '' })
const inquirySending = ref(false)
const inquiryError = ref('')
const unreadCount = ref(0)
const detailDialog = ref(false)
const applyDialogVisible = ref(false)
const applyTarget = ref({ resumeId: null, resumeName: '', jobId: null, jobName: '' })
const applying = ref(false)
const selectedJobDetail = ref(null)
const collapsedMatches = ref({})
const radarChartRef = ref(null)
let radarInstance = null
const resumePage = ref(1)
const resumePageSize = 2

const pagedResumes = computed(() => {
  const start = (resumePage.value - 1) * resumePageSize
  return resumes.value.slice(start, start + resumePageSize)
})

watch(
  () => resumes.value.length,
  (len) => {
    const maxPage = Math.max(1, Math.ceil(len / resumePageSize))
    if (resumePage.value > maxPage) resumePage.value = maxPage
  }
)

const priorityOptions = [
  { label: '高', value: 'high' },
  { label: '中', value: 'medium' },
  { label: '低', value: 'low' }
]

function preferenceResultKey(resumeId) {
  return `matchPreferenceResult:${localStorage.getItem('userId') || ''}:${resumeId}`
}

function matchRowKey(row) {
  return String(row?.jobId ?? row?.id ?? '')
}

function applyStoredPreferenceResult(resumeId, list) {
  try {
    const raw = localStorage.getItem(preferenceResultKey(resumeId))
    if (!raw) return list
    const payload = JSON.parse(raw)
    const rows = Array.isArray(payload?.rows) ? payload.rows : []
    if (!rows.length) return list
    if (payload.preference && typeof payload.preference === 'object') {
      const pref = preferenceFor(resumeId)
      pref.expectedSalary = payload.preference.expectedSalary || ''
      pref.preferredCity = payload.preference.preferredCity || ''
      pref.salaryPriority = payload.preference.salaryPriority || 'medium'
      pref.cityPriority = payload.preference.cityPriority || 'medium'
    }
    const backendByKey = new Map((Array.isArray(list) ? list : []).map(row => [matchRowKey(row), row]))
    return rows.map(row => {
      const backend = backendByKey.get(matchRowKey(row)) || {}
      return { ...backend, ...row, id: backend.id ?? row.id, jobId: backend.jobId ?? row.jobId }
    })
  } catch (_) {
    return list
  }
}

function clearStoredPreferenceResult(resumeId) {
  localStorage.removeItem(preferenceResultKey(resumeId))
}

async function waitMatchFinished(resumeId, options) {
  const deadline = Date.now() + 180000
  while (Date.now() < deadline) {
    const status = await getMatchRunStatus(resumeId, options)
    if (status?.failed) throw new Error(status.error || '匹配失败')
    if (status?.completed && !status?.running) return status
    await new Promise(resolve => setTimeout(resolve, 1500))
  }
  throw new Error('岗位匹配仍在处理中，请稍后点击刷新匹配结果')
}

async function fetchResumes() {
  const id = userId.value
  if (!id) {
    router.push('/login')
    return
  }
  loading.value = true
  error.value = ''
  try {
    const data = await getResumeList(id)
    resumes.value = Array.isArray(data) ? data : []
    resumePage.value = 1
    resumeMatches.value = {}
    resumeAnalysis.value = {}
    resumeApplications.value = {}
    for (const r of resumes.value) {
      if (!resumePreferences.value[r.id]) {
        resumePreferences.value[r.id] = createDefaultPreference()
      }
      try {
        const matchData = await getMatchByResumeId(r.id)
        const list = Array.isArray(matchData) ? matchData : []
        resumeMatches.value[r.id] = applyStoredPreferenceResult(r.id, list)
        const pref = preferenceFor(r.id)
        const withPreference = resumeMatches.value[r.id].find(item => (item?.expectedSalary || item?.preferredCity))
        if (withPreference) {
          if ((!pref.expectedSalary || Number(pref.expectedSalary) <= 0) && withPreference.expectedSalary) {
            pref.expectedSalary = withPreference.expectedSalary
          }
          if (!pref.preferredCity && withPreference.preferredCity) {
            pref.preferredCity = withPreference.preferredCity
          }
          if (withPreference.salaryPriority) pref.salaryPriority = withPreference.salaryPriority
          if (withPreference.cityPriority) pref.cityPriority = withPreference.cityPriority
        }
      } catch (_) {
        resumeMatches.value[r.id] = []
      }
      try {
        const analysisData = await getAnalysisByResumeId(r.id)
        const list = Array.isArray(analysisData) ? analysisData : (analysisData ? [analysisData] : [])
        resumeAnalysis.value[r.id] = list.length ? list[0] : null
      } catch (_) {
        resumeAnalysis.value[r.id] = null
      }
      try {
        const applyData = await listResumeApplications(r.id, id)
        resumeApplications.value[r.id] = Array.isArray(applyData) ? applyData : []
      } catch (_) {
        resumeApplications.value[r.id] = []
      }
    }
  } catch (e) {
    error.value = e.message || '加载简历失败'
    resumes.value = []
  } finally {
    loading.value = false
  }
}

async function runMatch(resumeId) {
  matchRunningId.value = resumeId
  error.value = ''
  const pref = preferenceFor(resumeId)
  const options = {
    expectedSalary: pref.expectedSalary,
    preferredCity: pref.preferredCity,
    salaryPriority: pref.salaryPriority,
    cityPriority: pref.cityPriority
  }
  try {
    clearStoredPreferenceResult(resumeId)
    await runMatchForResume(resumeId, options)
    await waitMatchFinished(resumeId, options)
    ElMessage.success('匹配完成，已展示推荐岗位')
    try {
      const data = await getMatchByResumeId(resumeId)
      resumeMatches.value[resumeId] = Array.isArray(data) ? data : []
    } catch (_) {
      resumeMatches.value[resumeId] = []
    }
  } catch (e) {
    error.value = e.message || '匹配失败'
  } finally {
    matchRunningId.value = null
  }
}

async function refreshMatch(resumeId) {
  try {
    const data = await getMatchByResumeId(resumeId)
    const list = applyStoredPreferenceResult(resumeId, Array.isArray(data) ? data : [])
    resumeMatches.value[resumeId] = list
    const pref = preferenceFor(resumeId)
    const withPreference = list.find(item => (item?.expectedSalary || item?.preferredCity))
    if (withPreference) {
      if ((!pref.expectedSalary || Number(pref.expectedSalary) <= 0) && withPreference.expectedSalary) {
        pref.expectedSalary = withPreference.expectedSalary
      }
      if (!pref.preferredCity && withPreference.preferredCity) {
        pref.preferredCity = withPreference.preferredCity
      }
      if (withPreference.salaryPriority) pref.salaryPriority = withPreference.salaryPriority
      if (withPreference.cityPriority) pref.cityPriority = withPreference.cityPriority
    }
    ElMessage.success('已刷新')
  } catch (e) {
    error.value = e.message || '刷新失败'
  }
}

function openApply(resume, job) {
  if (!resume || !job) return
  const jobId = job.jobId != null ? job.jobId : job.id
  if (jobId == null) {
    error.value = '岗位信息缺失，无法投递'
    return
  }
  applyTarget.value = {
    resumeId: resume.id,
    resumeName: resume.fileName || '未命名简历',
    jobId,
    jobName: job.jobName || '岗位'
  }
  applyDialogVisible.value = true
}

async function confirmApply() {
  if (!applyTarget.value.resumeId || !applyTarget.value.jobId) return
  applying.value = true
  try {
    await applyResume(userId.value, {
      resumeId: applyTarget.value.resumeId,
      jobId: applyTarget.value.jobId
    })
    applyDialogVisible.value = false
    try {
      const data = await getResumeList(userId.value)
      resumes.value = Array.isArray(data) ? data : resumes.value
      const target = resumes.value.find(r => r.id === applyTarget.value.resumeId)
      if (target) target.analysisStatus = '已投递'
      const appList = await listResumeApplications(applyTarget.value.resumeId, userId.value)
      resumeApplications.value[applyTarget.value.resumeId] = Array.isArray(appList) ? appList : []
    } catch (_) {}
    ElMessage.success('简历已投递给企业管理员')
  } catch (e) {
    if ((e.message || '').includes('岗位不存在')) {
      ElMessage.error('岗位不存在或已被删除，请刷新后重试')
    } else {
      ElMessage.error(e.message || '投递失败')
    }
  } finally {
    applying.value = false
  }
}

function openInquiry(job) {
  if (!job || typeof job !== 'object') return
  const jobName = job.jobName || '岗位'
  const jobId = job.jobId != null ? job.jobId : null
  inquiryJob.value = { jobName, jobId }
  inquiryForm.value = {
    title: `关于「${jobName}」的咨询`,
    content: ''
  }
  inquiryError.value = ''
  inquiryDialog.value = true
}

function closeInquiry() {
  inquiryDialog.value = false
}

async function submitInquiry() {
  const id = userId.value
  if (!id) {
    inquiryError.value = '请先登录'
    return
  }
  const title = (inquiryForm.value.title || '').trim()
  if (!title) {
    inquiryError.value = '请填写咨询标题'
    return
  }
  inquiryError.value = ''
  inquirySending.value = true
  try {
    const payload = {
      title,
      content: (inquiryForm.value.content || '').trim()
    }
    if (inquiryJob.value.jobId != null) payload.jobId = inquiryJob.value.jobId
    await sendInquiry(id, payload)
    closeInquiry()
    ElMessage.success('咨询已发送，请到「我的消息」查看回复')
  } catch (e) {
    inquiryError.value = e.message || '发送失败'
  } finally {
    inquirySending.value = false
  }
}

function matchesFor(resumeId) {
  return resumeMatches.value[resumeId] || []
}

function validMatchesFor(resumeId) {
  const list = matchesFor(resumeId)
  return list.filter(m => {
    const score = Number(m?.matchScore)
    return Number.isFinite(score) && score > 0
  })
}

function isExpanded(resumeId) {
  return !!collapsedMatches.value[resumeId]
}

function toggleMatches(resumeId) {
  collapsedMatches.value[resumeId] = !collapsedMatches.value[resumeId]
}

function analysisFor(resumeId) {
  return resumeAnalysis.value[resumeId] || null
}

function applicationsFor(resumeId) {
  return resumeApplications.value[resumeId] || []
}

function appliedJobIdsFor(resumeId) {
  return applicationsFor(resumeId).map(m => Number(m?.jobId)).filter(Boolean)
}

function isApplied(resumeId, jobId) {
  const jobs = appliedJobIdsFor(resumeId)
  return jobs.includes(Number(jobId))
}

function preferenceFor(resumeId) {
  if (!resumePreferences.value[resumeId]) {
    resumePreferences.value[resumeId] = createDefaultPreference()
  }
  if (!resumePreferences.value[resumeId].salaryPriority) resumePreferences.value[resumeId].salaryPriority = 'medium'
  if (!resumePreferences.value[resumeId].cityPriority) resumePreferences.value[resumeId].cityPriority = 'medium'
  return resumePreferences.value[resumeId]
}

function createDefaultPreference() {
  return { expectedSalary: '', preferredCity: '', salaryPriority: 'medium', cityPriority: 'medium' }
}

function hasSalaryPreference(preference) {
  const expected = Number(preference?.expectedSalary)
  return Number.isFinite(expected) && expected > 0
}

function hasCityPreference(preference) {
  return !!String(preference?.preferredCity || '').trim()
}

function hasAnyPreference(preference) {
  return hasSalaryPreference(preference) || hasCityPreference(preference)
}

function normalizeCity(v) {
  return String(v || '').trim().toLowerCase()
}

function scoreCityMatch(jobCity, preferredCity) {
  const target = normalizeCity(preferredCity)
  const city = normalizeCity(jobCity)
  if (!target) return 0
  if (!city) return 20
  if (city === target) return 100
  if (city.includes(target) || target.includes(city)) return 85
  return 35
}

function scoreSalaryMatch(salaryMin, salaryMax, expectedSalary) {
  const expected = Number(expectedSalary)
  if (!Number.isFinite(expected) || expected <= 0) return 0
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

function computeDimensions(match, preference) {
  const jobScore = Number(match?.matchScore) || 0
  const dbSalaryScore = Number(match?.salaryMatchScore)
  const dbCityScore = Number(match?.cityMatchScore)
  const dbFinalScore = Number(match?.finalScore)
  const salaryActive = hasSalaryPreference(preference)
  const cityActive = hasCityPreference(preference)
  const preferenceMode = salaryActive || cityActive
  const persistedMatchesPreference =
    (!salaryActive || Number(match?.expectedSalary) === Number(preference?.expectedSalary)) &&
    (!cityActive || normalizeCity(match?.preferredCity) === normalizeCity(preference?.preferredCity)) &&
    (!salaryActive || (match?.salaryPriority || 'medium') === (preference?.salaryPriority || 'medium')) &&
    (!cityActive || (match?.cityPriority || 'medium') === (preference?.cityPriority || 'medium'))
  const hasPersistedDimensionScore =
    persistedMatchesPreference &&
    (match?.expectedSalary != null || (match?.preferredCity || '').trim()) &&
    (Number.isFinite(dbSalaryScore) || Number.isFinite(dbCityScore) || Number.isFinite(dbFinalScore))
  const salaryScore = salaryActive && hasPersistedDimensionScore && Number.isFinite(dbSalaryScore)
    ? dbSalaryScore
    : (salaryActive ? scoreSalaryMatch(match?.salaryMin, match?.salaryMax, preference?.expectedSalary) : null)
  const cityScore = cityActive && hasPersistedDimensionScore && Number.isFinite(dbCityScore)
    ? dbCityScore
    : (cityActive ? scoreCityMatch(match?.jobCity, preference?.preferredCity) : null)
  const finalScore = preferenceMode && hasPersistedDimensionScore && Number.isFinite(dbFinalScore)
    ? dbFinalScore
    : computeWeightedFinalScore(jobScore, salaryScore, cityScore, preference)
  return { jobScore, salaryScore, cityScore, finalScore, preferenceMode, salaryActive, cityActive }
}

function priorityWeight(priority) {
  if (priority === 'high') return 3
  if (priority === 'low') return 1
  return 2
}

function priorityLabel(priority) {
  return priorityOptions.find(item => item.value === priority)?.label || '中'
}

function computeWeightedFinalScore(jobScore, salaryScore, cityScore, preference) {
  let totalWeight = 4
  let weighted = jobScore * 4
  if (salaryScore != null) {
    const weight = priorityWeight(preference?.salaryPriority)
    totalWeight += weight
    weighted += salaryScore * weight
  }
  if (cityScore != null) {
    const weight = priorityWeight(preference?.cityPriority)
    totalWeight += weight
    weighted += cityScore * weight
  }
  return Math.round(weighted / Math.max(1, totalWeight))
}

function enhancedMatchesFor(resumeId) {
  const pref = preferenceFor(resumeId)
  return validMatchesFor(resumeId)
    .map(m => {
      const dimensions = computeDimensions(m, pref)
      return { ...m, ...dimensions }
    })
    .sort((a, b) => b.finalScore - a.finalScore)
}

function formatSalaryRange(min, max) {
  const minNum = Number(min)
  const maxNum = Number(max)
  if (!Number.isFinite(minNum) || !Number.isFinite(maxNum)) return '薪资面议'
  return `${minNum}-${maxNum}K`
}

function closeDetail() {
  detailDialog.value = false
}

function openJobDetail(resume, match) {
  if (!resume || !match) return
  const pref = preferenceFor(resume.id)
  const dimensions = computeDimensions(match, pref)
  selectedJobDetail.value = {
    resumeId: resume.id,
    resumeName: resume.fileName || '未命名简历',
    ...match,
    ...dimensions,
    preferredCity: pref.preferredCity,
    expectedSalary: pref.expectedSalary,
    salaryPriority: pref.salaryPriority,
    cityPriority: pref.cityPriority
  }
  detailDialog.value = true
  nextTick(() => renderRadar(dimensions))
}

function renderRadar(dimensions) {
  if (!radarChartRef.value) return
  if (!radarInstance) {
    radarInstance = echarts.init(radarChartRef.value)
  }
  const value = [
    dimensions.jobScore,
    dimensions.salaryScore ?? 0,
    dimensions.cityScore ?? 0
  ]
  radarInstance.setOption({
    tooltip: { trigger: 'item' },
    radar: {
      indicator: [
        { name: '岗位匹配', max: 100 },
        { name: '期望薪资', max: 100 },
        { name: '工作城市', max: 100 }
      ],
      radius: 88,
      splitNumber: 5
    },
    series: [{
      type: 'radar',
      data: [{
        value,
        name: '多维度匹配',
        areaStyle: { color: 'rgba(99, 102, 241, 0.25)' },
        lineStyle: { color: '#6366f1' }
      }]
    }]
  })
}

function openInquiryFromDetail() {
  if (!selectedJobDetail.value) return
  openInquiry(selectedJobDetail.value)
}

function formatDate(t) {
  if (!t) return '--'
  const d = new Date(t)
  return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN', { month: '2-digit', day: '2-digit' })
}

onMounted(async () => {
  await fetchResumes()
  const id = userId.value
  if (id) {
    try {
      const n = await getUnreadCount(id)
      unreadCount.value = typeof n === 'number' ? n : (n ?? 0)
    } catch (_) {
      unreadCount.value = 0
    }
  }
})

onBeforeUnmount(() => {
  if (radarInstance) {
    radarInstance.dispose()
    radarInstance = null
  }
})
</script>

<template>
  <div class="upload-layout">
    <aside class="upload-sidebar">
      <div class="upload-logo">
        <div class="upload-logo-icon">
          <el-icon :size="18"><MagicStick /></el-icon>
        </div>
        <div class="upload-logo-text">
          <div class="upload-logo-title">AI Resume Analyzer</div>
          <div class="upload-logo-sub">智能简历助手</div>
        </div>
      </div>
      <nav class="upload-menu">
        <div class="upload-menu-section-title">简历与面试</div>
        <button
          class="upload-menu-item"
          :class="{ 'upload-menu-item--active': route.path === '/upload' }"
          type="button"
          @click="router.push('/upload')"
        >
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle">
              <el-icon class="upload-menu-icon upload-menu-icon--upload"><UploadFilled /></el-icon>
            </div>
            <div class="upload-menu-text">
              <div class="upload-menu-title">上传简历</div>
              <div class="upload-menu-sub">AI 分析简历</div>
            </div>
          </div>
          <el-icon v-if="route.path === '/upload'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>
        <button
          class="upload-menu-item"
          :class="{ 'upload-menu-item--active': route.path === '/resume-library' }"
          type="button"
          @click="router.push('/resume-library')"
        >
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle">
              <el-icon class="upload-menu-icon"><Document /></el-icon>
            </div>
            <div class="upload-menu-text">
              <div class="upload-menu-title">简历库</div>
              <div class="upload-menu-sub">管理所有简历</div>
            </div>
          </div>
          <el-icon v-if="route.path === '/resume-library'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>
        <button
          class="upload-menu-item"
          :class="{ 'upload-menu-item--active': route.path === '/smart-match' }"
          type="button"
          @click="router.push('/smart-match')"
        >
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle">
              <el-icon class="upload-menu-icon"><UserFilled /></el-icon>
            </div>
            <div class="upload-menu-text">
              <div class="upload-menu-title">智能匹配</div>
              <div class="upload-menu-sub">多维度匹配简历评分</div>
            </div>
          </div>
          <el-icon v-if="route.path === '/smart-match'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>
        <div class="upload-menu-section-title upload-menu-section-title--spaced">知识库</div>
        <button
          class="upload-menu-item"
          :class="{ 'upload-menu-item--active': route.path === '/knowledge' }"
          type="button"
          @click="router.push('/knowledge')"
        >
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle">
              <el-icon class="upload-menu-icon"><Collection /></el-icon>
            </div>
            <div class="upload-menu-text">
              <div class="upload-menu-title">知识库管理</div>
              <div class="upload-menu-sub">管理知识文档</div>
            </div>
          </div>
          <el-icon v-if="route.path === '/knowledge'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>
        <button
          class="upload-menu-item"
          :class="{ 'upload-menu-item--active': route.path === '/qa-assistant' }"
          type="button"
          @click="router.push('/qa-assistant')"
        >
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle">
              <el-icon class="upload-menu-icon"><ChatDotSquare /></el-icon>
            </div>
            <div class="upload-menu-text">
              <div class="upload-menu-title">问答助手</div>
              <div class="upload-menu-sub">基于知识库问答</div>
            </div>
          </div>
          <el-icon v-if="route.path === '/qa-assistant'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>
      </nav>
    </aside>

    <div class="upload-main smart-match-main">
      <header class="smart-match-header">
        <div class="smart-match-title-block">
          <div class="upload-title">智能匹配</div>
          <div class="upload-subtitle">
            基于岗位匹配结果，结合期望薪资和工作城市，生成多维度匹配评分与雷达图
          </div>
        </div>
        <div class="smart-match-user-wrap">
          <el-dropdown trigger="click" @command="handleCommand">
            <div class="smart-match-avatar" aria-haspopup="true">
              <img v-if="headerAvatarUrl" class="smart-match-avatar-img" :src="headerAvatarUrl" alt="头像" />
              <el-icon v-else :size="24"><UserFilled /></el-icon>
            </div>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">
                  <span class="avatar-menu-inner"><el-icon><User /></el-icon>个人中心</span>
                </el-dropdown-item>
                <el-dropdown-item command="messages" class="msg-dropdown-item">
                  <span class="avatar-menu-inner"><el-icon><Message /></el-icon>我的消息</span>
                  <span v-if="unreadCount > 0" class="msg-unread-dot"></span>
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>
                  <span class="avatar-menu-inner"><el-icon><SwitchButton /></el-icon>退出</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <div v-if="error" class="smart-match-error">{{ error }}</div>
      <div v-else-if="loading" class="smart-match-loading">加载中…</div>
      <div v-else-if="!resumes.length" class="smart-match-empty">
        <el-icon :size="48" class="smart-match-empty-icon"><Document /></el-icon>
        <p>暂无简历，请先上传简历并完成分析</p>
        <button type="button" class="primary-btn" @click="router.push('/upload')">去上传</button>
      </div>
      <div v-else class="smart-match-cards">
        <div v-for="r in pagedResumes" :key="r.id" class="smart-match-card page-card">
          <div class="smart-match-card-head">
            <div class="smart-match-resume-info">
              <el-icon class="smart-match-doc-icon"><Document /></el-icon>
              <div>
                <div class="smart-match-resume-name">{{ r.fileName || '未命名简历' }}</div>
                <div class="smart-match-resume-meta">
                  上传于 {{ formatDate(r.uploadTime) }}
                  <template v-if="analysisFor(r.id)">
                    · 分析得分 {{ analysisFor(r.id).score ?? '--' }} 分
                  </template>
                </div>
              </div>
            </div>
            <div class="smart-match-actions">
              <button
                type="button"
                class="primary-btn smart-match-run-btn"
                :disabled="matchRunningId === r.id"
                @click="runMatch(r.id)"
              >
                {{
                  matchRunningId === r.id
                    ? '计算中…'
                    : (hasAnyPreference(preferenceFor(r.id)) ? '按偏好重新计算' : (validMatchesFor(r.id).length ? '重新匹配岗位' : '一键匹配岗位'))
                }}
              </button>
              <button
                type="button"
                class="smart-match-refresh-btn"
                :disabled="matchRunningId === r.id"
                @click="refreshMatch(r.id)"
              >
                刷新匹配结果
              </button>
            </div>
          </div>
          <div class="smart-match-preference">
            <div class="smart-match-preference-title">
              <span>匹配偏好</span>
              <small>不填写时仅展示简历与岗位的完整匹配得分；填写后按优先级重算三维综合评分。</small>
            </div>
            <div class="smart-match-preference-form">
              <div class="preference-field">
                <label>期望薪资（K/月）</label>
                <div class="preference-combo">
                  <input
                    v-model.number="preferenceFor(r.id).expectedSalary"
                    type="number"
                    min="1"
                    step="1"
                    class="form-input"
                    placeholder="例如 25"
                  />
                  <select v-model="preferenceFor(r.id).salaryPriority" class="preference-priority" :disabled="!hasSalaryPreference(preferenceFor(r.id))">
                    <option v-for="item in priorityOptions" :key="item.value" :value="item.value">优先级{{ item.label }}</option>
                  </select>
                </div>
              </div>
              <div class="preference-field">
                <label>期望工作城市</label>
                <div class="preference-combo">
                  <input
                    v-model.trim="preferenceFor(r.id).preferredCity"
                    type="text"
                    class="form-input"
                    placeholder="例如 上海"
                  />
                  <select v-model="preferenceFor(r.id).cityPriority" class="preference-priority" :disabled="!hasCityPreference(preferenceFor(r.id))">
                    <option v-for="item in priorityOptions" :key="item.value" :value="item.value">优先级{{ item.label }}</option>
                  </select>
                </div>
              </div>
            </div>
          </div>
          <div v-if="validMatchesFor(r.id).length > 0" class="smart-match-list">
            <button type="button" class="smart-match-collapse-btn" @click="toggleMatches(r.id)">
              <span>匹配岗位（{{ validMatchesFor(r.id).length }}）</span>
              <span>{{ isExpanded(r.id) ? '收起' : '展开' }}</span>
            </button>
            <div v-show="isExpanded(r.id)" class="smart-match-list-body">
              <div
                v-for="(m, idx) in enhancedMatchesFor(r.id)"
                :key="(m.id || m.jobId) + '-' + r.id + '-' + idx"
                class="smart-match-item"
              >
                <div class="smart-match-item-main">
                  <span class="smart-match-job-name">{{ m.jobName || '岗位' }}</span>
                  <span class="smart-match-city">城市：{{ m.jobCity || '未知' }}</span>
                  <span class="smart-match-salary">薪资：{{ formatSalaryRange(m.salaryMin, m.salaryMax) }}</span>
                  <span class="smart-match-score" :class="m.finalScore >= 70 ? 'smart-match-score--high' : m.finalScore >= 50 ? 'smart-match-score--mid' : 'smart-match-score--low'">
                    {{ m.preferenceMode ? '综合匹配分' : '简历匹配分' }} {{ m.finalScore }}%
                  </span>
                </div>
                <div class="smart-match-item-actions">
                  <button type="button" class="smart-match-detail-btn" @click.stop.prevent="openJobDetail(r, m)">
                    {{ m.preferenceMode ? '查看三维评分' : '查看匹配详情' }}
                  </button>
                  <button
                    type="button"
                    class="smart-match-apply-btn"
                    :class="{ 'smart-match-apply-btn--applied': isApplied(r.id, m.jobId || m.id) }"
                    :disabled="isApplied(r.id, m.jobId || m.id)"
                    @click.stop.prevent="openApply(r, m)"
                  >
                    {{ isApplied(r.id, m.jobId || m.id) ? '已投递' : '投递简历' }}
                  </button>
                  <button type="button" class="smart-match-inquiry-btn" @click.stop.prevent="openInquiry(m)">发起咨询</button>
                </div>
              </div>
            </div>
          </div>
          <div v-else class="smart-match-no-result">无匹配结果，建议重新优化简历</div>
        </div>
        <div v-if="resumes.length > resumePageSize" class="smart-match-pagination">
          <el-pagination
            v-model:current-page="resumePage"
            :page-size="resumePageSize"
            :total="resumes.length"
            layout="total, prev, pager, next"
          />
        </div>
      </div>
    </div>

    <ApplyResumeConfirm
      :visible="applyDialogVisible"
      :resume-name="applyTarget.resumeName"
      :job-name="applyTarget.jobName"
      @cancel="applyDialogVisible = false"
      @confirm="confirmApply"
    />

    <Teleport to="body">
      <div v-if="detailDialog && selectedJobDetail" class="inquiry-modal-mask" @click.self="closeDetail">
        <div class="inquiry-modal-box smart-detail-modal" @click.stop>
          <h3 class="inquiry-modal-title">岗位多维度匹配评分</h3>
          <p class="inquiry-modal-job">岗位：{{ selectedJobDetail.jobName || '岗位' }}</p>
          <div class="smart-detail-grid">
            <div class="smart-detail-kv">
              <span>简历</span>
              <strong>{{ selectedJobDetail.resumeName }}</strong>
            </div>
            <div class="smart-detail-kv">
              <span>城市</span>
              <strong>{{ selectedJobDetail.jobCity || '未知' }}</strong>
            </div>
            <div class="smart-detail-kv">
              <span>薪资范围</span>
              <strong>{{ formatSalaryRange(selectedJobDetail.salaryMin, selectedJobDetail.salaryMax) }}</strong>
            </div>
            <div class="smart-detail-kv">
              <span>{{ selectedJobDetail.preferenceMode ? '综合匹配分' : '简历匹配分' }}</span>
              <strong class="smart-detail-final">{{ selectedJobDetail.finalScore }}%</strong>
            </div>
            <div class="smart-detail-kv">
              <span>岗位匹配</span>
              <strong>{{ selectedJobDetail.jobScore }}%</strong>
            </div>
            <div class="smart-detail-kv">
              <span>技能命中</span>
              <strong>{{ selectedJobDetail.skillMatchScore ?? '--' }}%</strong>
            </div>
            <div class="smart-detail-kv">
              <span>硬性条件</span>
              <strong>{{ selectedJobDetail.hardRequirementScore ?? '--' }}%</strong>
            </div>
            <div v-if="selectedJobDetail.preferenceMode" class="smart-detail-kv">
              <span>薪资匹配</span>
              <strong>{{ selectedJobDetail.salaryScore ?? '--' }}%</strong>
            </div>
            <div v-if="selectedJobDetail.preferenceMode" class="smart-detail-kv">
              <span>城市匹配</span>
              <strong>{{ selectedJobDetail.cityScore ?? '--' }}%</strong>
            </div>
            <div v-if="selectedJobDetail.preferenceMode" class="smart-detail-kv">
              <span>你的期望</span>
              <strong>
                {{ selectedJobDetail.expectedSalary || '--' }}K（{{ priorityLabel(selectedJobDetail.salaryPriority) }}）
                /
                {{ selectedJobDetail.preferredCity || '--' }}（{{ priorityLabel(selectedJobDetail.cityPriority) }}）
              </strong>
            </div>
          </div>
          <div v-if="selectedJobDetail.preferenceMode" ref="radarChartRef" class="smart-detail-radar"></div>
          <div v-else class="smart-detail-basic-note">
            当前未填写匹配偏好，系统仅展示简历内容与岗位要求的完整匹配得分。填写期望薪资、期望城市及优先级后，可重新计算三维度综合匹配评分。
          </div>
          <div class="inquiry-modal-actions">
            <button type="button" class="admin-btn" @click="closeDetail">关闭</button>
            <button type="button" class="admin-btn admin-btn--primary" @click="openInquiryFromDetail">向岗位发起咨询</button>
          </div>
        </div>
      </div>
    </Teleport>

    <Teleport to="body">
      <div
        v-if="inquiryDialog"
        class="inquiry-modal-mask"
        @click.self="closeInquiry"
      >
        <div class="inquiry-modal-box" @click.stop>
          <h3 class="inquiry-modal-title">向管理员发起咨询</h3>
          <p class="inquiry-modal-desc">咨询将发送给管理员，您可在「我的消息」中查看回复。</p>
          <p v-if="inquiryJob.jobName" class="inquiry-modal-job">岗位：{{ inquiryJob.jobName }}</p>
          <div class="form-row">
            <label class="form-label">咨询标题</label>
            <input v-model="inquiryForm.title" class="form-input" type="text" placeholder="例如：关于该岗位的咨询" />
          </div>
          <div class="form-row">
            <label class="form-label">咨询内容（选填）</label>
            <textarea v-model="inquiryForm.content" class="form-input inquiry-textarea" rows="4" placeholder="请简要描述您的问题或意向" />
          </div>
          <p v-if="inquiryError" class="inquiry-modal-err">{{ inquiryError }}</p>
          <div class="inquiry-modal-actions">
            <button type="button" class="admin-btn" @click="closeInquiry">取消</button>
            <button type="button" class="admin-btn admin-btn--primary" :disabled="inquirySending" @click="submitInquiry">
              {{ inquirySending ? '发送中…' : '发送咨询' }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.smart-match-main { display: flex; flex-direction: column; }
.smart-match-header {
  display: flex; align-items: center; justify-content: space-between; gap: 16px;
  margin-bottom: 14px; flex-shrink: 0;
}
.smart-match-title-block { flex: 1; min-width: 0; }
.smart-match-user-wrap { flex-shrink: 0; }
.smart-match-avatar {
  width: 40px; height: 40px; border-radius: 50%;
  background: linear-gradient(135deg, #6366f1, #4f46e5); color: #fff;
  display: flex; align-items: center; justify-content: center; cursor: pointer;
  transition: transform 0.2s, box-shadow 0.2s; overflow: hidden;
}
.smart-match-avatar:hover {
  transform: scale(1.05); box-shadow: 0 4px 12px rgba(99, 102, 241, 0.4);
}
.smart-match-avatar-img {
  width: 100%; height: 100%; object-fit: cover; display: block;
}
.smart-match-error { color: #dc2626; padding: 12px 0; }
.smart-match-loading { text-align: center; color: #64748b; padding: 48px; }
.smart-match-empty {
  text-align: center; color: #64748b; padding: 48px 24px;
  display: flex; flex-direction: column; align-items: center; gap: 16px;
}
.smart-match-empty-icon { opacity: 0.5; }
.smart-match-cards {
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-width: 980px;
  width: 100%;
}
.smart-match-card { padding: 14px 16px; }
.smart-match-pagination {
  display: flex;
  justify-content: flex-end;
  padding: 2px 0 0;
  flex-shrink: 0;
}
.smart-match-card-head {
  display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 10px;
}
.smart-match-resume-info { display: flex; align-items: center; gap: 12px; }
.smart-match-doc-icon { font-size: 22px; color: #6366f1; }
.smart-match-resume-name { font-size: 16px; font-weight: 600; color: #1e293b; }
.smart-match-resume-meta { font-size: 12px; color: #64748b; margin-top: 2px; }
.smart-match-actions { display: flex; align-items: center; gap: 10px; flex-shrink: 0; }
.smart-match-run-btn,
.smart-match-refresh-btn {
  min-height: 32px;
}
.smart-match-preference {
  margin: 0 0 10px;
  padding: 10px;
  border: 1px dashed #cbd5e1;
  border-radius: 10px;
  background: #f8fafc;
}
.smart-match-preference-title {
  margin-bottom: 8px;
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.smart-match-preference-title small {
  color: #64748b;
  font-size: 11px;
  font-weight: 500;
}
.smart-match-preference-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(180px, 1fr));
  gap: 10px;
}
.preference-field label {
  display: block;
  margin-bottom: 4px;
  color: #475569;
  font-size: 12px;
}
.smart-match-preference .form-input {
  padding: 8px 10px;
  font-size: 13px;
  border-radius: 9px;
}
.preference-combo {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 118px;
  gap: 8px;
}
.preference-priority {
  width: 100%;
  padding: 8px 9px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #fff;
  color: #334155;
  font-size: 13px;
  box-sizing: border-box;
}
.preference-priority:disabled {
  color: #94a3b8;
  background: #f1f5f9;
  cursor: not-allowed;
}
.smart-match-list-title { font-size: 13px; font-weight: 600; color: #64748b; margin-bottom: 12px; }
.smart-match-list { display: flex; flex-direction: column; gap: 10px; }
.smart-match-collapse-btn {
  display:flex; align-items:center; justify-content:space-between; width:100%;
  border:none; background:#f8fafc; color:#334155; padding:8px 10px; border-radius:10px; cursor:pointer; font-size:13px; font-weight:600;
}
.smart-match-list-body {
  margin-top: 8px;
  display:flex;
  flex-direction:column;
  gap:8px;
  max-height: 172px;
  overflow-y: auto;
  padding-right: 4px;
}
.smart-match-no-result {
  padding: 10px 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  color: #64748b;
  font-size: 13px;
}
.smart-match-item {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 9px 12px; background: #f8fafc; border-radius: 10px; border: 1px solid #e2e8f0;
  position: relative;
}
.smart-match-item-main { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; min-width: 0; }
.smart-match-job-name { font-weight: 500; color: #334155; }
.smart-match-city,
.smart-match-salary {
  font-size: 12px;
  color: #64748b;
}
.smart-match-score { font-size: 13px; font-weight: 600; }
.smart-match-score--high { color: #22c55e; }
.smart-match-score--mid { color: #f59e0b; }
.smart-match-score--low { color: #ef4444; }
.smart-match-item-actions {
  display: grid;
  grid-template-columns: 112px 88px 88px;
  align-items: center;
  gap: 8px;
  flex: 0 0 auto;
}
.smart-match-detail-btn {
  width: 100%;
  min-height: 32px;
  padding: 6px 10px;
  border-radius: 8px;
  border: 1px solid #94a3b8;
  background: #fff;
  color: #334155;
  font-size: 13px;
  cursor: pointer;
}
.smart-match-detail-btn:hover { background: #f1f5f9; }
.smart-match-apply-btn {
  width: 100%;
  min-height: 32px;
  padding: 6px 10px; border-radius: 8px; border: 1px solid #10b981; background: #fff; color: #10b981;
  font-size: 13px; cursor: pointer; flex-shrink: 0;
}
.smart-match-apply-btn:hover { background: #ecfdf5; }
.smart-match-apply-btn--applied,
.smart-match-apply-btn:disabled {
  border-color: #cbd5e1;
  color: #94a3b8;
  background: #f8fafc;
  cursor: not-allowed;
}
.smart-match-inquiry-btn {
  width: 100%;
  min-height: 32px;
  padding: 6px 10px; border-radius: 8px; border: 1px solid #6366f1; background: #fff; color: #6366f1;
  font-size: 13px; cursor: pointer; flex-shrink: 0; position: relative; z-index: 2;
}
.smart-match-inquiry-btn:hover { background: #eef2ff; }
.smart-match-refresh-btn {
  padding: 6px 12px; font-size: 12px; color: #64748b; background: #f1f5f9; border: none; border-radius: 8px; cursor: pointer;
}
.smart-match-refresh-btn:hover:not(:disabled) { background: #e2e8f0; color: #475569; }
.smart-match-refresh-btn:disabled { opacity: 0.6; cursor: not-allowed; }
.inquiry-modal-mask {
  position: fixed; inset: 0; background: rgba(0,0,0,0.45); z-index: 9999;
  display: flex; align-items: center; justify-content: center; padding: 20px;
}
.inquiry-modal-box {
  background: #fff; border-radius: 20px; padding: 24px; max-width: 480px; width: 100%;
  box-shadow: 0 25px 50px -12px rgba(0,0,0,0.25);
}
.inquiry-modal-title { font-size: 18px; font-weight: 600; margin: 0 0 8px; color: #1e293b; }
.inquiry-modal-desc { font-size: 14px; color: #64748b; margin: 0 0 8px; }
.inquiry-modal-job { font-size: 14px; color: #475569; margin: 0 0 16px; padding: 10px 12px; background: #f8fafc; border-radius: 10px; }
.form-row { margin-bottom: 16px; }
.form-label { display: block; font-size: 14px; font-weight: 500; color: #334155; margin-bottom: 6px; }
.form-input { width: 100%; padding: 10px 12px; border: 1px solid #e2e8f0; border-radius: 10px; font-size: 14px; box-sizing: border-box; }
.inquiry-textarea { resize: vertical; min-height: 80px; }
.inquiry-modal-err { color: #dc2626; font-size: 13px; margin-top: 8px; }
.inquiry-modal-actions { display: flex; justify-content: flex-end; gap: 12px; margin-top: 20px; }
.smart-detail-modal { max-width: 900px; }
.smart-detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(200px, 1fr));
  gap: 10px;
  margin-bottom: 14px;
}
.smart-detail-kv {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #f8fafc;
  padding: 10px 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.smart-detail-kv span {
  font-size: 12px;
  color: #64748b;
}
.smart-detail-kv strong {
  color: #1e293b;
  font-size: 14px;
}
.smart-detail-final { color: #4f46e5 !important; }
.smart-detail-radar {
  width: 100%;
  height: 300px;
  margin-top: 6px;
}
.smart-detail-basic-note {
  margin-top: 10px;
  padding: 12px 14px;
  border: 1px solid #e0e7ff;
  border-radius: 12px;
  background: #eef2ff;
  color: #4338ca;
  font-size: 13px;
  line-height: 1.6;
}
@media (max-width: 900px) {
  .smart-match-preference-form,
  .smart-detail-grid {
    grid-template-columns: 1fr;
  }

  .preference-combo {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .smart-match-item {
    align-items: stretch;
    flex-direction: column;
  }

  .smart-match-item-actions {
    grid-template-columns: minmax(112px, 1fr) minmax(88px, 1fr) minmax(88px, 1fr);
  }
}
</style>
