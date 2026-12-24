export async function installTeacherFixtures(page, role, theme, populated = false) {
  const unexpected = []
  await page.addInitScript(({ role, theme }) => {
    localStorage.setItem('eduloop-theme', theme)
    localStorage.setItem('token', 'synthetic-route-token')
    localStorage.setItem('userId', '2')
    localStorage.setItem('roleCode', role)
    localStorage.setItem('username', role)
  }, { role, theme })

  const emptyPage = { records: [], total: 0 }
  const records = {
    '/api/setup/status': { state: 'READY' },
    '/teaching-classes': emptyPage,
    '/notices': emptyPage,
    '/operation-logs': emptyPage,
    '/courses': emptyPage,
    '/courses/my': emptyPage,
    '/categories': [],
    '/api/questions': emptyPage,
    '/api/assessment-drafts': [],
    '/api/assistant/sessions': [],
    '/api/teacher/work-items': {items:[],counts:{TODO:0,PROCESSING:0,UPCOMING:0},partialSources:[]},
    '/api/assessment-tasks/grading': [],
    '/api/papers': emptyPage,
    '/api/homework-papers': emptyPage,
    '/api/exams': emptyPage,
    '/api/homeworks': emptyPage,
    '/api/submissions': emptyPage,
    '/api/homework-submissions': emptyPage,
    '/api/homeworks/11': { id: 11, title: '测试作业' },
    '/api/exams/21': { id: 21, title: '测试考试' },
    '/api/exams/21/results': { examName: '测试考试', studentScores: [], fullScore: 100 },
    '/courses/5': { id: 5, title: '浏览器测试课程', description: '测试课程描述' },
    '/courses/5/chapters': [],
    '/learning-content/templates': { templates: [] },
    '/api/home-course-recommendations': [],
    '/api/rag/knowledge-bases': [],
    '/api/rag/legacy-knowledge-bases': [],
    '/api/learning-analysis/templates': [{ id: 'default', name: '默认模板', fields: ['course_overview'] }],
    '/api/rag/sessions': [],
    '/api/preparations': emptyPage,
  }
  if (populated) {
    const report = {
      id: 'report-5', courseId: 5, courseTitle: '浏览器测试课程', templateId: 'default',
      status: 'SUCCESS', createdAt: '2026-11-17T19:00:00', targetWords: 1000, wordCount: 1000,
    }
    const exam = { gradedCount: 1, pendingCount: 0, inProgressCount: 0, notStartedCount: 0,
      averageScore: 85, passRate: 100, distribution: [0, 0, 0, 1, 0] }
    Object.assign(records, {
      '/api/learning-analysis/reports': [report],
      '/api/learning-analysis/reports/report-5': {
        ...report, content: '验收教学班的考试均分为 85 分。',
        snapshot: {
            courseId: report.courseId, capturedAt: report.createdAt, studentCount: 1,
          classes: [{ id: 7, name: '验收教学班', studentCount: 1, exam, homework: { pendingCount: 0 } }],
          assessments: [{
            id: 21, type: 'EXAM', title: '验收考试', classId: 7, className: '验收教学班', stats: exam,
            students: [{ studentId: 42, studentName: '验收学生', status: 'GRADED', score: 85, percentage: 85 }],
          }],
        },
      },
      '/teaching-classes': { records: [{ id: 7, className: '验收教学班', courseId: 5 }], total: 1 },
      '/class-students/class/7': [{ studentId: 42 }],
      '/courses/5/r19/publications/classes/7': { courseId: 5, classId: 7, current: null, versions: [] },
      '/courses/5/r19/publications/classes/8': { courseId: 5, classId: 8, current: null, versions: [] },
      '/users/42': { id: 42, nickname: '验收学生' },
      '/courses': { records: [{ id: 5, title: '浏览器测试课程', teacherId: 2 }], total: 1 },
      '/api/questions': { records: [{ id: 31, content: '验收题目内容', type: 1, difficulty: 1 }], total: 1 },
      '/api/papers': { records: [{ id: 41, title: '验收试卷名称', totalScore: 100, duration: 60, status: 0 }], total: 1 },
      '/api/exams': { records: [{ id: 21, title: '验收考试', totalScore: 100, status: 3 }], total: 1 },
      '/api/submissions': { records: [{ id: 51, studentId: 42, status: 2, objectiveScore: 60, subjectiveScore: 25, totalScore: 85 }], total: 1 },
      '/api/submissions/51/grading': { answers: [] },
      '/courses/5/chapters': [{ id: 61, title: '验收章节' }],
      '/chapters/61/lessons': [{ id: 71, title: '验收课时', resourceType: 'TEXT', duration: 120 }],
    })
  }
  await page.route('**/backend/**', async route => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace(/^\/backend/, '')
    const validCourse = path !== '/api/learning-analysis/reports' || url.searchParams.get('courseId') === '5'
    if (request.method() === 'GET' && validCourse && Object.hasOwn(records, path)) {
      await route.fulfill({ json: { code: '200', data: records[path] } })
    } else {
      unexpected.push(`${request.method()} ${path}`)
      await route.fulfill({ status: 404, json: { code: '404', msg: 'unmatched synthetic fixture' } })
    }
  })
  return unexpected
}
