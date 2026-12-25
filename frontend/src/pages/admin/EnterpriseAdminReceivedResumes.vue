<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ArrowLeft, Document, Bell } from '@element-plus/icons-vue'
import { adminListAppliedResumesPage, adminGetResumePreviewUrl, adminListJobs, adminSendMessage } from '../../api/api'

const routerBack = () => window.history.back()
const userId = computed(() => localStorage.getItem('userId'))
const loading = ref(false)
const error = ref('')
const list = ref([])
const jobs = ref([])
const previewDialog = ref(false)
const previewUrl = ref('')
const previewName = ref('')
const previewLoading = ref(false)
const selectedJobId = ref('')
const sendDialog = ref(false)
const sendLoading = ref(false)
const sendError = ref('')
const sendSuccess = ref('')
const sendTarget = ref(null)
const sendTitle = ref('面试通知')
const sendContent = ref('')
const page = ref(1)
const pageSize = 6

async function fetchList() {
  const id = userId.value
  if (!id) return
  loading.value = true
  error.value = ''
  try {
    const [data, jobData] = await Promise.all([
      adminListAppliedResumesPage(id, 1, 500),
      adminListJobs().catch(() => [])
    ])
    list.value = Array.isArray(data?.list) ? data.list : []
    jobs.value = Array.isArray(jobData) ? jobData : []
  } catch (e) {
    error.value = e.message || '加载收到简历失败'
    list.value = []
    jobs.value = []
  } finally {
    loading.value = false
  }
}

async function openResume(item) {
  if (!item?.resumeId) return
  previewLoading.value = true
  try {
    const data = await adminGetResumePreviewUrl(item.resumeId)
    previewUrl.value = data.previewUrl
    previewName.value = data.fileName || item.title || '简历'
    previewDialog.value = true
  } catch (e) {
    error.value = e.message || '打开简历失败'
  } finally {
    previewLoading.value = false
  }
}

function openSendDialog(item) {
  sendTarget.value = item
  sendTitle.value = '面试通知'
  sendContent.value = `您好，${jobNameById(item.jobId)} 岗位已查看您的简历，现邀请您参加面试。`
  sendError.value = ''
  sendSuccess.value = ''
  sendDialog.value = true
}

