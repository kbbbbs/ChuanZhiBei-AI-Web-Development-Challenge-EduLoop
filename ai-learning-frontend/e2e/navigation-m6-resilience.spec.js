import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

const button = (scope, name) => scope.getByRole('button', { name, exact: true })
const title = page => page.getByLabel('名称', { exact: true })
const double = locator => locator.evaluate(el => { el.click(); el.click() })
const ok = (route, data) => route.fulfill({ json: { code: '200', data } })
const wizard = '/assessment-create/homework'

test('M6 first save loses its response, reconnect sees a newer draft, refresh preserves both versions', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const keys = [], updates = []
  let draft
  await page.route(/\/backend\/api\/assessment-drafts(\/81)?$/, route => {
    const req = route.request()
    if (req.method() === 'GET') return ok(route, draft)
    const body = req.postDataJSON()
    if (req.method() === 'POST') {
      keys.push(body.clientDraftId)
      if (!draft) {
        // The server committed the first insert, then another window updated it.
        draft = { ...body, id: 81, revision: 2, status: 'EDITING', payload: { ...body.payload, name: '另一窗口的作业' } }
        return route.abort('failed')
      }
      return ok(route, draft)
    }
    updates.push(body)
    draft = { ...draft, ...body, revision: draft.revision + 1 }
    return ok(route, draft)
  })
  await page.goto(wizard)
  await page.getByLabel('所属课程', { exact: true }).selectOption('5')
  await title(page).fill('本机的作业')
  await button(page, '保存并退出').click()
  await expect(page.getByText(/仅本机/).first()).toBeVisible()
  await page.evaluate(() => window.dispatchEvent(new Event('online')))
  await expect(page.getByText(/线上第 2 版/)).toBeVisible()
  expect(keys).toEqual([expect.any(String), keys[0]])
  await expect(page).toHaveURL(/\/homework\/81$/, { timeout: 3000 })
  await page.reload()
  await expect(title(page)).toHaveValue('本机的作业')
  await expect(page.getByText(/线上第 2 版.*另一窗口的作业/)).toBeVisible()
  await title(page).fill('本机修订后的作业')
  await page.reload()
  await expect(title(page)).toHaveValue('本机修订后的作业')
  await expect(page.getByText(/线上第 2 版/)).toBeVisible()
  expect(updates).toHaveLength(0)
  page.once('dialog', d => d.accept())
  await button(page, '以本窗口内容替换').click()
  await expect(page.getByText(/已保存/).first()).toBeVisible()
  expect(updates).toEqual([expect.objectContaining({ expectedRevision: 2 })])
  expect(draft.payload.name).toBe('本机修订后的作业')
  expect(unexpected).toEqual([])
})

for (const committed of [true, false]) {
  test('M6 double publish and failed receipt check recover with one logical request, committed=' + committed, async ({ page }) => {
    const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
    const sent = []
    const draft = { id: 83, clientDraftId: 'draft-83', kind: 'EXAM', status: 'EDITING', revision: 5, step: 4,
      payload: { name: '收敛判断', courseId: 5, classId: 7, mode: 'REUSE', paperId: 11, startTime: '2099-02-01T10:00' } }
    let offline = false
    await page.route(/\/backend\/api\/assessment-drafts\/83(\/preview|\/publish)?$/, route => {
      const req = route.request()
      if (req.method() === 'GET') return offline ? route.abort('failed') : ok(route, draft)
      if (req.url().endsWith('/preview')) return ok(route, { previewId: 'exam-preview-5', totalScore: 100,
        questions: [{ score: 100, content: '比较损失', type: 'SHORT_ANSWER' }], warnings: [], blockers: [] })
      if (!req.url().endsWith('/publish')) return route.fallback()
      sent.push(req.postDataJSON())
      if (committed || sent.length > 1) Object.assign(draft, { status: 'PUBLISHED', paperId: 11, sessionId: 31 })
      if (sent.length === 1) {
        offline = true
        return route.abort('failed')
      }
      return ok(route, draft)
    })
    await page.goto('/assessment-create/exam/83')
    await double(button(page, '确认发布'))
    await expect(page.getByText(/尚未收到发布回执/)).toBeVisible()
    expect(sent).toHaveLength(1)
    offline = false
    await double(button(page, '核对发布结果'))
    await expect(page.getByText(/场次编号 31/)).toBeVisible()
    expect(sent[0]).toMatchObject({ requestId: expect.any(String), expectedRevision: 5, previewId: 'exam-preview-5' })
    expect(sent).toEqual(committed ? [sent[0]] : [sent[0], sent[0]])
    await page.reload()
    await expect(page.getByText(/场次编号 31/)).toBeVisible()
    expect(sent).toHaveLength(committed ? 1 : 2)
    expect(unexpected).toEqual([])
  })
}

