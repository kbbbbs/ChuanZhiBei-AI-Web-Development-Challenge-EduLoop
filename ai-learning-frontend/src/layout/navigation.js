// Task-oriented navigation per role. Titles and permissions stay on the route records;
// this file only decides how each role sees them.
const assessment = {
  id: 'assessment', title: '作业与考试',
  items: [
    'questions',
    { path: 'homeworks', aliases: '作业题卷 作业批改' },
    { path: 'exams', aliases: '试卷管理 考试批改 阅卷' },
  ],
}
const workspace = title => ({ id: 'overview', items: [{ path: 'console', title, aliases: '控制台 首页' }] })

const NAVIGATION = {
  student: [
    workspace('AI 学习工作台'),
    { id: 'study', title: '课程学习', items: [
      { path: 'my-classes', title: '我的课程' },
      { path: 'learning-routes', title: '课时进度', aliases: '学习路线 学习地图' },
      { path: 'knowledge-graph', title: '知识探索' },
    ] },
    { id: 'assessment', title: '作业与考试', items: ['my-homeworks', 'my-exams'] },
    { id: 'record', title: '学习记录', items: ['my-grades'] },
    { id: 'ai-companion', title: 'AI 学伴', items: ['knowledge-base', 'recommendation', 'paper-search'] },
    { id: 'campus', title: '校园服务', collapsed: true, items: [{ path: 'notices', title: '通知公告' }, 'work-study-jobs', 'my-work-study'] },
  ],
  teacher: [
    workspace('AI 教学工作台'),
    { id: 'course', title: '课程管理', flat: true, items: ['courses'] },
    { id: 'prepare', title: '教学准备', flat: true, items: [
      { path: 'course-libraries', title: '知识库', aliases: '课程资料 检索 图谱' },
      { path: 'lesson-preparation', title: '智能备课', aliases: '互动课件' },
    ] },
    { id: 'library', title: '题库与试卷', items: [
      'questions',
      { path: 'homework-papers', title: '作业卷管理', aliases: '作业题卷' },
      { path: 'papers', title: '考试卷管理', aliases: '试卷管理' },
    ] },
    { id: 'teaching', title: '教学管理', items: [
      { path: 'teaching-classes', aliases: '作业管理 考试管理 作业批改 考试批改 阅卷' },
      { path: 'grade-analysis', title: '学情分析' },
    ] },
    { id: 'insights', title: '教学支持', flat: true, items: [
      { path: 'knowledge-base', title: '智能助手', icon: 'ChatDotRound' },
    ] },
    { id: 'other', title: '其他事务', collapsed: true, items: [
      { path: 'paper-search', title: '论文推荐' }, 'notices', 'work-studies', 'work-study-students', 'operation-logs',
    ] },
  ],
  admin: [
    { id: 'overview', items: [{ path: 'console', title: '平台管理工作台', aliases: '平台运营中心 控制台 首页' }] },
    { id: 'organization', title: '用户与组织', items: ['users', 'teacher-applications', 'administrative-classes'] },
    { id: 'teaching-ops', title: '教学管理', items: ['courses', 'teaching-classes', { path: 'categories', title: '课程分类' }, 'grade-analysis'] },
    { id: 'ai-services', title: 'AI 服务管理', items: [
      { path: 'settings/services', title: '服务总览', aliases: 'AI 服务管理中心 运行状态 能力检测 OCR 向量' },
      'settings/models', 'settings/assistants',
      { path: 'knowledge-base', title: '管理助手', icon: 'ChatDotRound' },
    ] },
    { ...assessment, collapsed: true },
    { id: 'platform', title: '平台运营', collapsed: true, items: ['home-course-recommendations', 'notices', 'work-studies', 'work-study-students', 'paper-search'] },
    { id: 'audit', title: '系统管理', flat: true, items: ['operation-logs'] },
  ],
}

// Detail routes have no menu entry of their own; they highlight and breadcrumb under a list page.
const DETAIL_PARENTS = {
  CourseCreate: 'courses',
  CourseDetail: 'courses',
  CourseDrafts: 'courses',
  PaperList: 'exams',
  HomeworkPaperList: 'homeworks',
  ExamGrading: 'exams',
  ExamResults: 'exams',
  HomeworkSubmissions: 'homeworks',
  ReportDataDetail: 'grade-analysis',
  StudentAttemptHistory: 'learning-routes',
  LearningMap: 'learning-routes',
  CourseLearn: 'my-classes',
}

function assessmentParent(route) {
  return route.query?.assessmentType === 'HOMEWORK' ? 'my-homeworks' : 'my-exams'
}

function menuPath(path) {
  return `/${path}`
}

