<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { adminConfirmMaintenanceIssue, adminMaintenance, adminMaintenanceStatus } from '../../api/api'
import {
  CircleCheck,
  Clock,
  DataAnalysis,
  Document,
  Refresh,
  Setting,
  Tools,
  UserFilled,
  WarningFilled
} from '@element-plus/icons-vue'

const role = computed(() => localStorage.getItem('role') || 'user')
const isSystemAdmin = computed(() => role.value === 'system_admin')

const loading = ref(false)
const actionLoading = ref(false)
const error = ref('')
const success = ref('')
const lastRunAt = ref(localStorage.getItem('systemMaintenanceLastRunAt') || '')
const maintenanceStatus = ref(null)
const maintenanceResult = ref(null)
const confirmingKey = ref('')

const summary = computed(() => maintenanceStatus.value?.summary || {})
const components = computed(() => maintenanceStatus.value?.components || [])
const consistency = computed(() => maintenanceStatus.value?.consistency || [])
const lastActions = computed(() => maintenanceResult.value?.actions || [])
const issueTotal = computed(() =>
  consistency.value.reduce((sum, item) => sum + (Number.isFinite(Number(item.issueCount)) ? Number(item.issueCount) : 0), 0)
)
const unconfirmedIssueTotal = computed(() =>
  consistency.value.reduce((sum, item) => {
    const count = Number(item.issueCount)
    return sum + (Number.isFinite(count) && count > 0 && !item.confirmed ? count : 0)
  }, 0)
)
const issueStatusText = computed(() => {
  if (issueTotal.value <= 0) return '正常'
  return unconfirmedIssueTotal.value > 0 ? '需确认' : '已确认'
})

const healthCards = computed(() => [
  { label: '用户账号', value: summary.value.userCount || 0, icon: UserFilled, tone: 'indigo', status: '已巡检' },
  { label: '简历数据', value: summary.value.resumeCount || 0, icon: Document, tone: 'amber', status: '已巡检' },
  { label: '岗位数据', value: summary.value.jobCount || 0, icon: Setting, tone: 'green', status: '已巡检' },
  { label: '待确认引用', value: issueTotal.value, icon: DataAnalysis, tone: issueTotal.value > 0 ? 'amber' : 'cyan', status: issueStatusText.value }
])

const maintenanceTasks = computed(() => [
  {
    key: 'basic',
    title: '安全维护包',
    desc: '一次性刷新岗位缓存、重算未读消息缓存，并检查知识库向量索引。',
    icon: Tools,
    status: actionLoading.value ? '执行中' : '可执行',
    detail: '不删除数据、不修改用户资料、不批量改写业务记录。'
  },
  {
    key: 'vector',
    title: '数据一致性巡检',
    desc: '只读检查简历、岗位、分析、匹配、知识库与消息之间的引用关系。',
    icon: DataAnalysis,
    status: issueStatusText.value,
    detail: issueTotal.value > 0
      ? `发现 ${issueTotal.value} 条异常引用，其中 ${unconfirmedIssueTotal.value} 条还未确认。`
      : '未发现异常引用。'
  },
  {
    key: 'cache',
    title: '缓存健康检查',
    desc: '检查 Redis 读写状态，并在维护执行后给出缓存刷新结果。',
    icon: Refresh,
    status: componentStatusLabel(findComponentStatus('Redis 缓存')),
    detail: findComponentDetail('Redis 缓存') || '等待巡检结果。'
  }
])