async function questionTask(page, loseFirstRead) {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const task = { id: 'review-91', courseId: 5, knowledgeBaseId: 'kb', status: 'READY', requested: 1, generated: 1,
    saved: 0, questions: [{ draftId: 'draft1', type: 'SHORT_ANSWER', difficulty: 'MEDIUM', content: '如何判断收敛',
      answers: [{ answerContent: '比较损失', sortOrder: 1 }] }] }
  const saves = []
  let failRead = false
  let reads = 0
  await page.route('**/backend/**', route => {
    const req = route.request(), path = new URL(req.url()).pathname.replace('/backend', '')
    if (path === '/courses/5') return ok(route, { id: 5, title: '人工智能基础', teacherId: 2, setupStage: 'COMPLETED' })
    if (path === '/api/rag/courses/5/knowledge-base/current') return ok(route, { id: 'kb', owner_id: 2, name: '课程资料', knowledge_count: 0 })
    if (['/api/rag/knowledge-bases/kb/documents', '/api/rag/courses/5/document-access'].includes(path)) return ok(route, [])
    if (path === '/api/questions/generation-tasks/review-91' && req.method() === 'GET') {
      reads++
      if (failRead) {
        failRead = false
        return route.abort('failed')
      }
      return ok(route, task)
    }
    if (path !== '/api/questions/generation-tasks/review-91/save' || req.method() !== 'POST') return route.fallback()
    saves.push(req.postDataJSON().draftIds)
    Object.assign(task.questions[0], { saved: true, savedId: 91 })
    Object.assign(task, { status: 'SAVED', saved: 1 })
    failRead = loseFirstRead
    return route.abort('failed')
  })
  await page.goto('/courses/5?tab=materials&taskId=review-91')
  const dialog = page.getByRole('dialog', { name: '根据知识库出题' })
  await double(button(dialog, '确认入库'))
  return { dialog, saves, unexpected, reads: () => reads }
}

test('M6 question save loses its response, automatic read recovers the receipt without another write', async ({ page }) => {
  const state = await questionTask(page, false)
  await expect(state.dialog).toContainText('已重新核对任务，已入库 1 条')
  await expect(state.dialog.getByRole('link', { name: /查看题目 91/ })).toBeVisible()
  await expect(button(state.dialog, '确认入库')).toHaveCount(0)
  expect(state.reads()).toBe(2)
  expect(state.saves).toEqual([['draft1']])
  expect(state.unexpected).toEqual([])
})

test('M6 question save loses its response and first read, retry only checks the exact task', async ({ page }) => {
  const { dialog, saves, unexpected, reads } = await questionTask(page, true)
  await expect(button(dialog, '重新读取')).toBeVisible({ timeout: 3000 })
  await expect(button(dialog, '确认入库')).toHaveCount(0)
  await button(dialog, '重新读取').click()
  await expect(dialog.getByRole('link', { name: /查看题目 91/ })).toBeVisible()
  await expect(button(dialog, '确认入库')).toHaveCount(0)
  expect(reads()).toBe(3)
  expect(saves).toEqual([['draft1']])
  expect(unexpected).toEqual([])
})

test('M6 after teacher logout a student cannot reopen pending drafts or question links', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  await page.route('**/backend/api/assessment-drafts', route => route.abort('failed'))
  await page.goto(wizard)
  await title(page).fill('待同步的教师内容')
  await page.getByRole('button', { name: /账户菜单/ }).click()
  page.once('dialog', d => d.accept())
  await page.getByText('退出登录', { exact: true }).click()
  await expect(page).toHaveURL(/\/$/)
  expect(await page.evaluate(() => Object.keys(sessionStorage).some(k => k.startsWith('eduloop:assessment:')))).toBe(false)
  expect(unexpected).toEqual([])
  // Keep this tab but replace the login fixture so the student sees the same browser storage.
  await page.unrouteAll({ behavior: 'wait' })
  await page.evaluate(async () => {
    const { useUserStore } = await import('/src/store/user.js')
    useUserStore().setUser({ userId: 3, username: 'student', roleCode: 'student', token: 'test-m6' })
  })
  const studentUnexpected = await installRouteFixtures(page, null, 'light', { dashboard: true })
  await page.route('**/backend/class-students/student/3', route => ok(route, []))
  const forbidden = []
  page.on('request', req => {
    const path = new URL(req.url()).pathname
    if (/^\/backend\/api\/(assessment-drafts|questions|teacher\/work-items)(\/|$)/.test(path)) forbidden.push(path)
  })
  for (const target of [wizard + '/81', '/questions?courseId=5&questionId=91']) {
    await page.goto(target)
    await expect(page).toHaveURL(/\/console$/)
    await expect(page.getByText('待同步的教师内容')).toHaveCount(0)
    await expect(page.locator('.wizard')).toHaveCount(0)
  }
  expect(forbidden).toEqual([])
  expect(studentUnexpected).toEqual([])
})
