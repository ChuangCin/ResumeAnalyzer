<script setup>
import { computed } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  resumeName: { type: String, default: '' },
  jobName: { type: String, default: '' }
})
const emit = defineEmits(['confirm', 'cancel'])
const title = computed(() => `确认投递到「${props.jobName || '岗位'}」`)
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="apply-mask" @click.self="emit('cancel')">
      <div class="apply-box">
        <h3 class="apply-title">{{ title }}</h3>
        <p class="apply-desc">简历：{{ resumeName || '未命名简历' }}</p>
        <p class="apply-desc">投递后将发送给企业管理员，请确认是否继续。</p>
        <div class="apply-actions">
          <button class="apply-btn apply-btn--ghost" type="button" @click="emit('cancel')">取消</button>
          <button class="apply-btn apply-btn--primary" type="button" @click="emit('confirm')">确定投递</button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.apply-mask { position: fixed; inset: 0; background: rgba(15, 23, 42, 0.45); display:flex; align-items:center; justify-content:center; z-index: 10000; padding: 20px; }
.apply-box { background:#fff; border-radius:18px; padding:22px; width:100%; max-width:420px; box-shadow:0 25px 50px -12px rgba(0,0,0,0.24); }
.apply-title { margin:0 0 8px; font-size:18px; color:#1e293b; }
.apply-desc { margin:0 0 6px; color:#64748b; font-size:14px; }
.apply-actions { display:flex; justify-content:flex-end; gap:10px; margin-top:18px; }
.apply-btn { padding:8px 14px; border-radius:10px; border:none; cursor:pointer; font-size:14px; }
.apply-btn--ghost { background:#f1f5f9; color:#475569; }
.apply-btn--primary { background:linear-gradient(135deg,#4f46e5,#6366f1); color:#fff; }
</style>