const runLogs = computed(() => {
  const logs = []
  lastActions.value.forEach(action => {
    logs.push({
      title: action.label,
      time: action.time,
      desc: action.detail,
      status: action.status
    })
  })
  if (lastRunAt.value) {
    logs.push({
      title: '最近一次安全维护',
      time: lastRunAt.value,
      desc: maintenanceResult.value?.safetyNote || '最近一次手动维护流程执行完成。',
      status: 'done'
    })
  }
  consistency.value
    .filter(item => item.confirmed)
    .forEach(item => {
      logs.push({
        title: `${item.label}已确认`,
        time: item.lastConfirmedAt,
        desc: `确认数量 ${item.lastConfirmedCount} 条；${item.confirmationNote || '已人工核对，后续按业务规则处理。'}`,
        status: 'done'
      })
    })
  logs.push({
    title: '维护面板已就绪',
    time: maintenanceStatus.value?.lastCheckedAt || '当前会话',
    desc: maintenanceStatus.value?.safetyNote || '可在此集中查看系统状态并触发安全运维操作。',
    status: 'done'
  })
  return logs
})

function findComponentStatus(name) {
  return components.value.find(item => item.name === name)?.status || ''
}

function findComponentDetail(name) {
  return components.value.find(item => item.name === name)?.detail || ''
}

function statusClass(status) {
  if (status === 'healthy' || status === 'done') return 'is-healthy'
  if (status === 'warning') return 'is-warning'
  return 'is-muted'
}

function componentStatusLabel(status) {
  if (status === 'healthy') return '正常'
  if (status === 'warning') return '需关注'
  if (status === 'done') return '已完成'
  return '待巡检'
}

