export async function installStudentFixtures(page, role, theme, populated = false) {
  const unexpected = []
  await page.addInitScript(({ role, theme }) => {
    localStorage.setItem('eduloop-theme', theme)
    localStorage.setItem('token', 'synthetic-route-token')
    localStorage.setItem('userId', '2')
    localStorage.setItem('roleCode', role)
    localStorage.setItem('username', role)
  }, { role, theme })

  const records = {
    '/api/setup/status': { state: 'READY' },
    '/users/me': { id: 2, username: 'fixture-user', nickname: '测试用户' },
    '/courses': { records: [], total: 0 },
    '/categories': [],
    '/api/assistant/sessions': [],
    '/api/recommendations/my': { items: [], counts: {}, summary: '', profileTags: [] },
    '/api/paper/recommend': { data: [] },
    '/work-studies': { records: [], total: 0 },
    '/work-studies/my-applications': { records: [], total: 0 },
    '/api/exams/21': { id: 21, name: '考试样例', durationMinutes: 120, endTime: '2099-01-01T00:00:00' },
    '/api/submissions/31/student': { id: 31, examName: '考试样例', status: 1, answers: [], startTime: new Date().toISOString() },
  }
  // Admin redirects and empty views must not read the student's class or progress.
  if (role === 'student') {
    Object.assign(records, {
      '/teaching-classes/my': { records: [{ id: 7, courseId: 5, className: '测试班级', status: 1, courseOpen: true }], total: 1 },
      '/courses/5': { id: 5, title: '浏览器测试课程', description: '测试课程描述' },
      '/courses/5/experience': {
        classId: 7,
        overview: { title: '浏览器测试课程' },
        path: [{ id: 41, title: '测试课时', chapterTitle: '第一章', unlocked: true, progress: 0 }],
      },
      '/courses/5/chapters': [],
      '/learning-progress': [],
    })
  }
  if (populated) {
    const source = { chunkId: 'chunk-1', documentId: 'doc-1', documentVersion: 1, title: '测试文档', page: 2 }
    Object.assign(records, {
      '/courses': { records: [records['/courses/5']], total: 1 },
      '/courses/5/chapters': [{ id: 11, title: '第一章' }],
      '/chapters/11/lessons': [{ id: 41, title: '测试课时' }],
      '/lessons/41/note': { content: '' },
      '/api/assistant/sessions': [
        { id: 51, courseId: 5, title: '课程回顾' },
        { id: 52, courseId: 5, title: '测试资料问答' },
      ],
      '/api/assistant/sessions/51/messages': [{ id: 101, role: 'user', content: '上一段课程对话' }],
      '/api/assistant/sessions/52/messages': [{
        id: 102, role: 'assistant', status: 'COMPLETED',
        sections: [{ type: 'COURSE_MATERIAL', content: '参阅本课程第二页。' }], citations: [source],
      }],
      '/api/rag/courses/5/chunks/chunk-1': { ...source, content: '本课程第二页' },
      '/work-studies': { records: [{ id: 1, jobName: '测试岗位', jobDesc: '图书整理', workLocation: '图书馆', workHours: '周末', hourlyRate: 20, maxRecruit: 1 }], total: 1 },
      '/api/submissions/31/student': {
        id: 31, examName: '考试样例', status: 1, startTime: new Date().toISOString(),
        answers: [{ id: 101, questionType: 'SINGLE_CHOICE', questionContent: '测试题目', score: 5, options: [{ optionKey: 'A', optionContent: '选项一' }, { optionKey: 'B', optionContent: '选项二' }] }],
      },
    })
  }
  await page.route('**/backend/**', async route => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace(/^\/backend/, '')
    if (['/courses/5/experience', '/courses/5/chapters', '/chapters/11/lessons', '/learning-progress'].includes(path)
      && url.searchParams.get('classId') !== '7') unexpected.push('Missing or incorrect classId on ' + path)
    if (request.method() === 'GET' && Object.hasOwn(records, path)) {
      await route.fulfill({ json: { code: '200', data: records[path] } })
    } else if (request.method() === 'POST' && path === '/api/exams/21/submissions/start') {
      await route.fulfill({ json: { code: '200', data: { id: 31 } } })
    } else if (populated && request.method() === 'GET' && path === '/api/rag/courses/5/documents/doc-1/versions/1/pages/2/preview') {
      await route.fulfill({ contentType: 'image/png', body: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aSucAAAAASUVORK5CYII=', 'base64') })
    } else {
      unexpected.push(`${request.method()} ${path}`)
      await route.fulfill({ status: 404, json: { code: '404', msg: 'unmatched synthetic fixture' } })
    }
  })
  return unexpected
}