async function submitSend() {
  const id = userId.value
  if (!id) {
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
  try {
    await adminSendMessage(id, {
      resumeId: Number(sendTarget.value?.resumeId) || Number(sendTarget.value?.id),
      title,
      content: (sendContent.value || '').trim(),
      jobId: sendTarget.value.jobId
    })
    sendSuccess.value = '已发送面试通知'
    await fetchList()
    setTimeout(() => { sendDialog.value = false }, 800)
  } catch (e) {
    sendError.value = e.message || '发送失败'
  } finally {
    sendLoading.value = false
  }
}

const filteredList = computed(() => {
  if (!selectedJobId.value) return list.value
  return list.value.filter(item => String(item.jobId) === String(selectedJobId.value))
})

const pagedList = computed(() => {
  const start = (page.value - 1) * pageSize
  return filteredList.value.slice(start, start + pageSize)
})

watch(selectedJobId, () => {
  page.value = 1
})

watch(
  () => filteredList.value.length,
  (len) => {
    const maxPage = Math.max(1, Math.ceil(len / pageSize))
    if (page.value > maxPage) page.value = maxPage
  }
)

function formatTime(t) {
  if (!t) return '--'
  const d = new Date(t)
  return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN')
}

function jobOptions() {
  return jobs.value || []
}

function jobNameById(id) {
  const j = jobs.value.find(x => String(x.id) === String(id))
  return j ? j.jobName : `岗位 ${id}`
}

onMounted(fetchList)
</script>

<template>
  <div class="ra-page">
    <div class="ra-topbar">
      <button class="ra-back-btn" type="button" @click="routerBack"><el-icon><ArrowLeft /></el-icon>返回</button>
      <div>
        <h1 class="ra-title">收到简历</h1>
        <p class="ra-subtitle">查看投递到自己岗位的简历记录</p>
      </div>
    </div>

    <div class="ra-card admin-card">
      <div class="ra-filter-row">
        <label class="ra-filter-label">岗位筛选</label>
        <select v-model="selectedJobId" class="ra-filter-select">
          <option value="">全部岗位</option>
          <option v-for="job in jobOptions()" :key="job.id" :value="String(job.id)">{{ job.jobName }}（ID: {{ job.id }}）</option>
        </select>
      </div>
      <div v-if="error" class="ra-error">{{ error }}</div>
      <div v-else-if="loading" class="ra-loading">加载中…</div>
      <div v-else class="ra-list-wrap">
        <div v-if="selectedJobId && !filteredList.length" class="ra-empty">当前岗位没有收到简历</div>
        <template v-else>
          <table class="ra-table">
            <thead>
              <tr>
                <th>简历</th>
                <th>岗位</th>
                <th>投递时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in pagedList" :key="item.id" class="ra-row">
                <td>
                  <button class="ra-link" type="button" @click="openResume(item)">{{ item.title || '投递简历' }}</button>
                </td>
                <td>{{ jobNameById(item.jobId) }}</td>
                <td>{{ formatTime(item.createTime) }}</td>
                <td>
                  <div class="ra-actions">
                    <button type="button" class="ra-btn ra-btn--ghost" @click="openResume(item)">查看简历</button>
                    <button type="button" class="ra-btn ra-btn--primary" @click="openSendDialog(item)">发送面试邀请</button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
          <div v-if="filteredList.length > pageSize" class="ra-pagination">
            <el-pagination
              v-model:current-page="page"
              :page-size="pageSize"
              :total="filteredList.length"
              layout="total, prev, pager, next"
            />
          </div>
        </template>
        <div v-if="!filteredList.length && !selectedJobId" class="ra-empty">暂无收到的简历</div>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="previewDialog" class="ra-mask" @click.self="previewDialog = false">
        <div class="ra-preview-box">
          <div class="ra-preview-head">
            <h3>{{ previewName }}</h3>
            <button class="ra-close-btn" type="button" @click="previewDialog = false">关闭</button>
          </div>
          <iframe v-if="previewUrl" :src="previewUrl" class="ra-iframe"></iframe>
          <div v-else class="ra-loading">预览中…</div>
        </div>
      </div>

      <div v-if="sendDialog" class="ra-mask" @click.self="sendDialog = false">
        <div class="ra-send-box">
          <div class="ra-preview-head">
            <h3>发送面试邀请</h3>
            <button class="ra-close-btn" type="button" @click="sendDialog = false">关闭</button>
          </div>
          <div class="ra-send-tip">将向候选人发送面试通知</div>
          <div class="ra-form-row">
            <label class="ra-form-label">通知标题</label>
            <input v-model="sendTitle" class="ra-form-input" type="text" placeholder="请输入标题" />
          </div>
          <div class="ra-form-row">
            <label class="ra-form-label">通知内容</label>
            <textarea v-model="sendContent" class="ra-form-input ra-form-textarea" rows="4" placeholder="请输入通知内容" />
          </div>
          <p v-if="sendError" class="ra-form-error">{{ sendError }}</p>
          <p v-if="sendSuccess" class="ra-form-success">{{ sendSuccess }}</p>
          <div class="ra-send-actions">
            <button type="button" class="ra-btn ra-btn--ghost" @click="sendDialog = false">取消</button>
            <button type="button" class="ra-btn ra-btn--primary" :disabled="sendLoading" @click="submitSend">{{ sendLoading ? '发送中…' : '发送通知' }}</button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.ra-page { width:100%; max-width:1180px; margin:0 auto; }
.ra-topbar { display:flex; align-items:center; gap:12px; margin-bottom:16px; }
.ra-filter-row { display:flex; align-items:center; gap:10px; margin-bottom:14px; }
.ra-filter-label { font-size:13px; color:#64748b; }
.ra-filter-select { flex:0 0 280px; padding:8px 10px; border:1px solid #dbe2ea; border-radius:10px; }
.ra-back-btn { display:inline-flex; align-items:center; gap:4px; border:none; background:#f1f5f9; border-radius:10px; padding:6px 10px; cursor:pointer; }
.ra-title { margin:0; font-size:22px; color:#1e293b; }
.ra-subtitle { margin:4px 0 0; color:#64748b; font-size:13px; }
.ra-list-wrap { background:#fff; border:1px solid #e2e8f0; border-radius:16px; overflow:hidden; }
.ra-table { width:100%; border-collapse:collapse; }
.ra-table th { padding:14px 16px; text-align:left; font-size:13px; color:#64748b; background:#f8fafc; border-bottom:1px solid #e2e8f0; }
.ra-table td { padding:14px 16px; border-bottom:1px solid #f1f5f9; color:#334155; vertical-align:middle; }
.ra-row:hover { background:#f8fafc; }
.ra-link { background:none; border:none; color:#4f46e5; cursor:pointer; font-size:14px; padding:0; }
.ra-actions { display:flex; gap:10px; flex-wrap:wrap; justify-content:flex-start; }
.ra-pagination { display:flex; justify-content:flex-end; padding:14px 16px; border-top:1px solid #f1f5f9; }
.ra-btn { border:none; border-radius:10px; padding:8px 12px; cursor:pointer; font-size:13px; }
.ra-btn--ghost { background:#f1f5f9; color:#334155; }
.ra-btn--primary { background:#4f46e5; color:#fff; }
.ra-btn--primary:hover { background:#4338ca; }
.ra-empty,.ra-loading,.ra-error { text-align:center; padding:28px 0; color:#64748b; }
.ra-error { color:#dc2626; }
.ra-mask { position:fixed; inset:0; background:rgba(15,23,42,.45); display:flex; align-items:center; justify-content:center; z-index:10000; padding:20px; }
.ra-preview-box { width:100%; max-width:920px; background:#fff; border-radius:18px; padding:16px; box-shadow:0 25px 50px -12px rgba(0,0,0,.24); }
.ra-preview-head { display:flex; justify-content:space-between; align-items:center; gap:12px; margin-bottom:12px; }
.ra-iframe { width:100%; height:72vh; border:none; border-radius:12px; background:#f8fafc; }
.ra-close-btn { border:none; background:#f1f5f9; padding:8px 12px; border-radius:10px; cursor:pointer; }
@media (max-width: 900px) {
  .ra-table, .ra-table thead, .ra-table tbody, .ra-table th, .ra-table td, .ra-table tr { display:block; }
  .ra-table thead { display:none; }
  .ra-table tr { border-bottom:1px solid #e2e8f0; padding:12px 16px; }
  .ra-table td { border:none; padding:8px 0; }
  .ra-table td:first-child { padding-top:0; }
  .ra-actions, .ra-send-actions { flex-direction:column; }
  .ra-btn { width:100%; }
}

.ra-send-box { width:100%; max-width:520px; background:#fff; border-radius:18px; padding:18px; box-shadow:0 25px 50px -12px rgba(0,0,0,.24); }
.ra-send-tip { font-size:13px; color:#64748b; margin-bottom:14px; }
.ra-form-row { display:flex; flex-direction:column; gap:8px; margin-bottom:14px; }
.ra-form-label { font-size:13px; color:#334155; font-weight:600; }
.ra-form-input { width:100%; box-sizing:border-box; border:1px solid #dbe2ea; border-radius:10px; padding:10px 12px; font-size:14px; outline:none; }
.ra-form-input:focus { border-color:#6366f1; box-shadow:0 0 0 3px rgba(99,102,241,.12); }
.ra-form-textarea { resize:vertical; min-height:96px; }
.ra-form-error { color:#dc2626; font-size:13px; margin:0 0 10px; }
.ra-form-success { color:#059669; font-size:13px; margin:0 0 10px; }
.ra-send-actions { display:flex; gap:10px; justify-content:flex-end; }
</style>