function formatTime(t) {
  if (!t) return '--'
  const d = new Date(t)
  return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

async function fetchMaintenanceStatus() {
  if (!isSystemAdmin.value) return
  loading.value = true
  error.value = ''
  try {
    maintenanceStatus.value = await adminMaintenanceStatus()
  } catch (e) {
    error.value = e.message || '加载系统状态失败'
  } finally {
    loading.value = false
  }
}

async function runMaintenance() {
  try {
    await ElMessageBox.confirm('本次维护只刷新缓存、重算未读消息数并检查索引，不会删除数据或修改用户资料。确定现在执行吗？', '执行安全维护', {
      confirmButtonText: '执行安全维护',
      cancelButtonText: '取消',
      type: 'info'
    })
  } catch (_) {
    return
  }

  actionLoading.value = true
  error.value = ''
  success.value = ''
  try {
    const result = await adminMaintenance()
    const now = new Date().toISOString()
    lastRunAt.value = now
    maintenanceResult.value = result
    maintenanceStatus.value = result
    localStorage.setItem('systemMaintenanceLastRunAt', now)
    success.value = result?.safetyNote || '安全维护已执行'
  } catch (e) {
    error.value = e.message || '系统维护执行失败'
  } finally {
    actionLoading.value = false
  }
}

async function confirmIssue(item) {
  const count = Number(item.issueCount)
  if (!Number.isFinite(count) || count <= 0) return
  const message = [
    `确认对象：${item.confirmationScope || item.label}`,
    `当前数量：${count} 条`,
    `确认内容：${item.detail}`,
    item.confirmationMeaning || '确认只代表管理员已人工核对，不会自动删除或修复数据。',
    '确认后系统会记录确认人、确认时间和当时数量；如果后续数量变化，需要重新确认。'
  ].join('\n\n')
  try {
    await ElMessageBox.confirm(message, '确认巡检项', {
      confirmButtonText: '确认已人工核对',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch (_) {
    return
  }

  confirmingKey.value = item.key
  error.value = ''
  success.value = ''
  try {
    maintenanceStatus.value = await adminConfirmMaintenanceIssue({
      key: item.key,
      issueCount: count,
      note: '已人工核对，后续按业务规则处理。'
    })
    success.value = `${item.label}已确认，本次操作没有修改业务数据`
  } catch (e) {
    error.value = e.message || '确认失败'
  } finally {
    confirmingKey.value = ''
  }
}

onMounted(fetchMaintenanceStatus)
</script>

<template>
  <div v-if="isSystemAdmin" class="admin-page maintenance-page">
    <div class="admin-page-header maintenance-header">
      <div>
        <h1 class="admin-page-title">系统维护</h1>
        <p class="admin-page-subtitle">只读巡检与安全缓存维护，不执行自动删除或批量改写</p>
      </div>
    </div>

    <div v-if="error" class="maintenance-alert maintenance-alert--error">{{ error }}</div>
    <div v-if="success" class="maintenance-alert maintenance-alert--success">{{ success }}</div>

    <section class="maintenance-overview">
      <article v-for="item in healthCards" :key="item.label" class="maintenance-stat">
        <div class="maintenance-stat-icon" :class="'maintenance-stat-icon--' + item.tone">
          <el-icon :size="24"><component :is="item.icon" /></el-icon>
        </div>
        <div class="maintenance-stat-main">
          <div class="maintenance-stat-value">{{ loading ? '…' : item.value }}</div>
          <div class="maintenance-stat-label">{{ item.label }}</div>
        </div>
        <span class="maintenance-status">
          <el-icon><CircleCheck /></el-icon>
          {{ item.status }}
        </span>
      </article>
    </section>

    <section class="maintenance-grid">
      <div class="maintenance-panel maintenance-panel--tasks">
        <div class="maintenance-panel-head">
          <h2>维护任务</h2>
          <p>当前任务全部为安全动作，可用于日常低风险巡检和缓存校正。</p>
        </div>
        <div class="maintenance-task-list">
          <article v-for="task in maintenanceTasks" :key="task.key" class="maintenance-task">
            <div class="maintenance-task-icon">
              <el-icon :size="22"><component :is="task.icon" /></el-icon>
            </div>
            <div class="maintenance-task-body">
              <div class="maintenance-task-title-row">
                <h3>{{ task.title }}</h3>
                <span class="maintenance-task-badge">{{ task.status }}</span>
              </div>
              <p>{{ task.desc }}</p>
              <p class="maintenance-task-detail">{{ task.detail }}</p>
            </div>
            <button
              v-if="task.key === 'basic'"
              class="maintenance-task-btn"
              type="button"
              :disabled="actionLoading"
              @click="runMaintenance"
            >
              执行
            </button>
          </article>
        </div>
      </div>

      <div class="maintenance-panel">
        <div class="maintenance-panel-head">
          <h2>组件状态</h2>
          <p>来自后端实时巡检结果。</p>
        </div>
        <div class="maintenance-component-list">
          <div v-for="item in components" :key="item.name" class="maintenance-component">
            <span class="maintenance-component-dot" :class="statusClass(item.status)"></span>
            <div>
              <div class="maintenance-log-title">{{ item.name }}</div>
              <p>{{ item.detail }}</p>
            </div>
          </div>
        </div>
      </div>

      <div class="maintenance-panel maintenance-panel--wide">
        <div class="maintenance-panel-head">
          <h2>一致性巡检</h2>
          <p>确认代表已人工核对并知悉，不会自动修复或删除。</p>
        </div>
        <div class="maintenance-consistency-list">
          <div v-for="item in consistency" :key="item.label" class="maintenance-consistency">
            <span class="maintenance-result-status" :class="statusClass(item.status)">
              {{ item.issueCount ?? '--' }}
            </span>
            <div>
              <div class="maintenance-consistency-head">
                <div class="maintenance-log-title">{{ item.label }}</div>
                <span v-if="item.confirmed" class="maintenance-confirmed-tag">已确认</span>
              </div>
              <p>{{ item.message }}</p>
              <p v-if="item.issueCount > 0" class="maintenance-confirm-meaning">
                {{ item.confirmationMeaning }}
              </p>
              <button
                v-if="item.issueCount > 0"
                class="maintenance-confirm-btn"
                type="button"
                :disabled="confirmingKey === item.key"
                @click="confirmIssue(item)"
              >
                {{ item.confirmed ? '重新确认' : (confirmingKey === item.key ? '确认中…' : '确认已核对') }}
              </button>
            </div>
          </div>
        </div>
      </div>

      <div class="maintenance-panel maintenance-panel--wide">
        <div class="maintenance-panel-head">
          <h2>最近记录</h2>
          <p>用于确认维护动作和巡检确认是否已被触发。</p>
        </div>
        <div class="maintenance-log-list">
          <div v-for="log in runLogs" :key="log.title + log.time" class="maintenance-log">
            <div class="maintenance-log-dot" :class="statusClass(log.status)">
              <el-icon><Clock /></el-icon>
            </div>
            <div>
              <div class="maintenance-log-title">{{ log.title }}</div>
              <div class="maintenance-log-time">{{ formatTime(log.time) }}</div>
              <p>{{ log.desc }}</p>
            </div>
          </div>
        </div>
      </div>

      <div class="maintenance-panel maintenance-panel--wide maintenance-warning">
        <div class="maintenance-warning-head">
          <el-icon><WarningFilled /></el-icon>
          <h2>安全边界</h2>
        </div>
        <p>当前系统维护不提供自动删除、孤儿数据清理、批量修复、账号重置等高风险能力；巡检发现异常后只展示数量，交由管理员确认后再处理。</p>
      </div>
    </section>
  </div>

  <div v-else class="admin-page">
    <div class="admin-page-header">
      <h1 class="admin-page-title">无权限访问</h1>
      <p class="admin-page-subtitle">当前账号没有系统维护权限</p>
    </div>
  </div>
</template>

<style scoped>
.maintenance-page {
  padding-bottom: 24px;
}

.maintenance-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.maintenance-task-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border: none;
  border-radius: 10px;
  background: linear-gradient(135deg, #4f46e5, #6366f1);
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
  transition: transform .2s, box-shadow .2s, opacity .2s;
}

.maintenance-task-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 10px 22px rgba(79, 70, 229, 0.22);
}

.maintenance-task-btn:disabled {
  cursor: not-allowed;
  opacity: .58;
}

.maintenance-alert {
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 12px;
  font-size: 13px;
}

.maintenance-alert--error {
  color: #b91c1c;
  background: #fef2f2;
  border: 1px solid #fecaca;
}

.maintenance-alert--success {
  color: #047857;
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
}

.maintenance-overview {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.maintenance-stat {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  padding: 14px;
  box-shadow: 0 8px 20px rgba(15, 23, 42, 0.05);
}

.maintenance-stat-icon {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  flex-shrink: 0;
}

.maintenance-stat-icon--indigo { background: linear-gradient(135deg, #6366f1, #4f46e5); }
.maintenance-stat-icon--amber { background: linear-gradient(135deg, #f59e0b, #d97706); }
.maintenance-stat-icon--green { background: linear-gradient(135deg, #22c55e, #16a34a); }
.maintenance-stat-icon--cyan { background: linear-gradient(135deg, #06b6d4, #0891b2); }

.maintenance-stat-main {
  min-width: 0;
  flex: 1;
}

.maintenance-stat-value {
  font-size: 22px;
  font-weight: 800;
  line-height: 1;
  color: #1e293b;
}

.maintenance-stat-label {
  margin-top: 5px;
  font-size: 12px;
  color: #64748b;
}

.maintenance-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: #059669;
  font-size: 12px;
  font-weight: 700;
}

.maintenance-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
  align-items: stretch;
}

.maintenance-panel--wide {
  grid-column: 1 / -1;
}

.maintenance-panel {
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  padding: 18px;
  box-shadow: 0 8px 20px rgba(15, 23, 42, 0.05);
}

.maintenance-panel-head {
  margin-bottom: 14px;
}

.maintenance-panel-head h2,
.maintenance-warning-head h2 {
  margin: 0;
  font-size: 16px;
  color: #1e293b;
}

.maintenance-panel-head p {
  margin: 5px 0 0;
  color: #64748b;
  font-size: 13px;
}

.maintenance-task-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.maintenance-task {
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr) auto;
  gap: 12px;
  align-items: center;
  padding: 14px;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  background: #f8fafc;
}

.maintenance-task-icon {
  width: 44px;
  height: 44px;
  border-radius: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #4f46e5;
  background: #e0e7ff;
}

.maintenance-task-icon--muted {
  color: #64748b;
  background: #e2e8f0;
}

.maintenance-task-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.maintenance-task-title-row h3 {
  margin: 0;
  font-size: 15px;
  color: #1e293b;
}

.maintenance-task-body p {
  margin: 6px 0 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.5;
}

.maintenance-task-body .maintenance-task-detail {
  color: #334155;
  font-weight: 600;
}

.maintenance-task-badge {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  color: #047857;
  background: #d1fae5;
  font-size: 11px;
  font-weight: 800;
}

.maintenance-task-badge--muted {
  color: #475569;
  background: #e2e8f0;
}

.maintenance-task-btn {
  min-width: 74px;
  padding: 8px 12px;
}

.maintenance-task-btn:disabled {
  color: #64748b;
  background: #e2e8f0;
}

.maintenance-component-list,
.maintenance-consistency-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.maintenance-task-list,
.maintenance-component-list,
.maintenance-log-list {
  flex: 1;
}

.maintenance-consistency-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.maintenance-component,
.maintenance-consistency {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 10px;
  align-items: flex-start;
  padding: 10px;
  border-radius: 12px;
  background: #f8fafc;
}

.maintenance-consistency-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.maintenance-component p,
.maintenance-consistency p {
  margin: 4px 0 0;
  color: #64748b;
  font-size: 12px;
  line-height: 1.5;
}

.maintenance-confirm-meaning {
  color: #334155;
}

.maintenance-confirmed-tag {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 999px;
  color: #047857;
  background: #d1fae5;
  font-size: 11px;
  font-weight: 800;
}

.maintenance-confirm-btn {
  margin-top: 8px;
  border: 1px solid #c7d2fe;
  border-radius: 9px;
  background: #eef2ff;
  color: #4338ca;
  padding: 6px 10px;
  font-size: 12px;
  font-weight: 800;
  cursor: pointer;
}

.maintenance-confirm-btn:disabled {
  cursor: not-allowed;
  opacity: .6;
}

.maintenance-confirm-btn:hover:not(:disabled) {
  background: #e0e7ff;
}

.maintenance-result-status {
  min-width: 42px;
  height: 24px;
  padding: 0 8px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 800;
}

.maintenance-component-dot {
  width: 10px;
  height: 10px;
  margin-top: 5px;
  border-radius: 999px;
}

.is-healthy {
  color: #047857;
  background: #d1fae5;
}

.is-warning {
  color: #b45309;
  background: #fef3c7;
}

.is-muted {
  color: #475569;
  background: #e2e8f0;
}

.maintenance-log-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.maintenance-log {
  display: grid;
  grid-template-columns: 32px minmax(0, 1fr);
  gap: 10px;
  padding: 10px;
  border-radius: 12px;
  background: #f8fafc;
}

.maintenance-log-dot {
  width: 32px;
  height: 32px;
  border-radius: 999px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #6366f1;
  background: #eef2ff;
}

.maintenance-log-title {
  font-size: 13px;
  font-weight: 800;
  color: #1e293b;
}

.maintenance-log-time {
  margin-top: 2px;
  color: #94a3b8;
  font-size: 12px;
}

.maintenance-log p {
  margin: 5px 0 0;
  color: #64748b;
  font-size: 12px;
  line-height: 1.5;
}

.maintenance-warning {
  background: #fffbeb;
  border-color: #fde68a;
}

.maintenance-warning-head {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #b45309;
}

.maintenance-warning p {
  margin: 10px 0 0;
  color: #92400e;
  font-size: 13px;
  line-height: 1.6;
}

@media (max-width: 1100px) {
  .maintenance-overview {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .maintenance-grid {
    grid-template-columns: 1fr;
  }

  .maintenance-panel--wide {
    grid-column: auto;
  }

  .maintenance-consistency-list {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .maintenance-header {
    flex-direction: column;
  }

  .maintenance-overview {
    width: 100%;
  }

  .maintenance-overview {
    grid-template-columns: 1fr;
  }

  .maintenance-task {
    grid-template-columns: 1fr;
  }

  .maintenance-task-btn {
    width: 100%;
  }
}
</style>
