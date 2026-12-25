<script setup>
import { computed, onMounted, ref } from 'vue'
import { Delete, ArrowLeft, Message, Edit, ArrowDown, ArrowRight } from '@element-plus/icons-vue'
import { ElMessageBox } from 'element-plus'
import { adminDeleteMessage, adminGetInquiryUnreadCount, adminListInquiries, adminReplyToInquiry, getJobSummaryList } from '../../api/api'

const userId = computed(() => localStorage.getItem('userId'))
const loading = ref(false)
const error = ref('')
const messages = ref([])
const jobList = ref([])
const replyText = ref({})
const replyingId = ref(null)
const deleteLoadingId = ref(null)
const unreadInquiryCount = ref(0)
const collapsed = ref({ pending: false, replied: false, interview: false })
const routerBack = () => window.history.back()

async function fetchUnread() {
  const id = userId.value
  if (!id) return
  try {
    const n = await adminGetInquiryUnreadCount(id)
    unreadInquiryCount.value = typeof n === 'number' ? n : (n || 0)
    window.dispatchEvent(new Event('enterprise-admin-messages-updated'))
  } catch (_) {
    unreadInquiryCount.value = 0
  }
}

async function fetchData() {
  const id = userId.value
  if (!id) return
  loading.value = true
  error.value = ''
  try {
    const [list, jobs] = await Promise.all([adminListInquiries(id), getJobSummaryList().catch(() => [])])
    messages.value = Array.isArray(list) ? list : []
    jobList.value = Array.isArray(jobs) ? jobs : []
  } catch (e) {
    error.value = e.message || '加载消息失败'
  } finally {
    loading.value = false
  }
}

const pendingMessages = computed(() => messages.value.filter(m => m.type === 'inquiry' && m.status !== 'replied'))
const repliedMessages = computed(() => messages.value.filter(m => m.status === 'replied' || m.type === 'inquiry_reply'))
const interviewMessages = computed(() => messages.value.filter(m => m.type === 'interview'))

