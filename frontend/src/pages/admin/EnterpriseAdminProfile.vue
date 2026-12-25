<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getCompanyInfo, saveCompanyInfo } from '../../api/api'

const router = useRouter()
const userId = computed(() => localStorage.getItem('userId'))

const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const saveError = ref('')
const saveSuccess = ref('')

const form = ref({
  companyName: '',
  companyLogo: '',
  companyCode: '',
  industry: '',
  companySize: '',
  city: '',
  address: '',
  website: '',
  companyDesc: '',
  hrName: '',
  hrPhone: '',
  hrEmail: ''
})

async function fetchCompanyInfo() {
  const id = userId.value
  if (!id) {
    router.push('/login')
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    const data = await getCompanyInfo(id)
    if (data) {
      form.value = {
        companyName: data.companyName || '',
        companyLogo: data.companyLogo || '',
        companyCode: data.companyCode || '',
        industry: data.industry || '',
        companySize: data.companySize || '',
        city: data.city || '',
        address: data.address || '',
        website: data.website || '',
        companyDesc: data.companyDesc || '',
        hrName: data.hrName || '',
        hrPhone: data.hrPhone || '',
        hrEmail: data.hrEmail || ''
      }
    }
  } catch (e) {
    loadError.value = e.message || '加载企业信息失败'
  } finally {
    loading.value = false
  }
}

async function handleSave() {
  if (!form.value.companyName?.trim()) {
    saveError.value = '企业名称不能为空'
    return
  }
  saveError.value = ''
  saveSuccess.value = ''
  saving.value = true
  try {
    await saveCompanyInfo(userId.value, form.value)
    saveSuccess.value = '企业信息已保存'
  } catch (e) {
    saveError.value = e.message || '保存失败'
  } finally {
    saving.value = false
  }
}

onMounted(fetchCompanyInfo)
</script>

<template>
  <div class="company-page">
    <div class="company-card admin-card">
      <div class="company-head">
        <div>
          <h1 class="company-title">企业信息</h1>
          <p class="company-subtitle">维护企业展示信息与联系人信息</p>
        </div>
      </div>

      <div v-if="loading" class="company-tip">加载中…</div>
      <div v-if="loadError" class="company-tip company-tip--error">{{ loadError }}</div>

      <div class="company-grid">
        <div class="field">
          <label>企业名称</label>
          <input v-model="form.companyName" type="text" placeholder="企业名称（必须有）" />
        </div>
        <div class="field">
          <label>企业logo</label>
          <input v-model="form.companyLogo" type="text" placeholder="logo 地址或文件名" />
        </div>
        <div class="field">
          <label>企业统一标识</label>
          <input v-model="form.companyCode" type="text" placeholder="社会信用代码 / 企业标识" />
        </div>
        <div class="field">
          <label>所属行业</label>
          <input v-model="form.industry" type="text" placeholder="所属行业" />
        </div>
        <div class="field">
          <label>公司规模</label>
          <input v-model="form.companySize" type="text" placeholder="如 50-100人" />
        </div>
        <div class="field">
          <label>所在城市</label>
          <input v-model="form.city" type="text" placeholder="所在城市" />
        </div>
        <div class="field field--full">
          <label>详细地址</label>
          <input v-model="form.address" type="text" placeholder="详细地址" />
        </div>
        <div class="field field--full">
          <label>官网</label>
          <input v-model="form.website" type="text" placeholder="官网地址" />
        </div>
        <div class="field field--full">
          <label>企业介绍</label>
          <textarea v-model="form.companyDesc" rows="4" placeholder="企业介绍"></textarea>
        </div>
        <div class="field">
          <label>联系人</label>
          <input v-model="form.hrName" type="text" placeholder="联系人" />
        </div>
        <div class="field">
          <label>联系电话</label>
          <input v-model="form.hrPhone" type="text" placeholder="联系电话" />
        </div>
        <div class="field field--full">
          <label>联系邮箱</label>
          <input v-model="form.hrEmail" type="email" placeholder="联系邮箱" />
        </div>
      </div>

      <p v-if="saveError" class="company-tip company-tip--error">{{ saveError }}</p>
      <p v-if="saveSuccess" class="company-tip company-tip--success">{{ saveSuccess }}</p>

      <div class="company-actions">
        <button class="primary-btn" :disabled="saving" @click="handleSave">
          {{ saving ? '保存中…' : '保存企业信息' }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.company-page { width: 100%; padding: 8px 0; }
.company-card { max-width: 920px; margin: 0 auto; }
.company-head { margin-bottom: 18px; }
.company-title { margin: 0; font-size: 22px; color: #1e293b; }
.company-subtitle { margin: 6px 0 0; color: #64748b; font-size: 14px; }
.company-tip { font-size: 13px; margin: 10px 0 0; }
.company-tip--error { color: #dc2626; }
.company-tip--success { color: #059669; }
.company-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-top: 18px; }
.field--full { grid-column: 1 / -1; }
.field label { display: block; margin-bottom: 6px; font-size: 13px; color: #475569; }
.field input, .field textarea { width: 100%; box-sizing: border-box; padding: 10px 12px; border: 1px solid #dbe2ea; border-radius: 12px; font-size: 14px; outline: none; }
.field input:focus, .field textarea:focus { border-color: #6366f1; }
.company-actions { margin-top: 18px; display: flex; justify-content: flex-end; }
@media (max-width: 720px) { .company-grid { grid-template-columns: 1fr; } }
</style>
