<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { avatarUrl, avatarStorageKey, getKnowledgeDocList, getKnowledgeStats, getUnreadCount, qaStream } from '../api/api'
import { formatAiRichText, formatQaRichText } from '../utils/formatAiRichText'
import {
  ArrowRight,
  ChatDotSquare,
  CirclePlus,
  Collection,
  Delete,
  Document,
  MagicStick,
  Message,
  Search,
  SwitchButton,
  UploadFilled,
  User,
  UserFilled
} from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()
const userId = computed(() => localStorage.getItem('userId'))
const headerAvatarUrl = computed(() =>
  avatarUrl(userId.value ? localStorage.getItem(avatarStorageKey(userId.value)) : null)
)
const unreadCount = ref(0)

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

const input = ref('')
const sending = ref(false)
const error = ref('')
const chatListRef = ref(null)

// ---------- 会话（对话历史）----------
const STORAGE_KEY = computed(() => `qa_sessions_${userId.value || 'guest'}`)
const sessions = ref([])
const activeSessionId = ref('')

function nowTs() {
  return Date.now()
}

function newSession(title = '新会话') {
  return {
    id: `s_${nowTs()}_${Math.random().toString(16).slice(2)}`,
    title,
    updatedAt: nowTs(),
    messages: []
  }
}

function persistSessions() {
  try {
    localStorage.setItem(STORAGE_KEY.value, JSON.stringify(sessions.value))
  } catch (_) {}
}

function restoreSessions() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY.value)
    const parsed = raw ? JSON.parse(raw) : null
    sessions.value = Array.isArray(parsed) ? parsed : []
  } catch (_) {
    sessions.value = []
  }
  if (!sessions.value.length) {
    const s = newSession('默认会话')
    sessions.value = [s]
    activeSessionId.value = s.id
    persistSessions()
  } else if (!activeSessionId.value) {
    activeSessionId.value = sessions.value[0].id
  }
}

const activeSession = computed(() => sessions.value.find(s => s.id === activeSessionId.value) || null)
const activeMessages = computed(() => activeSession.value?.messages || [])

