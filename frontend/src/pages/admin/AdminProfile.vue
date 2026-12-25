<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getUserInfo, updateUserProfile, uploadAvatar, avatarUrl, avatarStorageKey } from '../../api/api'
import { ArrowLeft } from '@element-plus/icons-vue'

const router = useRouter()
const userId = computed(() => localStorage.getItem('userId'))
const role = computed(() => localStorage.getItem('role') || 'user')
const roleLabel = computed(() => (role.value === 'system_admin' ? '系统管理员' : role.value === 'enterprise_admin' ? '企业管理员' : '普通用户'))
const headerAvatar = inject('headerAvatar', ref(''))

const phone = ref('')
const email = ref('')
const username = ref('')
const avatar = ref('')
const password = ref('')
const passwordConfirm = ref('')
const loading = ref(false)
const avatarLoading = ref(false)
const loadError = ref('')
const saveSuccess = ref('')
const saveError = ref('')
const avatarInputRef = ref(null)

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
  return '管'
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

onMounted(() => {
  fetchUser()
})
</script>

<template>
  <div class="admin-profile-root">
    <div class="admin-profile-shell">
      <header class="admin-profile-toolbar">
        <button type="button" class="admin-back-btn" @click="router.back()">
          <el-icon><ArrowLeft /></el-icon>
          返回
        </button>
        <div class="admin-profile-head-text">
          <h1 class="admin-profile-title">个人中心</h1>
          <p class="admin-profile-sub">{{ roleLabel }} | 管理您的个人信息</p>
        </div>
      </header>

      <div class="admin-card admin-profile-card">
        <div v-if="loadError" class="admin-profile-banner admin-profile-banner--warn">{{ loadError }}</div>

        <div class="admin-profile-avatar-row">
          <label class="admin-profile-avatar-wrap" :aria-busy="avatarLoading">
            <input
              ref="avatarInputRef"
              type="file"
              accept="image/jpeg,image/png,image/gif,image/webp"
              class="admin-profile-avatar-input"
              @change="onAvatarFileChange"
            />
            <div v-if="profileAvatarUrl" class="admin-profile-avatar admin-profile-avatar--img">
              <img :src="profileAvatarUrl" alt="头像" />
            </div>
            <div v-else class="admin-profile-avatar">
              {{ avatarLetter() }}
            </div>
            <span class="admin-profile-avatar-upload-hint">{{ avatarLoading ? '上传中…' : '点击上传头像' }}</span>
          </label>
          <p class="admin-profile-avatar-hint">支持 JPG、PNG、GIF、WEBP</p>
        </div>

        <div class="form-grid admin-profile-form-grid">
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

        <p v-if="saveError" class="admin-profile-inline admin-profile-inline--err">{{ saveError }}</p>
        <p v-if="saveSuccess" class="admin-profile-inline admin-profile-inline--ok">{{ saveSuccess }}</p>

        <div class="admin-profile-actions">
          <button class="primary-btn admin-profile-save-btn" :disabled="loading" @click="handleSave">
            {{ loading ? '保存中…' : '保存修改' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.admin-profile-root {
  flex: 1;
  min-height: 0;
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 4px 6px;
  box-sizing: border-box;
  overflow: hidden;
}

.admin-profile-shell {
  width: 100%;
  max-width: 640px;
  max-height: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
  overflow: hidden;
}

.admin-profile-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.admin-profile-head-text {
  min-width: 0;
}

.admin-profile-title {
  font-size: 17px;
  font-weight: 600;
  color: #1e293b;
  margin: 0;
  line-height: 1.25;
}

.admin-profile-sub {
  font-size: 12px;
  color: #64748b;
  margin: 2px 0 0;
}

.admin-profile-card {
  padding: 12px 14px 12px !important;
  border-radius: 18px;
  flex: 1 1 auto;
  min-height: 0;
  max-height: 100%;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  box-shadow: 0 12px 28px rgba(15, 23, 42, 0.08);
}

.admin-profile-banner {
  font-size: 12px;
  line-height: 1.35;
  padding: 6px 8px;
  border-radius: 8px;
  margin-bottom: 8px;
  flex-shrink: 0;
}

.admin-profile-banner--warn {
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fde68a;
}

.admin-profile-form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 12px;
  margin-top: 2px;
  flex: 1 1 auto;
  min-height: 0;
  align-content: start;
}

.form-row--full {
  grid-column: 1 / -1;
}

.admin-profile-card :deep(.form-label) {
  font-size: 11px;
  color: #4b5563;
}

.admin-profile-card :deep(.form-input) {
  padding: 6px 10px;
  font-size: 13px;
  border-radius: 10px;
}

.admin-profile-avatar-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
  flex-shrink: 0;
}

.admin-profile-avatar-wrap {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}

.admin-profile-avatar-input {
  position: absolute;
  width: 1px;
  height: 1px;
  opacity: 0;
  overflow: hidden;
}

.admin-profile-avatar {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: linear-gradient(135deg, #6366f1, #4f46e5);
  color: #fff;
  font-size: 22px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.admin-profile-avatar--img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.admin-profile-avatar-upload-hint {
  font-size: 11px;
  color: #6366f1;
}

.admin-profile-avatar-hint {
  font-size: 12px;
  color: #6b7280;
  margin: 0;
}

.admin-profile-inline {
  font-size: 12px;
  margin: 6px 0 0;
  flex-shrink: 0;
}

.admin-profile-inline--err {
  color: #dc2626;
}

.admin-profile-inline--ok {
  color: #059669;
}

.admin-profile-actions {
  margin-top: 8px;
  flex-shrink: 0;
}

.admin-profile-save-btn {
  padding: 8px 18px;
  font-size: 13px;
}

.admin-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 6px 10px;
  font-size: 13px;
  color: #64748b;
  background: #f1f5f9;
  border: none;
  border-radius: 10px;
  cursor: pointer;
  transition: background 0.2s, color 0.2s;
  flex-shrink: 0;
}

.admin-back-btn:hover {
  color: #475569;
  background: #e2e8f0;
}

@media (max-width: 560px) {
  .admin-profile-form-grid {
    grid-template-columns: 1fr;
  }

  .form-row--full {
    grid-column: 1;
  }
}

@media (max-height: 640px) {
  .admin-profile-card {
    overflow-y: auto;
  }
}
</style>
