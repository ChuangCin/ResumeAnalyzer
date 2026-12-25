<script setup>
import { computed, onMounted, provide, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowRight,
  Document,
  MagicStick,
  Setting,
  User,
  UserFilled,
  DataAnalysis,
  List,
  SwitchButton
} from '@element-plus/icons-vue'
import { avatarUrl, avatarStorageKey } from '../../api/api'

const router = useRouter()
const userId = computed(() => localStorage.getItem('userId'))
const username = computed(() => localStorage.getItem('username') || '系统管理员')
const headerAvatar = ref('')
provide('headerAvatar', headerAvatar)
const headerAvatarUrl = computed(() => avatarUrl(headerAvatar.value))

const basePath = '/system-admin'
const navItems = [
  { path: `${basePath}/users`, label: '人员管理', sub: '管理用户与管理员', icon: UserFilled },
  { path: `${basePath}/jobs`, label: '岗位管理', sub: '管理岗位信息', icon: List },
  { path: `${basePath}/analysis`, label: '简历分析结果', sub: '查看分析结果', icon: Document },
  { path: `${basePath}/stats`, label: '系统统计', sub: '查看统计数据', icon: DataAnalysis },
  { path: `${basePath}/maintenance`, label: '系统维护', sub: '系统运维配置', icon: Setting }
]

function isActive(path) {
  return router.currentRoute.value.path === path
}

function handleCommand(cmd) {
  if (cmd === 'profile') router.push(`${basePath}/stats`)
  else if (cmd === 'logout') {
    const uid = localStorage.getItem('userId')
    if (uid) localStorage.removeItem(avatarStorageKey(uid) || '')
    localStorage.removeItem('token')
    localStorage.removeItem('userId')
    localStorage.removeItem('username')
    localStorage.removeItem('role')
    headerAvatar.value = ''
    router.push('/login')
  }
}

onMounted(() => {
  const key = avatarStorageKey(userId.value)
  headerAvatar.value = (key && localStorage.getItem(key)) || ''
})
</script>

<template>
  <div class="admin-layout">
    <aside class="admin-sidebar">
      <div class="admin-logo">
        <div class="admin-logo-icon">
          <el-icon :size="18"><MagicStick /></el-icon>
        </div>
        <div class="admin-logo-text">
          <div class="admin-logo-title">系统管理员</div>
          <div class="admin-logo-sub">系统管理员页面</div>
        </div>
      </div>

      <nav class="admin-menu">
        <div class="admin-menu-section-title">system_admin</div>
        <button
          v-for="item in navItems"
          :key="item.path"
          type="button"
          class="admin-menu-item"
          :class="{ 'admin-menu-item--active': isActive(item.path) }"
          @click="router.push(item.path)"
        >
          <div class="admin-menu-left">
            <div class="admin-menu-icon-circle">
              <el-icon class="admin-menu-icon"><component :is="item.icon" /></el-icon>
            </div>
            <div class="admin-menu-text">
              <div class="admin-menu-title">{{ item.label }}</div>
              <div class="admin-menu-sub">{{ item.sub }}</div>
            </div>
          </div>
          <el-icon v-if="isActive(item.path)" class="admin-menu-arrow"><ArrowRight /></el-icon>
        </button>
      </nav>
    </aside>

    <main class="admin-main">
      <header class="admin-main-header">
        <div class="admin-main-header-placeholder" />
        <div class="admin-main-header-user">
          <el-dropdown trigger="hover" @command="handleCommand">
            <div class="admin-avatar" aria-haspopup="true" :title="username">
              <img v-if="headerAvatarUrl" class="admin-avatar-img" :src="headerAvatarUrl" alt="头像" />
              <el-icon v-else :size="24"><UserFilled /></el-icon>
            </div>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">
                  <span class="avatar-menu-inner"><el-icon><User /></el-icon>系统概览</span>
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>
                  <span class="avatar-menu-inner"><el-icon><SwitchButton /></el-icon>退出</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>
      <div class="admin-main-body">
        <router-view />
      </div>
    </main>
  </div>
