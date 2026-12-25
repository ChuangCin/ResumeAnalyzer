import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import './style.css'
import App from './App.vue'
import Register from './pages/Register.vue'
import Login from './pages/Login.vue'
import UploadResume from './pages/UploadResume.vue'
import AnalysisResult from './pages/AnalysisResult.vue'
import ResumeLibrary from './pages/ResumeLibrary.vue'
import ProfileCenter from './pages/ProfileCenter.vue'
import MyMessages from './pages/MyMessages.vue'
import SmartMatch from './pages/SmartMatch.vue'
import KnowledgeBase from './pages/KnowledgeBase.vue'
import QAAssistant from './pages/QAAssistant.vue'
import SystemAdminLayout from './pages/admin/SystemAdminLayout.vue'
import EnterpriseAdminLayout from './pages/admin/EnterpriseAdminLayout.vue'
import AdminUsers from './pages/admin/AdminUsers.vue'
import AdminJobs from './pages/admin/AdminJobs.vue'
import AdminAnalysis from './pages/admin/AdminAnalysis.vue'
import AdminStats from './pages/admin/AdminStats.vue'
import AdminMaintenance from './pages/admin/AdminMaintenance.vue'
import AdminProfile from './pages/admin/AdminProfile.vue'
import EnterpriseAdminProfile from './pages/admin/EnterpriseAdminProfile.vue'
import EnterpriseAdminPersonalProfile from './pages/admin/EnterpriseAdminPersonalProfile.vue'
import EnterpriseAdminMessages from './pages/admin/EnterpriseAdminMessages.vue'
import EnterpriseAdminReceivedResumes from './pages/admin/EnterpriseAdminReceivedResumes.vue'
import AdminAnalysisDetail from './pages/admin/AdminAnalysisDetail.vue'

const routes = [
  { path: '/', redirect: '/login' },
  { path: '/register', component: Register },
  { path: '/login', component: Login },
  { path: '/upload', component: UploadResume },
  { path: '/resume-library', component: ResumeLibrary },
  { path: '/profile', component: ProfileCenter },
  { path: '/messages', component: MyMessages },
  { path: '/smart-match', component: SmartMatch },
  { path: '/knowledge', component: KnowledgeBase },
  { path: '/qa-assistant', component: QAAssistant },
  {
    path: '/system-admin',
    component: SystemAdminLayout,
    redirect: '/system-admin/stats',
    children: [
      { path: 'profile', component: AdminProfile },
      { path: 'stats', component: AdminStats },
      { path: 'users', component: AdminUsers },
      { path: 'jobs', component: AdminJobs },
      { path: 'analysis', component: AdminAnalysis },
      { path: 'analysis/:id', component: AdminAnalysisDetail, props: true },
      { path: 'maintenance', component: AdminMaintenance }
    ]
  },
  {
    path: '/enterprise-admin',
    component: EnterpriseAdminLayout,
    redirect: '/enterprise-admin/profile',
    children: [
      { path: 'profile', component: EnterpriseAdminProfile },
      { path: 'personal', component: EnterpriseAdminPersonalProfile },
      { path: 'messages', component: EnterpriseAdminMessages },
      { path: 'received-resumes', component: EnterpriseAdminReceivedResumes },
      { path: 'jobs', component: AdminJobs },
      { path: 'analysis', component: AdminAnalysis },
      { path: 'analysis/:id', component: AdminAnalysisDetail, props: true },
      { path: 'stats', component: AdminStats }
    ]
  },
  { path: '/analysis/:id', component: AnalysisResult, props: true }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  if (to.path.startsWith('/system-admin') || to.path.startsWith('/enterprise-admin')) {
    const role = localStorage.getItem('role')
    const isSystemAdmin = role === 'system_admin'
    const isEnterpriseAdmin = role === 'enterprise_admin'
    if (to.path.startsWith('/system-admin') && !isSystemAdmin) {
      const userId = localStorage.getItem('userId')
      return userId ? '/upload' : '/login'
    }
    if (to.path.startsWith('/enterprise-admin') && !isEnterpriseAdmin) {
      const userId = localStorage.getItem('userId')
      return userId ? '/upload' : '/login'
    }
  }
})

const app = createApp(App)
app.use(router)
app.use(ElementPlus)
app.mount('#app')