function formatTime(t) {
  if (!t) return '--'
  const d = new Date(t)
  return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

function resolveJobName(jobId) {
  if (!jobId) return '岗位'
  const job = jobList.value.find(j => j.id === Number(jobId))
  return job ? (job.jobName || '未知岗位') : '未知岗位'
}

function contentDisplay(content) {
  if (!content) return ''
  return content.replace(/\[岗位ID:\s*(\d+)\]/g, (_, id) => {
    const job = jobList.value.find(j => j.id === Number(id))
    return job ? `岗位：${job.jobName || '未知岗位'}` : '岗位：未知'
  })
}

function toggleSection(key) {
  collapsed.value[key] = !collapsed.value[key]
}

async function submitReply(m) {
  const text = (replyText.value[m.id] || '').trim()
  if (!text) return
  replyingId.value = m.id
  try {
    await adminReplyToInquiry(m.id, userId.value, text)
    replyText.value[m.id] = ''
    await fetchData()
    await fetchUnread()
  } catch (e) {
    error.value = e.message || '回复失败'
  } finally {
    replyingId.value = null
  }
}

async function deleteMessage(m) {
  try {
    await ElMessageBox.confirm('确定删除这条消息吗？', '删除确认', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch (_) {
    return
  }
  deleteLoadingId.value = m.id
  try {
    await adminDeleteMessage(m.id, userId.value)
    await fetchData()
    await fetchUnread()
  } catch (e) {
    error.value = e.message || '删除失败'
  } finally {
    deleteLoadingId.value = null
  }
}

onMounted(async () => {
  await fetchData()
  await fetchUnread()
})
</script>

<template>
  <div class="ea-msg-page">
    <div class="ea-msg-topbar">
      <button class="ea-back-btn" type="button" @click="routerBack">
        <el-icon :size="16"><ArrowLeft /></el-icon>返回
      </button>
      <div>
        <h1 class="ea-title">我的消息</h1>
        <p class="ea-subtitle">收到的咨询、已回复消息和面试通知分区展示</p>
      </div>
    </div>

    <div class="ea-stats-row">
      <div class="ea-stat"><span>收到的咨询</span><strong>{{ pendingMessages.length }}</strong></div>
      <div class="ea-stat"><span>已回复</span><strong>{{ repliedMessages.length }}</strong></div>
      <div class="ea-stat"><span>未处理</span><strong>{{ unreadInquiryCount }}</strong></div>
    </div>

    <div class="ea-card admin-card">
      <div v-if="error" class="ea-error">{{ error }}</div>
      <div v-else-if="loading" class="ea-loading">加载中…</div>
      <div v-else class="ea-sections">
        <section class="ea-section">
          <div class="ea-section-head" @click="toggleSection('pending')">
            <div class="ea-section-title-wrap">
              <h2>收到的咨询</h2>
              <span class="ea-badge">{{ pendingMessages.length }}</span>
            </div>
            <el-icon class="ea-collapse-icon"><component :is="collapsed.pending ? ArrowRight : ArrowDown" /></el-icon>
          </div>
          <transition name="fade-slide">
            <div v-show="!collapsed.pending" class="ea-section-body">
              <div v-if="pendingMessages.length" class="ea-list">
                <article v-for="m in pendingMessages" :key="m.id" class="ea-item">
                  <div class="ea-item-head">
                    <div>
                      <div class="ea-tag ea-tag--inquiry">收到的咨询</div>
                      <h3 class="ea-item-title">{{ m.title || '咨询' }}</h3>
                    </div>
                    <button class="ea-icon-btn" type="button" :disabled="deleteLoadingId === m.id" @click="deleteMessage(m)">
                      <el-icon><Delete /></el-icon>
                    </button>
                  </div>
                  <p class="ea-content">{{ contentDisplay(m.content) }}</p>
                  <div class="ea-meta">
                    <span>{{ formatTime(m.createTime) }}</span>
                    <span v-if="m.jobId">{{ resolveJobName(m.jobId) }}</span>
                    <span>{{ m.status || 'pending' }}</span>
                  </div>
                  <div class="ea-reply-box">
                    <textarea v-model="replyText[m.id]" class="ea-reply-input" rows="3" placeholder="输入回复内容"></textarea>
                    <div class="ea-reply-actions">
                      <button class="ea-reply-btn" type="button" :disabled="replyingId === m.id" @click="submitReply(m)">
                        <el-icon><Edit /></el-icon>
                        {{ replyingId === m.id ? '回复中…' : '回复' }}
                      </button>
                    </div>
                  </div>
                </article>
              </div>
              <div v-else class="ea-empty-inline">暂无收到的咨询</div>
            </div>
          </transition>
        </section>

        <section class="ea-section">
          <div class="ea-section-head" @click="toggleSection('replied')">
            <div class="ea-section-title-wrap">
              <h2>已回复</h2>
              <span class="ea-badge">{{ repliedMessages.length }}</span>
            </div>
            <el-icon class="ea-collapse-icon"><component :is="collapsed.replied ? ArrowRight : ArrowDown" /></el-icon>
          </div>
          <transition name="fade-slide">
            <div v-show="!collapsed.replied" class="ea-section-body">
              <div v-if="repliedMessages.length" class="ea-list">
                <article v-for="m in repliedMessages" :key="m.id" class="ea-item ea-item--muted">
                  <div class="ea-item-head">
                    <div>
                      <div class="ea-tag ea-tag--inquiry_reply">已回复</div>
                      <h3 class="ea-item-title">{{ m.title || '咨询回复' }}</h3>
                    </div>
                    <button class="ea-icon-btn" type="button" :disabled="deleteLoadingId === m.id" @click="deleteMessage(m)">
                      <el-icon><Delete /></el-icon>
                    </button>
                  </div>
                  <p class="ea-content">{{ contentDisplay(m.content) }}</p>
                  <div class="ea-meta">
                    <span>{{ formatTime(m.createTime) }}</span>
                    <span v-if="m.jobId">{{ resolveJobName(m.jobId) }}</span>
                    <span>{{ m.status || 'replied' }}</span>
                  </div>
                </article>
              </div>
              <div v-else class="ea-empty-inline">暂无已回复消息</div>
            </div>
          </transition>
        </section>

        <section class="ea-section">
          <div class="ea-section-head" @click="toggleSection('interview')">
            <div class="ea-section-title-wrap">
              <h2>面试通知</h2>
              <span class="ea-badge">{{ interviewMessages.length }}</span>
            </div>
            <el-icon class="ea-collapse-icon"><component :is="collapsed.interview ? ArrowRight : ArrowDown" /></el-icon>
          </div>
          <transition name="fade-slide">
            <div v-show="!collapsed.interview" class="ea-section-body">
              <div v-if="interviewMessages.length" class="ea-list">
                <article v-for="m in interviewMessages" :key="m.id" class="ea-item ea-item--info">
                  <div class="ea-item-head">
                    <div>
                      <div class="ea-tag ea-tag--interview">面试通知</div>
                      <h3 class="ea-item-title">{{ m.title || '面试通知' }}</h3>
                    </div>
                    <button class="ea-icon-btn" type="button" :disabled="deleteLoadingId === m.id" @click="deleteMessage(m)">
                      <el-icon><Delete /></el-icon>
                    </button>
                  </div>
                  <p class="ea-content">{{ contentDisplay(m.content) }}</p>
                  <div class="ea-meta">
                    <span>{{ formatTime(m.createTime) }}</span>
                    <span v-if="m.jobId">{{ resolveJobName(m.jobId) }}</span>
                    <span>{{ m.status || 'pending' }}</span>
                  </div>
                </article>
              </div>
              <div v-else class="ea-empty-inline">暂无面试通知</div>
            </div>
          </transition>
        </section>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ea-msg-page { width: 100%; max-width: 1100px; margin: 0 auto; }
.ea-msg-topbar { display:flex; align-items:center; gap:12px; margin-bottom:16px; }
.ea-back-btn { display:inline-flex; align-items:center; gap:4px; padding:6px 10px; border:none; background:#f1f5f9; border-radius:10px; cursor:pointer; }
.ea-title { margin:0; font-size:22px; color:#1e293b; }
.ea-subtitle { margin:4px 0 0; color:#64748b; font-size:13px; }
.ea-stats-row { display:grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap:12px; margin-bottom:14px; }
.ea-stat { background:#fff; border:1px solid #e2e8f0; border-radius:14px; padding:12px 14px; display:flex; align-items:flex-end; justify-content:space-between; }
.ea-stat span { color:#64748b; font-size:12px; }
.ea-stat strong { font-size:20px; color:#1e293b; }
.ea-sections { display:flex; flex-direction:column; gap:16px; }
.ea-section { padding: 0; border:1px solid #e2e8f0; border-radius:16px; background:#f8fafc; overflow:hidden; }
.ea-section-head { display:flex; align-items:center; justify-content:space-between; padding:14px 16px; cursor:pointer; user-select:none; background:#f8fafc; }
.ea-section-title-wrap { display:flex; align-items:center; gap:10px; }
.ea-section-head h2 { margin:0; font-size:16px; color:#1e293b; }
.ea-badge { display:inline-flex; align-items:center; justify-content:center; min-width:28px; padding:4px 8px; border-radius:999px; background:#e0e7ff; color:#4338ca; font-size:12px; font-weight:600; }
.ea-collapse-icon { color:#64748b; }
.ea-section-body { padding:0 14px 14px; }
.ea-list { display:flex; flex-direction:column; gap:14px; }
.ea-item { position:relative; padding:18px; border:1px solid #e2e8f0; border-radius:16px; background:#fff; }
.ea-item--muted { background:#fdfdfd; }
.ea-item--info { background:#f8fbff; }
.ea-item-head { display:flex; justify-content:space-between; gap:12px; }
.ea-tag { display:inline-block; padding:4px 10px; border-radius:8px; font-size:11px; font-weight:600; margin-bottom:8px; }
.ea-tag--inquiry { background:#e0e7ff; color:#4338ca; }
.ea-tag--inquiry_reply { background:#dcfce7; color:#166534; }
.ea-tag--interview { background:#dbeafe; color:#1d4ed8; }
.ea-item-title { margin:0; font-size:16px; color:#1e293b; }
.ea-content { margin:10px 0; color:#475569; line-height:1.6; white-space:pre-wrap; }
.ea-meta { display:flex; gap:12px; flex-wrap:wrap; color:#94a3b8; font-size:12px; }
.ea-reply-box { margin-top:12px; }
.ea-reply-input { width:100%; box-sizing:border-box; border:1px solid #dbe2ea; border-radius:12px; padding:10px 12px; font-size:14px; outline:none; }
.ea-reply-actions { margin-top:8px; display:flex; justify-content:flex-end; }
.ea-reply-btn { display:inline-flex; align-items:center; gap:6px; border:none; background:linear-gradient(135deg,#4f46e5,#6366f1); color:#fff; padding:8px 14px; border-radius:10px; cursor:pointer; }
.ea-icon-btn { position:absolute; top:14px; right:14px; border:none; background:#fff; width:34px; height:34px; border-radius:10px; cursor:pointer; box-shadow:0 4px 12px rgba(15, 23, 42, 0.08); color:#64748b; opacity:0; transform: translateY(-2px); transition: opacity .2s, transform .2s, color .2s, box-shadow .2s; }
.ea-item:hover .ea-icon-btn { opacity:1; transform: translateY(0); }
.ea-icon-btn:hover { color:#dc2626; box-shadow:0 6px 14px rgba(220,38,38,0.12); }
.ea-error { color:#dc2626; padding:12px 0; }
.ea-loading { color:#64748b; padding:18px 0; text-align:center; }
.ea-empty-inline { color:#94a3b8; font-size:13px; padding:10px 2px 2px; }
.fade-slide-enter-active, .fade-slide-leave-active { transition: all .2s ease; }
.fade-slide-enter-from, .fade-slide-leave-to { opacity:0; transform: translateY(-4px); }
@media (max-width: 900px) { .ea-stats-row { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 640px) { .ea-stats-row { grid-template-columns: 1fr; } }
</style>
