<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { getUserInfo, updateUserProfile, uploadAvatar, avatarUrl, avatarStorageKey, deleteAccount } from '../api/api'
import {
  ArrowLeft,
  ArrowRight,
  ChatDotSquare,
  Collection,
  Document,
  MagicStick,
  UploadFilled,
  UserFilled
} from '@element-plus/icons-vue'

const router = useRouter()
const route = useRoute()
const userId = computed(() => localStorage.getItem('userId'))
const headerAvatar = inject('headerAvatar', ref(''))

const phone = ref('')
const email = ref('')
const username = ref('')
const avatar = ref('')
const password = ref('')
const passwordConfirm = ref('')
const loading = ref(false)
const avatarLoading = ref(false)
const deleteAccountLoading = ref(false)
const loadError = ref('')
const saveSuccess = ref('')
const saveError = ref('')

const profileAvatarUrl = computed(() => avatarUrl(avatar.value))

async function fetchUser() {
  const id = userId.value
  if (!id) {
    router.push('/login')
    return
  }
  loadError.value = ''
  try {
    const data = await getUserInfo(id)
    phone.value = data.phone || ''
    email.value = data.email || ''
    username.value = data.username || ''
    avatar.value = data.avatar || ''
    if (id && data.avatar) localStorage.setItem(avatarStorageKey(id), data.avatar)
  } catch (e) {
    const localPhone = localStorage.getItem('phone')
    const localEmail = localStorage.getItem('email')
    if (localPhone) phone.value = localPhone
    if (localEmail) email.value = localEmail
    loadError.value = '未能从服务器加载信息，您仍可修改并保存。'
  }
}

async function handleSave() {
  saveError.value = ''
  saveSuccess.value = ''
  if (!phone.value?.trim()) {
    saveError.value = '请输入手机号（账号）'
    return
  }
  if (!email.value?.trim()) {
    saveError.value = '请输入邮箱'
    return
  }
  if (password.value && password.value !== passwordConfirm.value) {
    saveError.value = '两次输入的密码不一致'
    return
  }
  loading.value = true
  try {
    const payload = {
      phone: phone.value.trim(),
      email: email.value.trim(),
      username: username.value?.trim() || ''
    }
    if (password.value?.trim()) payload.password = password.value.trim()
    await updateUserProfile(userId.value, payload)
    localStorage.setItem('phone', payload.phone)
    localStorage.setItem('email', payload.email)
    if (payload.username) localStorage.setItem('username', payload.username)
    saveSuccess.value = '保存成功'
    password.value = ''
    passwordConfirm.value = ''
  } catch (e) {
    saveError.value = e.message || '保存失败'
  } finally {
    loading.value = false
  }
}

function avatarLetter() {
  const p = phone.value?.trim()
  const u = username.value?.trim()
  const e = email.value?.trim()
  if (u) return u.charAt(0).toUpperCase()
  if (p) return p.slice(-1)
  if (e) return e.charAt(0).toUpperCase()
  return '我'
}

async function onAvatarFileChange(e) {
  const file = e.target?.files?.[0]
  if (!file) return
  const id = userId.value
  if (!id) return
  if (!file.type.startsWith('image/')) {
    saveError.value = '请选择图片文件（JPG、PNG、GIF、WEBP）'
    return
  }
  avatarLoading.value = true
  saveError.value = ''
  try {
    const data = await uploadAvatar(id, file)
    if (data.avatar && id) {
      avatar.value = data.avatar
      localStorage.setItem(avatarStorageKey(id), data.avatar)
      if (headerAvatar) headerAvatar.value = data.avatar
    }
    saveSuccess.value = '头像已更新'
  } catch (err) {
    saveError.value = err.message || '头像上传失败'
  } finally {
    avatarLoading.value = false
    e.target.value = ''
  }
}

function clearLoginState() {
  const id = userId.value
  if (id) localStorage.removeItem(avatarStorageKey(id) || '')
  localStorage.removeItem('token')
  localStorage.removeItem('userId')
  localStorage.removeItem('username')
  localStorage.removeItem('phone')
  localStorage.removeItem('email')
  localStorage.removeItem('role')
}

