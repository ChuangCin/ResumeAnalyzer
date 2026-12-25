<script setup>
import { computed, onMounted, ref } from 'vue'
import { adminListUsersPage, adminUpdateUser, adminDeleteUser, getCompanyInfo } from '../../api/api'

const role = computed(() => localStorage.getItem('role') || 'user')
const userId = computed(() => Number(localStorage.getItem('userId')) || null)
const isSystemAdmin = computed(() => role.value === 'system_admin')

function roleLabel(r) {
  if (r === 'system_admin') return '系统管理员'
  if (r === 'enterprise_admin') return '企业管理员'
  return '普通用户'
}

function roleTagClass(r) {
  if (r === 'system_admin') return 'admin-tag--system'
  if (r === 'enterprise_admin') return 'admin-tag--enterprise'
  return 'admin-tag--user'
}

function canDeleteUser(user) {
  const targetRole = String(user?.role || '').trim().toLowerCase()
  return targetRole !== 'system_admin' && targetRole !== 'admin'
}

function isEnterpriseAdmin(user) {
  return String(user?.role || '').trim().toLowerCase() === 'enterprise_admin'
}

function displayName(user) {
  return user?.username || user?.phone || user?.email || '--'
}

const list = ref([])
const loading = ref(false)
const error = ref('')
const editingId = ref(null)
const editForm = ref({ phone: '', email: '', username: '' })
const page = ref(1)
const pageSize = ref(6)
const total = ref(0)
const companyDialogVisible = ref(false)
const companyLoading = ref(false)
const companyError = ref('')
const selectedCompanyAdmin = ref(null)
const selectedCompanyInfo = ref(null)