</template>

<style scoped>
.admin-layout {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 28px;
  width: 100%;
  max-width: 1280px;
  height: calc(100vh - 72px);
  max-height: calc(100vh - 72px);
  margin: 0 auto;
  padding: 16px 20px 20px;
  box-sizing: border-box;
  overflow: hidden;
  align-items: stretch;
}
.admin-sidebar {
  width: 240px;
  min-width: 240px;
  max-width: 240px;
  height: 100%;
  max-height: 100%;
  padding: 18px 14px;
  background: linear-gradient(180deg, #4f46e5, #6366f1);
  border-radius: 20px;
  color: #e5e7ff;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  box-shadow: 0 18px 40px rgba(79, 70, 229, 0.35);
  overflow-y: auto;
  box-sizing: border-box;
}
.admin-logo { display: flex; align-items: center; gap: 10px; margin-bottom: 20px; flex-shrink: 0; }
.admin-logo-icon {
  width: 32px; height: 32px; border-radius: 999px; background: radial-gradient(circle at 30% 20%, #f9fafb, #a5b4fc);
  color: #1f2933; display: flex; align-items: center; justify-content: center; box-shadow: 0 10px 24px rgba(15, 23, 42, 0.18);
}
.admin-logo-title { font-size: 15px; font-weight: 600; }
.admin-logo-sub { font-size: 11px; opacity: 0.85; }
.admin-menu { flex: 1; min-height: 0; display: flex; flex-direction: column; gap: 4px; }
.admin-menu-section-title { font-size: 11px; letter-spacing: 0.06em; color: rgba(226, 232, 255, 0.9); margin: 4px 4px 8px; }
.admin-menu-item {
  display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 10px 12px; border-radius: 16px;
  font-size: 13px; cursor: pointer; border: none; background: transparent; color: inherit; text-align: left; transition: background 0.2s;
  width: 100%; min-height: 48px; flex-shrink: 0; box-sizing: border-box;
}
.admin-menu-item:hover { background: rgba(248, 250, 252, 0.1); }
.admin-menu-item--active { background: rgba(248, 250, 252, 0.2); box-shadow: 0 10px 24px rgba(15, 23, 42, 0.22); }
.admin-menu-left { display: flex; align-items: center; gap: 8px; }
.admin-menu-icon-circle { width: 32px; height: 32px; border-radius: 999px; background: rgba(248, 250, 252, 0.18); display: flex; align-items: center; justify-content: center; }
.admin-menu-icon { font-size: 16px; }
.admin-menu-title { font-size: 13px; font-weight: 500; }
.admin-menu-sub { font-size: 11px; opacity: 0.85; }
.admin-menu-arrow { font-size: 18px; opacity: 0.8; }
.admin-main { min-width: 0; min-height: 0; display: flex; flex-direction: column; overflow: hidden; padding-right: 8px; }
.admin-main-header { display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 0 0 12px; flex-shrink: 0; }
.admin-main-header-placeholder { flex: 1; }
.admin-main-header-user { flex-shrink: 0; }
.admin-avatar { width: 40px; height: 40px; border-radius: 50%; background: linear-gradient(135deg, #6366f1, #4f46e5); color: #fff; display: flex; align-items: center; justify-content: center; cursor: pointer; transition: transform 0.2s, box-shadow 0.2s; }
.admin-avatar:hover { transform: scale(1.05); box-shadow: 0 4px 12px rgba(99, 102, 241, 0.4); }
.admin-avatar-img { width: 100%; height: 100%; border-radius: 50%; object-fit: cover; }
.admin-main-body { flex: 1; min-height: 0; min-width: 0; overflow-y: auto; padding-top: 0; }
@media (max-width: 900px) { .admin-layout { grid-template-columns: 1fr; gap: 0; padding: 16px; height: auto; max-height: none; } .admin-sidebar { display: none; } }
</style>