async function handleDeleteAccount() {
  const id = userId.value
  if (!id) return
  try {
    await ElMessageBox.confirm(
      '注销后账号、简历、分析结果、岗位咨询、知识库文档和消息记录都会被删除，且无法恢复。确定继续吗？',
      '注销账号',
      {
        confirmButtonText: '确认注销',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
  } catch (_) {
    return
  }
  deleteAccountLoading.value = true
  saveError.value = ''
  try {
    await deleteAccount(id)
    clearLoginState()
    router.replace('/login')
  } catch (e) {
    saveError.value = e.message || '注销失败'
  } finally {
    deleteAccountLoading.value = false
  }
}

onMounted(() => {
  fetchUser()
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

        <button class="upload-menu-item" :class="{ 'upload-menu-item--active': route.path === '/upload' }" type="button" @click="router.push('/upload')">
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle"><el-icon class="upload-menu-icon upload-menu-icon--upload"><UploadFilled /></el-icon></div>
            <div class="upload-menu-text"><div class="upload-menu-title">上传简历</div><div class="upload-menu-sub">AI 分析简历</div></div>
          </div>
          <el-icon v-if="route.path === '/upload'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>

        <button class="upload-menu-item" :class="{ 'upload-menu-item--active': route.path === '/resume-library' }" type="button" @click="router.push('/resume-library')">
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle"><el-icon class="upload-menu-icon"><Document /></el-icon></div>
            <div class="upload-menu-text"><div class="upload-menu-title">简历库</div><div class="upload-menu-sub">管理所有简历</div></div>
          </div>
          <el-icon v-if="route.path === '/resume-library'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>

        <button class="upload-menu-item" :class="{ 'upload-menu-item--active': route.path === '/smart-match' }" type="button" @click="router.push('/smart-match')">
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle"><el-icon class="upload-menu-icon"><UserFilled /></el-icon></div>
            <div class="upload-menu-text"><div class="upload-menu-title">智能匹配</div><div class="upload-menu-sub">多维度匹配简历评分</div></div>
          </div>
          <el-icon v-if="route.path === '/smart-match'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>

        <div class="upload-menu-section-title upload-menu-section-title--spaced">知识库</div>

        <button class="upload-menu-item" :class="{ 'upload-menu-item--active': route.path === '/knowledge' }" type="button" @click="router.push('/knowledge')">
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle"><el-icon class="upload-menu-icon"><Collection /></el-icon></div>
            <div class="upload-menu-text"><div class="upload-menu-title">知识库管理</div><div class="upload-menu-sub">管理知识文档</div></div>
          </div>
          <el-icon v-if="route.path === '/knowledge'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>

        <button class="upload-menu-item" :class="{ 'upload-menu-item--active': route.path === '/qa-assistant' }" type="button" @click="router.push('/qa-assistant')">
          <div class="upload-menu-left">
            <div class="upload-menu-icon-circle"><el-icon class="upload-menu-icon"><ChatDotSquare /></el-icon></div>
            <div class="upload-menu-text"><div class="upload-menu-title">问答助手</div><div class="upload-menu-sub">基于知识库问答</div></div>
          </div>
          <el-icon v-if="route.path === '/qa-assistant'" class="upload-menu-arrow"><ArrowRight /></el-icon>
        </button>

      </nav>
    </aside>

    <main class="upload-main">
      <div class="profile-page">
        <div class="profile-shell">
          <header class="profile-toolbar">
            <button type="button" class="profile-back-btn" @click="router.back()">
              <el-icon><ArrowLeft /></el-icon>
              返回
            </button>
            <div class="profile-head-text">
              <h1 class="profile-title">个人中心</h1>
              <p class="profile-sub">管理您的个人信息</p>
            </div>
          </header>

          <div class="profile-card page-card">
            <div v-if="loadError" class="profile-banner profile-banner--warn">{{ loadError }}</div>

            <div class="profile-avatar-row">
              <label class="profile-avatar-wrap" :aria-busy="avatarLoading">
                <input
                  type="file"
                  accept="image/jpeg,image/png,image/gif,image/webp"
                  class="profile-avatar-input"
                  @change="onAvatarFileChange"
                />
                <div v-if="profileAvatarUrl" class="profile-avatar profile-avatar--img">
                  <img :src="profileAvatarUrl" alt="头像" />
                </div>
                <div v-else class="profile-avatar">
                  {{ avatarLetter() }}
                </div>
                <span class="profile-avatar-upload-hint">{{ avatarLoading ? '上传中…' : '点击上传头像' }}</span>
              </label>
              <div class="profile-avatar-meta">
                <div class="profile-avatar-meta-title">头像预览</div>
                <div class="profile-avatar-meta-sub">支持 JPG、PNG、GIF、WEBP，上传后会同步到页面右上角头像</div>
              </div>
            </div>

            <div class="form-grid profile-form-grid">
              <div class="form-row">
                <label class="form-label">手机号（账号）</label>
                <input v-model="phone" class="form-input" type="tel" placeholder="用于登录" />
              </div>
              <div class="form-row">
                <label class="form-label">邮箱</label>
                <input v-model="email" class="form-input" type="email" placeholder="也可用于登录" />
              </div>
              <div class="form-row form-row--full">
                <label class="form-label">昵称（选填）</label>
                <input v-model="username" class="form-input" type="text" placeholder="设置昵称" />
              </div>
              <div class="form-row">
                <label class="form-label">新密码</label>
                <input
                  v-model="password"
                  class="form-input"
                  type="password"
                  placeholder="留空不修改"
                />
              </div>
              <div class="form-row">
                <label class="form-label">确认新密码</label>
                <input
                  v-model="passwordConfirm"
                  class="form-input"
                  type="password"
                  placeholder="再次输入"
                />
              </div>
            </div>

            <p v-if="saveError" class="profile-inline-msg profile-inline-msg--err">{{ saveError }}</p>
            <p v-if="saveSuccess" class="profile-inline-msg profile-inline-msg--ok">{{ saveSuccess }}</p>

            <div class="profile-actions">
              <button class="primary-btn profile-save-btn" :disabled="loading" @click="handleSave">
                {{ loading ? '保存中…' : '保存修改' }}
              </button>
            </div>
          </div>

          <section class="profile-danger-card">
            <div>
              <h2 class="profile-danger-title">注销账号</h2>
              <p class="profile-danger-desc">注销后将删除账号及其全部业务数据，包括简历、分析结果、知识库、消息和咨询记录。</p>
            </div>
            <button
              class="profile-danger-btn"
              type="button"
              :disabled="deleteAccountLoading"
              @click="handleDeleteAccount"
            >
              {{ deleteAccountLoading ? '注销中…' : '注销账号' }}
            </button>
          </section>
        </div>
      </div>
    </main>
  </div>
</template>

<style scoped>
.profile-page {
  width: 100%;
  max-width: 960px;
  margin: 0 auto;
  padding: 0 4px 32px;
  box-sizing: border-box;
}
.profile-shell { width: 100%; display: flex; flex-direction: column; align-items: stretch; gap: 16px; }
.profile-toolbar { display: flex; align-items: center; gap: 12px; }
.profile-head-text { min-width: 0; }
.profile-title { font-size: 22px; font-weight: 700; color: #1e293b; margin: 0; line-height: 1.25; }
.profile-sub { font-size: 13px; color: #64748b; margin: 4px 0 0; }
.profile-card.page-card {
  padding: 22px;
  border-radius: 16px;
  border: 1px solid #e2e8f0;
  background: #fff;
  box-shadow: 0 12px 28px rgba(15, 23, 42, 0.08);
}
.profile-banner { font-size: 12px; line-height: 1.4; padding: 8px 10px; border-radius: 10px; margin-bottom: 14px; }
.profile-banner--warn { color: #b45309; background: #fffbeb; border: 1px solid #fde68a; }
.profile-form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px 16px; margin-top: 4px; align-content: start; }
.form-row--full { grid-column: 1 / -1; }
.profile-card :deep(.form-label) { font-size: 12px; color: #4b5563; }
.profile-card :deep(.form-input) { padding: 9px 12px; font-size: 14px; border-radius: 10px; }
.profile-avatar-row {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 18px;
  padding: 16px;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  background: #f8fafc;
}
.profile-avatar-wrap { display: inline-flex; flex-direction: column; align-items: center; gap: 6px; cursor: pointer; position: relative; flex-shrink: 0; }
.profile-avatar-input { position: absolute; width: 1px; height: 1px; opacity: 0; overflow: hidden; }
.profile-avatar {
  width: 64px;
  height: 64px;
  border-radius: 18px;
  background: linear-gradient(135deg, #6366f1, #4f46e5);
  color: #fff;
  font-size: 24px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  box-shadow: 0 8px 18px rgba(79, 70, 229, 0.16);
}
.profile-avatar--img img { width: 100%; height: 100%; object-fit: cover; }
.profile-avatar-upload-hint { font-size: 11px; color: #6366f1; }
.profile-avatar-meta { min-width: 0; }
.profile-avatar-meta-title { font-size: 14px; font-weight: 700; color: #1e293b; }
.profile-avatar-meta-sub { margin-top: 4px; font-size: 12px; line-height: 1.5; color: #64748b; }
.profile-inline-msg { font-size: 12px; margin: 10px 0 0; }
.profile-inline-msg--err { color: #dc2626; }
.profile-inline-msg--ok { color: #059669; }
.profile-actions { margin-top: 16px; display: flex; justify-content: flex-end; }
.profile-save-btn { padding: 9px 20px; font-size: 14px; }
.profile-danger-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 20px;
  border: 1px solid #fecaca;
  border-radius: 16px;
  background: #fff7f7;
}
.profile-danger-title { margin: 0; font-size: 16px; color: #991b1b; }
.profile-danger-desc { margin: 6px 0 0; font-size: 13px; line-height: 1.5; color: #7f1d1d; }
.profile-danger-btn {
  border: none;
  border-radius: 10px;
  padding: 9px 16px;
  background: #dc2626;
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
  flex-shrink: 0;
}
.profile-danger-btn:hover:not(:disabled) { background: #b91c1c; }
.profile-danger-btn:disabled { opacity: 0.6; cursor: not-allowed; }
.profile-back-btn { display: inline-flex; align-items: center; gap: 4px; padding: 6px 10px; font-size: 13px; color: #64748b; background: #f1f5f9; border: none; border-radius: 10px; cursor: pointer; transition: background 0.2s, color 0.2s; flex-shrink: 0; }
.profile-back-btn:hover { color: #475569; background: #e2e8f0; }
@media (max-width: 640px) {
  .profile-page { padding-bottom: 20px; }
  .profile-form-grid { grid-template-columns: 1fr; }
  .form-row--full { grid-column: 1; }
  .profile-card.page-card { padding: 16px; }
  .profile-avatar-row { align-items: flex-start; padding: 14px; }
  .profile-danger-card { align-items: stretch; flex-direction: column; }
  .profile-danger-btn { width: 100%; }
}
</style>