async function fetchList() {
  loading.value = true
  error.value = ''
  try {
    const data = await adminListUsersPage(page.value, pageSize.value)
    list.value = Array.isArray(data?.list) ? data.list : []
    total.value = Number(data?.total) || 0
  } catch (e) {
    error.value = e.message || '加载用户列表失败'
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function startEdit(user) {
  editingId.value = user.id
  editForm.value = {
    phone: user.phone || '',
    email: user.email || '',
    username: user.username || ''
  }
}

function cancelEdit() {
  editingId.value = null
}

async function saveEdit() {
  if (!editingId.value) return
  try {
    await adminUpdateUser(editingId.value, {
      phone: editForm.value.phone,
      email: editForm.value.email,
      username: editForm.value.username
    })
    cancelEdit()
    await fetchList()
  } catch (e) {
    error.value = e.message || '保存失败'
  }
}

async function doDelete(user) {
  const name = user.phone || user.email || user.username || '该用户'
  if (!canDeleteUser(user)) {
    error.value = '系统管理员账号不能删除'
    return
  }
  if (user.id === userId.value) {
    error.value = '不能删除当前登录账号'
    return
  }
  if (!confirm(`确定要删除用户「${name}」吗？`)) return
  try {
    await adminDeleteUser(user.id)
    await fetchList()
  } catch (e) {
    error.value = e.message || '删除失败'
  }
}

async function showCompanyInfo(user) {
  if (!isEnterpriseAdmin(user)) return
  selectedCompanyAdmin.value = user
  selectedCompanyInfo.value = null
  companyError.value = ''
  companyDialogVisible.value = true
  companyLoading.value = true
  try {
    const data = await getCompanyInfo(user.id)
    selectedCompanyInfo.value = data && typeof data === 'object' ? data : null
    if (!selectedCompanyInfo.value) companyError.value = '该企业管理员暂未填写企业信息'
  } catch (e) {
    companyError.value = e.message || '加载企业信息失败'
  } finally {
    companyLoading.value = false
  }
}

function closeCompanyDialog() {
  companyDialogVisible.value = false
  selectedCompanyAdmin.value = null
  selectedCompanyInfo.value = null
  companyError.value = ''
}

function onPageChange(p) {
  page.value = p
  fetchList()
}

function onSizeChange(s) {
  pageSize.value = s
  page.value = 1
  fetchList()
}

function formatTime(t) {
  if (!t) return '--'
  const d = new Date(t)
  return isNaN(d.getTime()) ? t : d.toLocaleString('zh-CN')
}

onMounted(() => {
  if (isSystemAdmin.value) fetchList()
})
</script>

<template>
  <div v-if="isSystemAdmin" class="admin-page">
    <div class="admin-page-header">
      <h1 class="admin-page-title">人员管理</h1>
      <p class="admin-page-subtitle">管理系统内用户与管理员账号</p>
    </div>

    <div v-if="error" class="admin-error">{{ error }}</div>

    <div class="admin-card">
      <div v-if="loading" class="admin-loading">加载中…</div>
      <div v-else class="admin-table-wrap">
        <table class="admin-table">
          <thead>
            <tr>
              <th>手机号（账号）</th>
              <th>邮箱</th>
              <th>昵称</th>
              <th>角色</th>
              <th>注册时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="user in list" :key="user.id" class="admin-table-row">
              <td>
                <template v-if="editingId === user.id">
                  <input v-model="editForm.phone" class="admin-inline-input" type="tel" placeholder="手机号" />
                </template>
                <span v-else>{{ user.phone || '--' }}</span>
              </td>
              <td>
                <template v-if="editingId === user.id">
                  <input v-model="editForm.email" class="admin-inline-input" type="email" />
                </template>
                <span v-else>{{ user.email || '--' }}</span>
              </td>
              <td>
                <template v-if="editingId === user.id">
                  <input v-model="editForm.username" class="admin-inline-input" placeholder="昵称" />
                </template>
                <button
                  v-else-if="isEnterpriseAdmin(user)"
                  type="button"
                  class="admin-link-btn"
                  @click="showCompanyInfo(user)"
                >
                  {{ displayName(user) }}
                </button>
                <span v-else>{{ user.username || '--' }}</span>
              </td>
              <td>
                <span class="admin-tag" :class="roleTagClass(user.role)">
                  {{ roleLabel(user.role) }}
                </span>
              </td>
              <td>{{ formatTime(user.createTime) }}</td>
              <td>
                <template v-if="editingId === user.id">
                  <button type="button" class="admin-btn admin-btn--primary" @click="saveEdit">保存</button>
                  <button type="button" class="admin-btn" @click="cancelEdit">取消</button>
                </template>
                <template v-else>
                  <button type="button" class="admin-btn" @click="startEdit(user)">编辑</button>
                  <button
                    v-if="canDeleteUser(user)"
                    type="button"
                    class="admin-btn admin-btn--danger"
                    @click="doDelete(user)"
                  >
                    删除
                  </button>
                </template>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!list.length && !loading" class="admin-empty">暂无用户</div>
        <div v-if="total > 0" class="admin-pagination-wrap">
          <el-pagination
            v-model:current-page="page"
            v-model:page-size="pageSize"
            :page-sizes="[6, 12, 24]"
            :total="total"
            layout="total, sizes, prev, pager, next"
            @current-change="onPageChange"
            @size-change="onSizeChange"
          />
        </div>
      </div>
    </div>

    <div v-if="companyDialogVisible" class="admin-modal-mask" @click.self="closeCompanyDialog">
      <div class="admin-modal">
        <div class="admin-modal-head">
          <div>
            <h3 class="admin-modal-title">企业信息</h3>
            <p class="admin-modal-subtitle">{{ displayName(selectedCompanyAdmin) }}</p>
          </div>
          <button type="button" class="admin-modal-close" @click="closeCompanyDialog">×</button>
        </div>
        <div v-if="companyLoading" class="admin-loading">加载中…</div>
        <div v-else-if="companyError" class="admin-empty">{{ companyError }}</div>
        <div v-else-if="selectedCompanyInfo" class="company-detail">
          <div class="company-detail-row">
            <span>企业名称</span>
            <strong>{{ selectedCompanyInfo.companyName || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>统一社会信用代码</span>
            <strong>{{ selectedCompanyInfo.companyCode || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>所属行业</span>
            <strong>{{ selectedCompanyInfo.industry || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>企业规模</span>
            <strong>{{ selectedCompanyInfo.companySize || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>所在城市</span>
            <strong>{{ selectedCompanyInfo.city || '--' }}</strong>
          </div>
          <div class="company-detail-row company-detail-row--full">
            <span>详细地址</span>
            <strong>{{ selectedCompanyInfo.address || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>官网</span>
            <strong>{{ selectedCompanyInfo.website || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>HR 联系人</span>
            <strong>{{ selectedCompanyInfo.hrName || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>HR 手机</span>
            <strong>{{ selectedCompanyInfo.hrPhone || '--' }}</strong>
          </div>
          <div class="company-detail-row">
            <span>HR 邮箱</span>
            <strong>{{ selectedCompanyInfo.hrEmail || '--' }}</strong>
          </div>
          <div class="company-detail-desc">
            <span>企业介绍</span>
            <p>{{ selectedCompanyInfo.companyDesc || '暂无企业介绍' }}</p>
          </div>
        </div>
      </div>
    </div>
  </div>

  <div v-else class="admin-page">
    <div class="admin-page-header">
      <h1 class="admin-page-title">无权限访问</h1>
      <p class="admin-page-subtitle">当前账号没有人员管理权限</p>
    </div>
  </div>
</template>

<style scoped>
.admin-table-wrap { overflow-x: auto; }
.admin-table { width: 100%; border-collapse: collapse; font-size: 14px; }
.admin-table th {
  padding: 12px 16px; text-align: left; font-weight: 600; color: #64748b;
  background: #f8fafc; border-bottom: 1px solid #e2e8f0;
}
.admin-table td {
  padding: 12px 16px; color: #334155; border-bottom: 1px solid #f1f5f9;
}
.admin-table-row:last-child td { border-bottom: none; }
.admin-inline-input {
  padding: 6px 10px; border: 1px solid #e2e8f0; border-radius: 8px; font-size: 14px; width: 140px;
}
.admin-tag {
  display: inline-block; padding: 2px 8px; border-radius: 6px; font-size: 12px;
}
.admin-tag--system { background: #ddd6fe; color: #5b21b6; }
.admin-tag--enterprise { background: #dcfce7; color: #166534; }
.admin-tag--user { background: #e0e7ff; color: #3730a3; }
.admin-btn {
  padding: 6px 12px; margin-right: 8px; border-radius: 8px; border: 1px solid #e2e8f0;
  background: #fff; font-size: 13px; cursor: pointer;
}
.admin-btn--primary { background: #6366f1; color: #fff; border-color: #6366f1; }
.admin-btn--danger { color: #dc2626; border-color: #fecaca; }
.admin-btn--danger:hover { background: #fef2f2; }
.admin-empty { padding: 40px; text-align: center; color: #94a3b8; }
.admin-pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
.admin-link-btn {
  padding: 0;
  border: none;
  background: transparent;
  color: #2563eb;
  font: inherit;
  cursor: pointer;
}
.admin-link-btn:hover { text-decoration: underline; }
.admin-modal-mask {
  position: fixed;
  inset: 0;
  z-index: 1000;
  background: rgba(15, 23, 42, 0.42);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}
.admin-modal {
  width: min(760px, 100%);
  max-height: 86vh;
  overflow: auto;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 24px 80px rgba(15, 23, 42, 0.24);
  padding: 24px;
}
.admin-modal-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}
.admin-modal-title {
  margin: 0;
  font-size: 20px;
  color: #1e293b;
}
.admin-modal-subtitle {
  margin: 6px 0 0;
  font-size: 13px;
  color: #64748b;
}
.admin-modal-close {
  width: 32px;
  height: 32px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #fff;
  color: #64748b;
  font-size: 22px;
  line-height: 1;
  cursor: pointer;
}
.company-detail {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.company-detail-row,
.company-detail-desc {
  padding: 12px 14px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #f8fafc;
}
.company-detail-row span,
.company-detail-desc span {
  display: block;
  margin-bottom: 6px;
  font-size: 12px;
  color: #64748b;
}
.company-detail-row strong {
  display: block;
  color: #1e293b;
  font-size: 14px;
  font-weight: 600;
  word-break: break-word;
}
.company-detail-row--full,
.company-detail-desc { grid-column: 1 / -1; }
.company-detail-desc p {
  margin: 0;
  color: #334155;
  line-height: 1.65;
  white-space: pre-wrap;
}
@media (max-width: 720px) {
  .company-detail { grid-template-columns: 1fr; }
}
</style>