export function buildNavigation(role, routes) {
  const records = new Map(routes.map(record => [record.path, record]))
  return (NAVIGATION[role] || [])
    .map(group => ({
      ...group,
      items: group.items.flatMap(item => {
        const entry = typeof item === 'string' ? { path: item } : item
        const record = records.get(entry.path)
        const allowed = record && (!record.meta?.roles?.length || record.meta.roles.includes(role))
        if (!allowed) return []
        return [{
          path: menuPath(entry.path),
          title: entry.title || record.meta.title,
          icon: entry.icon || record.meta.icon || 'Menu',
          aliases: [record.meta.title, entry.aliases].filter(Boolean).join(' '),
        }]
      }),
    }))
    .filter(group => group.items.length)
}

const materialTabs = { materials: '课程资料', documents: '资料文件', search: '检索与验证', graph: '知识图谱', chat: '课程问答' }

export function resolveActivePath(route, role) {
  if (role === 'teacher') {
    if (route.name === 'PaperList') return '/papers'
    if (route.name === 'HomeworkPaperList') return '/homework-papers'
    if (['AssessmentCreate', 'TeachingClassDetail', 'ExamList', 'HomeworkList',
      'ExamGrading', 'ExamResults', 'HomeworkSubmissions'].includes(route.name)) return '/teaching-classes'
  }
  if (route.name === 'AssessmentCreate') return route.params.kind === 'homework' ? '/homeworks' : '/exams'
  if (route.name === 'CourseDetail') {
    const tab = route.query?.tab
    if (role === 'student') return tab === 'graph' ? '/knowledge-graph' : '/my-classes'
    if (tab === 'preparation') return '/lesson-preparation'
    if (Object.hasOwn(materialTabs, tab)) return '/course-libraries'
  }
  if (route.name === 'TeacherKnowledgeBase') return role === 'teacher' ? '/course-libraries' : '/courses'
  if (route.name === 'IntelligentResourceGen') return role === 'teacher' ? '/lesson-preparation' : '/courses'
  if (route.name === 'KnowledgeGraph') return role === 'student' ? '/knowledge-graph' : '/knowledge-base'
  if (['ExamTaking', 'ExamResult'].includes(route.name)) return menuPath(assessmentParent(route))
  const parent = DETAIL_PARENTS[route.name]
  return parent ? menuPath(parent) : route.path
}

// The knowledge overview intentionally never skips the teacher's explicit course choice.
export function navigationTarget(path, role, context, from) {
  if (role !== 'teacher' || !context?.ready || context.invalidLink) return path
  // A library filtered to all courses must not inherit the dashboard's last course.
  const libraries = ['/questions', '/papers', '/homework-papers']
  if (libraries.includes(from?.path) && libraries.includes(path) && !from.query?.courseId) return path
  const { courseId, classId } = context
  if (!courseId) return path
  if (path === '/lesson-preparation') return { path: '/courses/' + courseId, query: { tab: 'preparation' } }
  if (['/teaching-classes', '/questions', '/papers', '/homework-papers', '/grade-analysis', '/knowledge-base'].includes(path)) {
    return { path, query: { courseId } }
  }
  if (classId && ['/homeworks', '/exams'].includes(path)) return { path, query: { classId } }
  return path
}

export function navigationCrumbs(groups, route, role) {
  const entry = findNavigationEntry(groups, resolveActivePath(route, role))
  const crumbs = []
  if (entry) {
    if (entry.group.id !== 'overview' && !entry.group.flat) crumbs.push({ title: entry.group.title })
    crumbs.push({ title: entry.item.title, path: entry.item.to || entry.item.path })
  }
  if (route.path === entry?.item.path) return crumbs
  let title = route.meta?.title
  if (route.query?.assessmentType === 'HOMEWORK') {
    if (route.name === 'ExamTaking') title = '作业作答'
    if (route.name === 'ExamResult') title = '作业结果'
  }
  if (route.name === 'TeachingClassDetail') {
    const tabs = { students:'学生名单', content:'教学内容', homeworks:'作业管理', exams:'考试管理' }
    title = Object.hasOwn(tabs,route.query?.tab) ? tabs[route.query.tab] : '班级概览'
  }
  if (route.name === 'CourseLearn' && role === 'student') title = '课时学习'
  if (route.name === 'CourseDetail') {
    const tab = route.query?.tab
    const sub = tab === 'materials' ? route.query.material : tab
    if (tab === 'preparation') title = '课时编辑'
    else if (Object.hasOwn(materialTabs, sub)) title = materialTabs[sub]
    else if (tab === 'materials') title = materialTabs.materials
  }
  if (title && title !== entry?.item.title) crumbs.push({ title })
  return crumbs
}

export function findNavigationEntry(groups, path) {
  for (const group of groups) {
    const item = group.items.find(entry => entry.path === path)
    if (item) return { group, item }
  }
  return null
}

export function filterNavigation(groups, keyword) {
  const value = keyword.trim().toLowerCase()
  if (!value) return groups
  return groups
    .map(group => ({
      ...group,
      collapsed: false,
      items: group.items.filter(item => [group.title, item.title, item.aliases].join(' ').toLowerCase().includes(value)),
    }))
    .filter(group => group.items.length)
}
