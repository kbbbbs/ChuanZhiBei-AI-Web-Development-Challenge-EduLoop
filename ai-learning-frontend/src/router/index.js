import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/store/user'
import { ElMessage } from 'element-plus'
import { getSetupStatus } from '@/api/configuration'

export const layoutChildren = [
  // Login gateway shown at the site root
  {
    path: '',
    name: 'LoginLanding',
    component: () => import('../views/LoginLanding.vue'),
    meta: { title: '登录', noAuth: true, hideChrome: true }
  },

  // Public homepage
  {
    path: 'home',
    name: 'PublicHome',
    component: () => import('../views/PublicHome.vue'),
    meta: { title: '首页', icon: 'House', noAuth: true, publicHome: true }
  },

  // Internal Dashboard (Teacher/Admin default)
  {
    path: 'console',
    name: 'Home',
    component: () => import('../views/Home.vue'),
    meta: { title: '控制台', icon: 'House', requiresAuth: true }
  },

  // Teacher routes
  {
    path: 'course-libraries',
    name: 'CourseLibraries',
    component: () => import('../views/teacher/CourseLibraries.vue'),
    meta: { title: '课程知识库', icon: 'Collection', roles: ['teacher'], requiresAuth: true }
  },
  {
    path: 'lesson-preparation',
    name: 'LessonPreparation',
    component: () => import('../views/teacher/PreparationChooser.vue'),
    meta: { title: '智能备课', icon: 'MagicStick', roles: ['teacher'], requiresAuth: true }
  },
  {
    path: 'courses',
    name: 'CourseList',
    component: () => import('../views/teacher/CourseList.vue'),
    meta: { title: '课程管理', icon: 'Reading', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'courses/drafts',
    name: 'CourseDrafts',
    component: () => import('../views/teacher/CourseList.vue'),
    meta: { title: '草稿箱', hidden: true, roles: ['teacher'], requiresAuth: true }
  },
  {
    path: 'courses/create',
    name: 'CourseCreate',
    component: () => import('../views/teacher/CourseForm.vue'),
    meta: { title: '新建课程', hidden: true, roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'courses/:id',
    name: 'CourseDetail',
    component: () => import('../views/teacher/CourseDetail.vue'),
    meta: { title: '课程详情', hidden: true, roles: ['teacher', 'student'], requiresAuth: true }
  },
  {
    path: 'teaching-classes',
    name: 'TeachingClassList',
    component: () => import('../views/teacher/TeachingClassList.vue'),
    meta: { title: '教学班管理', icon: 'School', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'teaching-classes/:classId',
    name: 'TeachingClassDetail',
    component: () => import('../views/teacher/TeachingClassDetail.vue'),
    meta: { title: '教学班', hidden: true, roles: ['teacher'], requiresAuth: true }
  },
  {
    path: 'notices',
    name: 'NoticeList',
    component: () => import('../views/teacher/NoticeList.vue'),
    meta: { title: '通知管理', icon: 'Bell', roles: ['admin', 'teacher', 'student'], requiresAuth: true }
  },
  {
    path: 'questions',
    name: 'QuestionList',
    component: () => import('../views/teacher/QuestionList.vue'),
    meta: { title: '题库管理', icon: 'Edit', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'papers',
    name: 'PaperList',
    component: () => import('../views/teacher/PaperList.vue'),
    meta: { title: '试卷管理', icon: 'Document', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'assessment-create/:kind(homework|exam)/:draftId(\\d+)?',
    name: 'AssessmentCreate',
    component: () => import('../views/teacher/AssessmentCreate.vue'),
    meta: { title: '创建向导', hidden: true, roles: ['teacher'], requiresAuth: true }
  },
  {
    path: 'exams',
    name: 'ExamList',
    component: () => import('../views/teacher/ExamList.vue'),
    meta: { title: '考试管理', icon: 'Checked', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'homeworks',
    name: 'HomeworkList',
    component: () => import('../views/teacher/ExamList.vue'),
    meta: { title: '作业管理', icon: 'Tickets', roles: ['admin', 'teacher'], requiresAuth: true, assessmentType: 'HOMEWORK' }
  },
  {
    path: 'homework-papers',
    name: 'HomeworkPaperList',
    component: () => import('../views/teacher/PaperList.vue'),
    meta: { title: '作业题卷', icon: 'Document', roles: ['admin', 'teacher'], requiresAuth: true, assessmentType: 'HOMEWORK' }
  },
  {
    path: 'homework/:id/submissions',
    name: 'HomeworkSubmissions',
    component: () => import('../views/teacher/ExamGrading.vue'),
    meta: { title: '作业批改', hidden: true, roles: ['admin', 'teacher'], requiresAuth: true, assessmentType: 'HOMEWORK' }
  },
  {
    path: 'exams/:id/grading',
    name: 'ExamGrading',
    component: () => import('../views/teacher/ExamGrading.vue'),
    meta: { title: '考试批改', hidden: true, roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'exams/:id/results',
    name: 'ExamResults',
    component: () => import('../views/teacher/ExamResults.vue'),
    meta: { title: '考试详情', hidden: true, roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'grade-analysis',
    name: 'GradeAnalysis',
    component: () => import('../views/teacher/GradeAnalysis.vue'),
    meta: { title: '智能学情分析', icon: 'DataLine', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'grade-analysis/reports/:reportId/data',
    name: 'ReportDataDetail',
    component: () => import('../views/teacher/ReportDataDetail.vue'),
    meta: { title: '报告数据详情', hidden: true, roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'resource-gen',
    name: 'IntelligentResourceGen',
    component: () => import('../views/teacher/PreparationCourseEntry.vue'),
    meta: { title: '课程智能备课', hidden: true, icon: 'Lightning', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'teacher-knowledge-base',
    name: 'TeacherKnowledgeBase',
    component: () => import('../views/teacher/LegacyKnowledgeAssignment.vue'),
    meta: { title: '资料归属整理', hidden: true, icon: 'Collection', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'agent-chat',
    name: 'AgentChat',
    redirect: to => ({ path: '/knowledge-base', query: to.query }),
    meta: { title: 'Agent 助手', icon: 'Cpu', roles: ['admin', 'teacher', 'student'], requiresAuth: true, hidden: true, fullWidth: true }
  },
  {
    path: 'profile',
    name: 'ProfileSettings',
    component: () => import('../views/common/ProfileSettings.vue'),
    meta: { title: '个人设置', icon: 'Setting', roles: ['admin', 'teacher', 'student'], requiresAuth: true, hidden: true }
  },
  {
    path: 'operation-logs',
    name: 'OperationLogList',
    component: () => import('../views/common/OperationLogList.vue'),
    meta: { title: '操作日志', icon: 'Document', roles: ['admin', 'teacher'], requiresAuth: true }
  },

  // Student routes
  {
    path: 'my-classes',
    name: 'MyClassList',
    component: () => import('../views/student/MyClassList.vue'),
    meta: { title: '我的课程', icon: 'School', roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'learning-routes',
    name: 'LearningRoutes',
    component: () => import('../views/student/LearningRoutes.vue'),
    meta: { title: '课时进度', icon: 'MapLocation', roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'learning-map/:courseId',
    name: 'LearningMap',
    component: () => import('../views/student/LearningMap.vue'),
    meta: { title: '章节与课时', hidden: true, roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'course-learn/:courseId/attempts',
    name: 'StudentAttemptHistory',
    component: () => import('../views/student/StudentAttemptHistory.vue'),
    meta: { title: '我的作答历史', hidden: true, roles: ['student'], requiresAuth: true }
  },
  {
    path: 'course-learn/:courseId',
    name: 'CourseLearn',
    component: () => import('../views/student/CourseLearn.vue'),
    meta: { title: '课程学习', hidden: true, roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'my-homeworks',
    name: 'MyHomeworkList',
    component: () => import('../views/student/MyExamList.vue'),
    meta: { title: '我的作业', icon: 'Tickets', roles: ['admin', 'student'], requiresAuth: true, assessmentType: 'HOMEWORK' }
  },
  {
    path: 'my-exams',
    name: 'MyExamList',
    component: () => import('../views/student/MyExamList.vue'),
    meta: { title: '我的考试', icon: 'Checked', roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'exam-taking/:examId',
    name: 'ExamTaking',
    component: () => import('../views/student/ExamTaking.vue'),
    meta: { title: '考试答题', hidden: true, roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'exam-result/:submissionId',
    name: 'ExamResult',
    component: () => import('../views/student/ExamResult.vue'),
    meta: { title: '考试结果', hidden: true, roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'my-grades',
    name: 'MyGrades',
    component: () => import('../views/student/MyGrades.vue'),
    meta: { title: '我的成绩', icon: 'DataLine', roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'recommendation',
    name: 'IntelligentRecommendation',
    component: () => import('../views/student/IntelligentRecommendation.vue'),
    meta: { title: '智能推荐', icon: 'Aim', roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'paper-search',
    name: 'PaperSearch',
    component: () => import('../views/student/PaperSearch.vue'),
    meta: { title: '论文查询', icon: 'Search', roles: ['admin', 'teacher', 'student'], requiresAuth: true }
  },
  {
    path: 'knowledge-base',
    name: 'KnowledgeBase',
    component: () => import('../views/student/KnowledgeBase.vue'),
    meta: { title: '智能学伴', icon: 'Reading', roles: ['admin', 'teacher', 'student'], requiresAuth: true }
  },
  {
    path: 'knowledge-graph',
    name: 'KnowledgeGraph',
    component: () => import('../views/student/KnowledgeGraph.vue'),
    meta: { title: '知识图谱', icon: 'Share', hidden: true, roles: ['admin', 'teacher', 'student'], requiresAuth: true }
  },
  {
    path: 'work-study-jobs',
    name: 'WorkStudyJobs',
    component: () => import('../views/student/WorkStudyList.vue'),
    meta: { title: '勤工俭学', icon: 'Suitcase', roles: ['admin', 'student'], requiresAuth: true }
  },
  {
    path: 'my-work-study',
    name: 'MyWorkStudy',
    component: () => import('../views/student/MyWorkStudy.vue'),
    meta: { title: '我的岗位', icon: 'Wallet', roles: ['admin', 'student'], requiresAuth: true }
  },

  // Admin routes
  {
    path: 'settings/services',
    name: 'ServiceOverview',
    component: () => import('../views/admin/ServiceOverview.vue'),
    meta: { title: 'AI 服务管理中心', icon: 'Monitor', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'settings/assistants',
    name: 'AssistantSettings',
    component: () => import('../views/admin/AssistantSettings.vue'),
    meta: { title: '助手设置', icon: 'Cpu', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'settings/models',
    name: 'ModelSettings',
    component: () => import('../views/admin/ModelSettings.vue'),
    meta: { title: '模型设置', icon: 'Cpu', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'users',
    name: 'UserManage',
    component: () => import('../views/admin/UserManage.vue'),
    meta: { title: '用户管理', icon: 'User', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'teacher-applications',
    name: 'TeacherApplications',
    component: () => import('../views/admin/TeacherApplications.vue'),
    meta: { title: '教师审核', icon: 'UserFilled', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'categories',
    name: 'CategoryManage',
    component: () => import('../views/admin/CategoryManage.vue'),
    meta: { title: '分类管理', icon: 'Menu', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'administrative-classes',
    name: 'AdministrativeClassManage',
    component: () => import('../views/admin/AdministrativeClassManage.vue'),
    meta: { title: '行政班管理', icon: 'School', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'home-course-recommendations',
    name: 'HomeCourseRecommendationManage',
    component: () => import('../views/admin/HomeCourseRecommendationManage.vue'),
    meta: { title: '首页推荐课程', icon: 'Star', roles: ['admin'], requiresAuth: true }
  },
  {
    path: 'work-studies',
    name: 'WorkStudyManage',
    component: () => import('../views/admin/WorkStudyManage.vue'),
    meta: { title: '勤工俭学岗位', icon: 'Suitcase', roles: ['admin', 'teacher'], requiresAuth: true }
  },
  {
    path: 'work-study-students',
    name: 'WorkStudyStudentManage',
    component: () => import('../views/admin/WorkStudyStudentManage.vue'),
    meta: { title: '劳务费名单', icon: 'Wallet', roles: ['admin', 'teacher'], requiresAuth: true }
  },
]

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login.vue'),
    meta: { noAuth: true }
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('../views/Register.vue'),
    meta: { noAuth: true }
  },
  {
    path: '/setup',
    name: 'Setup',
    component: () => import('../views/setup/SetupWizard.vue'),
    meta: { title: '安装 EduLoop', noAuth: true }
  },
  {
    path: '/setup/recovery',
    name: 'SetupRecovery',
    component: () => import('../views/setup/SetupWizard.vue'),
    meta: { title: '恢复配置', noAuth: true }
  },
  {
    path: '/',
    component: () => import('../layout/MainLayout.vue'),
    children: layoutChildren
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: () => import('../views/NotFound.vue'),
    meta: { title: '页面未找到', noAuth: true }
  }
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
})

function canAccess(to, userStore) {
  const roles = to.meta.roles
  if (!roles || roles.length === 0) return true
  return roles.includes(userStore.roleCode)
}

router.beforeEach((to, from, next) => {
  const userStore = useUserStore()
  const isPublic = to.meta.noAuth || to.matched.some(record => record.meta.noAuth)
  const requiresAuth = !isPublic && (to.meta.requiresAuth || to.matched.some(record => record.meta.requiresAuth))

  // Check authentication
  if (requiresAuth && !userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    return next({ path: '/login', query: { redirect: to.fullPath } })
  }

  if (userStore.isAdmin && (['CourseDetail', 'CourseDrafts', 'CourseLearn', 'LearningMap'].includes(to.name) || (to.name === 'CourseCreate' && !(Number(to.query.id) > 0)))) {
    return next({ name: 'CourseList' })
  }

  // Check role permission
  if (requiresAuth && !canAccess(to, userStore)) {
    ElMessage.error('无权限访问此页面')
    return next({ name: 'Home' })
  }

  // Bookmarks from the former class-filtered workbench still open the course.
  if (userStore.isTeacher && to.name === 'Home' && Object.hasOwn(to.query, 'classId')) {
    const query = { ...to.query }
    delete query.classId
    return next({ name: 'Home', query, hash: to.hash, replace: true })
  }

  next()
})

// Pages that follow lifecycle state themselves and must not be redirected away from it.
const LIFECYCLE_AWARE_ROUTES = new Set(['Setup', 'SetupRecovery', 'ModelSettings'])
const LIFECYCLE_PENDING_STATES = new Set(['UNINITIALIZED', 'CONFIGURING', 'PENDING_RESTART', 'RECOVERY_REQUIRED'])
let lifecycleChecked = false

// Setup state is backend-owned. An unreachable status endpoint never blocks normal pages:
// the backend still enforces every route, and the check runs once per page load.
async function redirectWhenLifecycleRequires() {
  try {
    const status = await getSetupStatus({ timeout: 5000 })
    if (!LIFECYCLE_PENDING_STATES.has(status?.state)) return
    if (LIFECYCLE_AWARE_ROUTES.has(router.currentRoute.value.name)) return
    await router.replace({ name: status.state === 'RECOVERY_REQUIRED' ? 'SetupRecovery' : 'Setup' })
  } catch {
    // Keep the requested page.
  }
}

router.afterEach(to => {
  document.title = to.meta?.title ? `${to.meta.title} · EduLoop 智教云环` : 'EduLoop 智教云环'
  if (lifecycleChecked) return
  lifecycleChecked = true
  void redirectWhenLifecycleRequires()
})

export default router