function scrollToBottom() {
  nextTick(() => {
    const el = chatListRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

function createSession() {
  const s = newSession('新会话')
  sessions.value.unshift(s)
  activeSessionId.value = s.id
  persistSessions()
  scrollToBottom()
}

function selectSession(id) {
  activeSessionId.value = id
  scrollToBottom()
}

function deleteSession(id) {
  const idx = sessions.value.findIndex(s => s.id === id)
  if (idx < 0) return
  sessions.value.splice(idx, 1)
  if (!sessions.value.length) {
    const s = newSession('默认会话')
    sessions.value = [s]
    activeSessionId.value = s.id
  } else if (activeSessionId.value === id) {
    activeSessionId.value = sessions.value[0].id
  }
  persistSessions()
}

watch(sessions, persistSessions, { deep: true })

// ---------- 知识库选择（右侧面板）----------
const kbDocs = ref([])
const kbStats = ref({ docCount: 0, chunkCount: 0 })
const kbSearch = ref('')
const kbSort = ref('time_desc') // time_desc | time_asc | name_asc
const selectedDocIds = ref(new Set())

const filteredDocs = computed(() => {
  const q = (kbSearch.value || '').trim().toLowerCase()
  let list = Array.isArray(kbDocs.value) ? [...kbDocs.value] : []
  if (q) list = list.filter(d => (d.fileName || '').toLowerCase().includes(q))
  if (kbSort.value === 'time_asc') {
    list.sort((a, b) => new Date(a.uploadTime || 0).getTime() - new Date(b.uploadTime || 0).getTime())
  } else if (kbSort.value === 'name_asc') {
    list.sort((a, b) => String(a.fileName || '').localeCompare(String(b.fileName || ''), 'zh-CN'))
  } else {
    list.sort((a, b) => new Date(b.uploadTime || 0).getTime() - new Date(a.uploadTime || 0).getTime())
  }
  return list
})

function toggleDoc(id) {
  const set = new Set(selectedDocIds.value)
  if (set.has(id)) set.delete(id)
  else set.add(id)
  selectedDocIds.value = set
}

async function fetchKbDocs() {
  const id = userId.value
  if (!id) return
  try {
    const [listRes, statsRes] = await Promise.all([getKnowledgeDocList(id), getKnowledgeStats(id)])
    kbDocs.value = Array.isArray(listRes) ? listRes : []
    kbStats.value = { docCount: statsRes?.docCount ?? 0, chunkCount: statsRes?.chunkCount ?? 0 }
  } catch (_) {
    kbDocs.value = []
    kbStats.value = { docCount: 0, chunkCount: 0 }
  }
}

function sendMessage() {
  const text = (input.value || '').trim()
  if (!text || sending.value) return
  const id = userId.value
  if (!id) {
    error.value = '请先登录'
    return
  }
  if (!activeSession.value) createSession()
  error.value = ''

  activeSession.value.messages.push({ role: 'user', content: text })
  activeSession.value.updatedAt = nowTs()
  if (!activeSession.value.title || activeSession.value.title === '新会话' || activeSession.value.title === '默认会话') {
    activeSession.value.title = text.length > 16 ? text.slice(0, 16) + '…' : text
  }
  input.value = ''

  const assistantMsg = { role: 'assistant', content: '' }
  activeSession.value.messages.push(assistantMsg)
  scrollToBottom()
  sending.value = true

  const docIds = Array.from(selectedDocIds.value)
  qaStream(id, text, docIds, {
    onChunk(chunk) {
      assistantMsg.content += chunk
      scrollToBottom()
    },
    onDone() {
      sending.value = false
      if (activeSession.value) activeSession.value.updatedAt = nowTs()
      scrollToBottom()
    },
    onError(err) {
      assistantMsg.content = assistantMsg.content || '抱歉，回答生成失败，请稍后重试。'
      if (err?.message) error.value = err.message
      sending.value = false
      scrollToBottom()
    }
  })
}

onMounted(async () => {
  restoreSessions()
  await fetchKbDocs()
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
</script>

<template>
  <div class="upload-layout qa-page">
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

    <div class="upload-main qa-main">
      <div class="upload-header qa-header">
        <div class="upload-title-block">
          <div class="upload-title">问答助手</div>
          <div class="upload-subtitle">选择知识库内容，向 AI 提问</div>
        </div>
        <div class="qa-header-right">
          <button type="button" class="qa-header-btn" @click="router.push('/knowledge')">
            <el-icon><UploadFilled /></el-icon>
            上传知识库
          </button>
          <el-dropdown trigger="hover" @command="handleCommand">
            <div class="qa-avatar" aria-haspopup="true">
              <img v-if="headerAvatarUrl" class="qa-avatar-img" :src="headerAvatarUrl" alt="头像" />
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
      </div>

      <div class="qa-board">
        <div class="qa-layout">
          <aside class="qa-panel qa-panel--left">
            <div class="qa-panel-head">
              <div class="qa-panel-title">对话历史</div>
              <button type="button" class="qa-icon-btn" title="新建会话" @click="createSession">
                <el-icon><CirclePlus /></el-icon>
              </button>
            </div>

            <div class="qa-session-list">
              <button
                v-for="s in sessions"
                :key="s.id"
                type="button"
                class="qa-session-item"
                :class="{ 'qa-session-item--active': s.id === activeSessionId }"
                @click="selectSession(s.id)"
              >
                <div class="qa-session-main">
                  <div class="qa-session-title">{{ s.title || '未命名会话' }}</div>
                  <div class="qa-session-meta">{{ new Date(s.updatedAt || 0).toLocaleString('zh-CN') }}</div>
                </div>
                <div class="qa-session-del" title="删除" @click.stop="deleteSession(s.id)">
                  <el-icon><Delete /></el-icon>
                </div>
              </button>
            </div>
          </aside>

          <main class="qa-panel qa-panel--center">
            <div v-if="error" class="qa-error">{{ error }}</div>

            <div class="qa-chat-wrap">
              <div ref="chatListRef" class="qa-chat-list">
                <div v-if="!activeMessages.length" class="qa-welcome">
                  <div class="qa-welcome-icon">
                    <el-icon :size="40"><ChatDotSquare /></el-icon>
                  </div>
                  <p class="qa-welcome-title">基于知识库的智能问答</p>
                  <p class="qa-welcome-desc">右侧勾选知识库文档后，在下方输入问题开始提问。</p>
                </div>

                <div
                  v-for="(msg, idx) in activeMessages"
                  :key="idx"
                  class="qa-msg"
                  :class="{ 'qa-msg--user': msg.role === 'user', 'qa-msg--assistant': msg.role === 'assistant' }"
                >
                  <div class="qa-msg-avatar">
                    <el-icon v-if="msg.role === 'user'" :size="20"><UserFilled /></el-icon>
                    <el-icon v-else :size="20"><ChatDotSquare /></el-icon>
                  </div>
                  <div class="qa-msg-body">
                    <div
                      class="qa-msg-content"
                      v-html="msg.role === 'assistant' ? formatQaRichText(msg.content) : formatAiRichText(msg.content, true)"
                    ></div>
                    <div v-if="msg.role === 'assistant' && sending && idx === activeMessages.length - 1 && !msg.content" class="qa-msg-typing">
                      <span></span><span></span><span></span>
                    </div>
                  </div>
                </div>
              </div>

              <div class="qa-input-wrap">
                <textarea
                  v-model="input"
                  class="qa-input"
                  placeholder="输入您的问题…"
                  rows="2"
                  :disabled="sending"
                  @keydown.enter.exact.prevent="sendMessage()"
                />
                <button type="button" class="qa-send-btn" :disabled="sending || !input.trim()" @click="sendMessage">
                  {{ sending ? '生成中…' : '发送' }}
                </button>
              </div>
            </div>
          </main>

          <aside class="qa-panel qa-panel--right">
            <div class="qa-panel-head">
              <div class="qa-panel-title">选择知识库</div>
              <button type="button" class="qa-icon-btn" title="刷新" @click="fetchKbDocs">↻</button>
            </div>

            <div class="qa-kb-search">
              <el-icon class="qa-kb-search-icon"><Search /></el-icon>
              <input v-model="kbSearch" class="qa-kb-search-input" placeholder="搜索…" />
              <button type="button" class="qa-kb-search-btn" @click="fetchKbDocs">搜索</button>
            </div>

            <select v-model="kbSort" class="qa-kb-sort">
              <option value="time_desc">时间排序</option>
              <option value="time_asc">时间正序</option>
              <option value="name_asc">名称排序</option>
            </select>

            <div class="qa-kb-stats">
              共 {{ kbStats.docCount }} 个文档，{{ kbStats.chunkCount }} 条知识片段
            </div>
            <div class="qa-kb-group">
              <div class="qa-kb-group-title">
                知识库文档
                <span class="qa-kb-group-count">{{ filteredDocs.length }}</span>
              </div>
              <div class="qa-kb-list">
                <label v-for="d in filteredDocs" :key="d.id" class="qa-kb-item">
                  <input type="checkbox" class="qa-kb-checkbox" :checked="selectedDocIds.has(d.id)" @change="toggleDoc(d.id)" />
                  <div class="qa-kb-item-main">
                    <div class="qa-kb-item-title">{{ d.fileName }}</div>
                    <div class="qa-kb-item-meta">
                      <span class="qa-kb-item-status">{{ d.status }}</span>
                    </div>
                  </div>
                </label>
              </div>
            </div>
          </aside>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.qa-main {
  overflow: hidden;
}

.qa-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.qa-header-right {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.qa-header-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid rgba(99, 102, 241, 0.35);
  background: rgba(99, 102, 241, 0.1);
  color: #1e293b;
  cursor: pointer;
  white-space: nowrap;
}

.qa-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, #6366f1, #4f46e5);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: transform 0.2s, box-shadow 0.2s;
  overflow: hidden;
  flex-shrink: 0;
}

.qa-avatar:hover {
  transform: scale(1.05);
  box-shadow: 0 4px 12px rgba(99, 102, 241, 0.4);
}

.qa-avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.qa-board {
  flex: 1;
  min-height: 0;
  overflow: hidden;
  background: #fff;
  border-radius: 20px;
  box-shadow: 0 4px 20px rgba(15, 23, 42, 0.08);
  border: 1px solid #eef2f7;
}

.qa-layout {
  height: 100%;
  min-height: 0;
  display: grid;
  grid-template-columns: clamp(188px, 14vw, 220px) minmax(0, 1fr) clamp(205px, 15vw, 240px);
  gap: 12px;
  padding: 12px;
  box-sizing: border-box;
}

@media (max-width: 1120px) {
  .qa-layout {
    grid-template-columns: 1fr;
  }
}

.qa-panel {
  border-radius: 16px;
  background: #fff;
  border: 1px solid #e5e7eb;
  overflow: hidden;
  min-height: 0;
}

.qa-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-bottom: 1px solid #eef2f7;
  color: #0f172a;
}

.qa-panel-title {
  font-weight: 800;
  font-size: 14px;
}

.qa-icon-btn {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  border: 1px solid #e5e7eb;
  background: #fff;
  color: #334155;
  cursor: pointer;
}

.qa-session-list {
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 7px;
  overflow: auto;
  max-height: 100%;
}

.qa-session-item {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 10px;
  border-radius: 12px;
  border: 1px solid #eef2f7;
  background: #fff;
  color: #0f172a;
  cursor: pointer;
}

.qa-session-item--active {
  border-color: rgba(99, 102, 241, 0.55);
  background: rgba(99, 102, 241, 0.08);
}

.qa-session-title {
  font-weight: 700;
  font-size: 12px;
  line-height: 1.35;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qa-session-meta {
  font-size: 10px;
  color: rgba(15, 23, 42, 0.55);
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qa-session-del {
  width: 26px;
  height: 26px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  border: 1px solid rgba(239, 68, 68, 0.25);
  background: rgba(239, 68, 68, 0.14);
}

.qa-chat-wrap {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}

.qa-chat-list {
  flex: 1;
  overflow: auto;
  padding: 18px 22px;
}

.qa-welcome {
  padding: 30px 12px;
  text-align: center;
  color: rgba(15, 23, 42, 0.8);
}

.qa-welcome-title {
  margin: 10px 0 4px;
  font-weight: 900;
  font-size: 16px;
}

.qa-welcome-desc {
  margin: 0;
  color: rgba(15, 23, 42, 0.6);
  font-size: 12px;
}

.qa-msg {
  display: flex;
  gap: 10px;
  margin-bottom: 12px;
}

.qa-msg--user {
  flex-direction: row-reverse;
}

.qa-msg-avatar {
  width: 34px;
  height: 34px;
  border-radius: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid #e5e7eb;
  background: #fff;
  color: #334155;
  flex: 0 0 auto;
}

.qa-msg-body {
  max-width: min(82%, 820px);
}

.qa-msg-content {
  padding: 12px 16px;
  border-radius: 16px;
  font-size: 14px;
  line-height: 1.65;
  word-break: break-word;
  background: #f1f5f9;
  color: #0f172a;
}

.qa-msg-content :deep(h3) {
  margin: 2px 0 14px;
  font-size: 24px;
  line-height: 1.25;
  font-weight: 900;
  color: #111827;
}

.qa-msg-content :deep(p) {
  margin: 0 0 12px;
  color: #43536a;
}

.qa-msg-content :deep(p:last-child) {
  margin-bottom: 0;
}

.qa-msg-content :deep(strong) {
  font-weight: 900;
  color: #111827;
}

.qa-msg-content :deep(ul) {
  margin: 8px 0 12px;
  padding-left: 20px;
}

.qa-msg-content :deep(li) {
  margin: 8px 0;
  padding-left: 2px;
  color: #43536a;
}

.qa-msg-content :deep(li::marker) {
  color: #6366f1;
  font-size: 0.85em;
}

.qa-msg-content :deep(code) {
  padding: 2px 6px;
  border-radius: 6px;
  background: rgba(99, 102, 241, 0.12);
  color: #4f46e5;
  font-weight: 800;
}

.qa-msg--user .qa-msg-content {
  background: linear-gradient(135deg, #6366f1, #4f46e5);
  color: #fff;
  white-space: pre-wrap;
}

.qa-msg--user .qa-msg-content :deep(p),
.qa-msg--user .qa-msg-content :deep(strong) {
  color: #fff;
}

.qa-msg-typing {
  display: flex;
  gap: 6px;
  padding: 12px 16px;
}

.qa-msg-typing span {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #94a3b8;
  animation: qa-blink 1.2s ease-in-out infinite both;
}

.qa-msg-typing span:nth-child(2) {
  animation-delay: 0.2s;
}
.qa-msg-typing span:nth-child(3) {
  animation-delay: 0.4s;
}

@keyframes qa-blink {
  0%,
  80%,
  100% {
    opacity: 0.4;
    transform: scale(0.9);
  }
  40% {
    opacity: 1;
    transform: scale(1);
  }
}

.qa-input-wrap {
  display: flex;
  gap: 10px;
  padding: 14px 18px;
  border-top: 1px solid #eef2f7;
}

.qa-input {
  flex: 1;
  resize: none;
  border-radius: 14px;
  padding: 10px 12px;
  border: 1px solid #e5e7eb;
  background: #fff;
  color: #0f172a;
  outline: none;
}

.qa-send-btn {
  width: 92px;
  border-radius: 14px;
  border: 1px solid rgba(99, 102, 241, 0.45);
  background: rgba(99, 102, 241, 0.12);
  color: #1e293b;
  cursor: pointer;
}

.qa-send-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.qa-error {
  margin: 12px 14px 0;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid rgba(239, 68, 68, 0.35);
  background: rgba(239, 68, 68, 0.12);
  color: #b91c1c;
}

.qa-kb-search {
  padding: 8px 10px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.qa-kb-search-icon {
  color: rgba(15, 23, 42, 0.6);
}

.qa-kb-search-input {
  flex: 1;
  min-width: 0;
  border-radius: 12px;
  padding: 8px 9px;
  border: 1px solid #e5e7eb;
  background: #fff;
  color: #0f172a;
  outline: none;
}

.qa-kb-search-btn {
  border-radius: 12px;
  padding: 8px 9px;
  border: 1px solid #e5e7eb;
  background: #fff;
  color: #334155;
  cursor: pointer;
}

.qa-kb-sort {
  width: calc(100% - 20px);
  margin: 0 10px 10px;
  border-radius: 12px;
  padding: 8px 10px;
  border: 1px solid #e5e7eb;
  background: #fff;
  color: #0f172a;
}

.qa-kb-group {
  padding: 0 10px 10px;
}

.qa-kb-stats {
  padding: 8px 10px;
  margin: 0 10px 8px;
  border-radius: 10px;
  background: #f1f5f9;
  color: #475569;
  font-size: 12px;
}

.qa-kb-group-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: rgba(15, 23, 42, 0.85);
  font-weight: 800;
  padding: 0 2px 8px;
}

.qa-kb-group-count {
  font-size: 12px;
  color: rgba(15, 23, 42, 0.55);
}

.qa-kb-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  overflow: auto;
  min-height: 0;
}

.qa-kb-item {
  display: flex;
  gap: 8px;
  padding: 9px 9px;
  border-radius: 12px;
  border: 1px solid #eef2f7;
  background: #fff;
  cursor: pointer;
}

.qa-kb-checkbox {
  margin-top: 3px;
}

.qa-kb-item-title {
  color: #0f172a;
  font-weight: 700;
  font-size: 12px;
  line-height: 1.35;
  word-break: break-word;
}

.qa-kb-item-meta {
  margin-top: 4px;
  font-size: 11px;
  color: rgba(15, 23, 42, 0.6);
}
</style>
