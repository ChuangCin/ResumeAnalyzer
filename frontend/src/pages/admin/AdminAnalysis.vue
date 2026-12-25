<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { adminListAnalysisPage } from '../../api/api'

const route = useRoute()
const router = useRouter()
const userId = computed(() => localStorage.getItem('userId'))
const role = computed(() => localStorage.getItem('role') || 'user')
const isAdmin = computed(() => role.value === 'system_admin' || role.value === 'enterprise_admin' || role.value === 'admin')
const analysisBasePath = computed(() => route.path.startsWith('/enterprise-admin') ? '/enterprise-admin/analysis' : '/system-admin/analysis')

const list = ref([])
const loading = ref(false)
const error = ref('')
const page = ref(1)
const pageSize = ref(4)
const total = ref(0)

async function fetchList() {
  loading.value = true
  error.value = ''
  try {
    const data = await adminListAnalysisPage(userId.value, page.value, pageSize.value)
    list.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total) || 0
  } catch (e) {
    error.value = e.message || '加载分析结果失败'
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function onPageChange(p) { page.value = p; fetchList() }
function onSizeChange(s) { pageSize.value = s; page.value = 1; fetchList() }
function formatTime(t) { if (!t) return '--'; const d = new Date(t); return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN') }
function summaryShort(summary) { if (!summary) return '--'; return summary.length > 64 ? summary.slice(0, 64) + '…' : summary }
function goDetail(row) { if (row && row.id) router.push(`${analysisBasePath.value}/${row.id}`) }

onMounted(() => { if (isAdmin.value) fetchList() })
</script>

<template>
  <div v-if="isAdmin" class="admin-page analysis-page">
    <div class="admin-page-header">
      <h1 class="admin-page-title">简历分析结果</h1>
      <p class="admin-page-subtitle">企业管理员仅查看自己岗位对应的分析结果</p>
    </div>

    <div v-if="error" class="admin-error">{{ error }}</div>

    <div class="admin-card admin-analysis-shell">
      <div v-if="loading" class="admin-loading">加载中…</div>
      <div v-else class="admin-list-wrap">
        <div v-if="!list.length && !loading" class="admin-empty">暂无分析记录</div>
        <template v-else>
          <div v-for="row in list" :key="row.id" class="admin-analysis-card" @click="goDetail(row)">
            <div class="admin-analysis-main">
              <div class="admin-analysis-head">
                <div>
                  <div class="admin-analysis-title">{{ row.username || '--' }}</div>
                  <div class="admin-analysis-meta">岗位：{{ row.jobName || row.jobId || '--' }}</div>
                </div>
                <div class="admin-analysis-time">{{ formatTime(row.createTime) }}</div>
              </div>
              <div class="admin-analysis-summary">{{ summaryShort(row.summary) }}</div>
            </div>
            <div class="admin-analysis-score-wrap">
              <span class="admin-score" :class="row.score >= 80 ? 'admin-score--high' : row.score >= 60 ? 'admin-score--mid' : 'admin-score--low'">{{ row.score ?? '--' }}</span>
              <span class="admin-score-label">综合分</span>
            </div>
            <div class="admin-analysis-actions">
              <button type="button" class="admin-secondary-btn" @click.stop="goDetail(row)">查看详情</button>
            </div>
          </div>
        </template>
        <div v-if="total > 0" class="admin-pagination-wrap">
          <el-pagination v-model:current-page="page" v-model:page-size="pageSize" :page-sizes="[4, 8, 12]" :total="total" layout="total, sizes, prev, pager, next" @current-change="onPageChange" @size-change="onSizeChange" />
        </div>
      </div>
    </div>
  </div>
  <div v-else class="admin-page">
    <div class="admin-page-header">
      <h1 class="admin-page-title">无权限访问</h1>
      <p class="admin-page-subtitle">当前账号没有分析结果权限</p>
    </div>
  </div>

</template>

<style scoped>
.analysis-page :deep(.admin-page-header),
.analysis-page .admin-page-header { margin-bottom: 12px; }
.admin-analysis-shell { padding: 14px; border-radius: 14px; }
.admin-list-wrap { display: flex; flex-direction: column; gap: 8px; }
.admin-analysis-card { display: grid; grid-template-columns: minmax(0, 1fr) 76px auto; gap: 12px; align-items: center; min-height: 86px; padding: 10px 12px; border: 1px solid #e2e8f0; border-radius: 12px; background: #fff; box-shadow: 0 2px 10px rgba(15, 23, 42, 0.035); cursor: pointer; }
.admin-analysis-card:hover { border-color: #c7d2fe; box-shadow: 0 8px 24px rgba(79, 70, 229, 0.08); }
.admin-analysis-main { cursor: pointer; min-width: 0; }
.admin-analysis-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; margin-bottom: 6px; }
.admin-analysis-title { font-size: 15px; line-height: 1.2; font-weight: 700; color: #1e293b; }
.admin-analysis-meta { font-size: 12px; color: #64748b; }
.admin-analysis-time { flex-shrink: 0; color: #94a3b8; font-size: 12px; }
.admin-analysis-score-wrap { display: flex; flex-direction: column; align-items: center; justify-content: center; min-width: 0; }
.admin-analysis-summary { color: #334155; font-size: 13px; line-height: 1.35; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.admin-analysis-actions { display: flex; gap: 8px; flex-shrink: 0; align-self: center; }
.admin-score { font-weight: 800; font-size: 22px; line-height: 1; }
.admin-score-label { margin-top: 4px; color: #94a3b8; font-size: 11px; }
.admin-score--high { color: #22c55e; }
.admin-score--mid { color: #f59e0b; }
.admin-score--low { color: #ef4444; }
.admin-cell-summary { max-width: 320px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.admin-secondary-btn { padding: 8px 12px; border: 1px solid #e2e8f0; background: #fff; color: #475569; border-radius: 9px; cursor: pointer; white-space: nowrap; }
.admin-secondary-btn:hover { background: #f8fafc; }
.admin-empty { padding: 34px; text-align: center; color: #94a3b8; }
.admin-pagination-wrap { margin-top: 10px; display: flex; justify-content: flex-end; }
@media (max-width: 900px) {
  .admin-analysis-card { grid-template-columns: 1fr; min-height: 0; }
  .admin-analysis-head { flex-direction: column; gap: 4px; }
  .admin-analysis-time { flex-shrink: 1; }
  .admin-analysis-actions { width: 100%; justify-content: stretch; }
  .admin-analysis-actions > button { flex: 1; }
}
</style>
