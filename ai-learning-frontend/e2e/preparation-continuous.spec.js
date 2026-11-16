import { test, expect } from '@playwright/test'

// Synthetic responses only: one-run generation, optional questions, per-lesson recovery and the separate ready step.
const ok = data => ({ json: { code: '200', data } })
const outline = { courseDescription: '', chapters: [{ chapterKey: 'c1', title: '人工智能绪论', description: '', lessons: [
  { lessonKey: 'l1', title: '智能的定义', durationMinutes: 45 }, { lessonKey: 'l2', title: '图灵测试', durationMinutes: 45 },
] }] }
const draft = (overrides = {}, config = {}) => ({ id: 1, title: '人工智能导论', projectStatus: 'DRAFT', generationStatus: 'SUCCEEDED', version: 3,
  config: { title: '人工智能导论', categoryId: 1, audience: '本科生', includeQuestions: true, generationMode: 'CONTINUOUS', ...config },
  outline: null, lessons: [], questions: [], sourceFiles: [], sourcesReady: true, currentStage: 'CONFIG', ...overrides })

async function open(page, current) {
  await page.addInitScript(() => {
    localStorage.setItem('token', 'synthetic-acceptance')
    localStorage.setItem('userId', '2')
    localStorage.setItem('roleCode', 'teacher')
  })
  const calls = []
  await page.route('**/backend/**', async route => {
    const request = route.request()
    const url = new URL(request.url()), path = url.pathname.replace(/^\/backend/, '')
    calls.push({ path, method: request.method(), query: Object.fromEntries(url.searchParams), body: request.postData() ? request.postDataJSON() : null })
    if (path === '/categories') return route.fulfill(ok([{ id: 1, name: '人工智能' }]))
    if (path === '/api/preparations' && request.method() === 'GET') return route.fulfill(ok([{ id: 1, title: '人工智能导论', currentStage: current().currentStage }]))
    if (path === '/api/preparations/1') return route.fulfill(ok(current()))
    if (path.startsWith('/api/preparations/1/')) return route.fulfill(ok({ ...current(), generationStatus: 'SUCCEEDED' }))
    return route.fulfill(ok([]))
  })
  await page.goto('/resource-gen')
  await page.getByRole('combobox', { name: '继续最近的备课草稿' }).click()
  await page.getByRole('option', { name: /人工智能导论/ }).click()
  return calls
}

test('the default flow generates the whole draft in one run and can leave out questions', async ({ page }) => {
  const calls = await open(page, () => draft())
  await page.getByTestId('generation-options').getByText('章节题目', { exact: true }).click()
  await expect(page.getByText('题目生成设置')).toHaveCount(0)
  await page.getByRole('button', { name: /保存并生成完整草稿/ }).click()
  await expect.poll(() => calls.filter(call => call.path === '/api/preparations/1/generate-all').length).toBe(1)
  expect(calls.find(call => call.path === '/api/preparations/1/config').body).toMatchObject({ includeQuestions: false, generationMode: 'CONTINUOUS' })
  expect(calls.some(call => call.path.endsWith('/generate-outline'))).toBe(false)
})

test('a failed lesson is marked, can be filled in or rewritten alone, and the previous version can be restored', async ({ page }) => {
  const lessons = [
    { lessonKey: 'l1', title: '智能的定义', contentMd: '第二版正文', previousContentMd: '第一版正文', status: 'GENERATED', durationMinutes: 45 },
    { lessonKey: 'l2', title: '图灵测试', contentMd: '', status: 'FAILED', errorMessage: '模型暂不可用', durationMinutes: 45 },
  ]
  const calls = await open(page, () => draft({ currentStage: 'LESSON_REVIEW', generationStatus: 'FAILED', errorMessage: '1 个课时未生成成功：模型暂不可用。已完成的内容已保存', outline, lessons }))
  await expect(page.getByText('1 个课时未生成成功')).toBeVisible()
  await expect(page.getByRole('tab', { name: '⚠ 图灵测试' })).toBeVisible()
  await page.getByTestId('fill-missing-lessons').click()
  await expect.poll(() => calls.find(call => call.path === '/api/preparations/1/generate-lessons')?.query.mode).toBe('missing')

  await page.getByTestId('rewrite-lesson-l1').click()
  await expect.poll(() => calls.filter(call => call.path === '/api/preparations/1/lessons/l1/regenerate').length).toBe(1)

  await page.getByText('上一版本', { exact: true }).click()
  await page.getByRole('button', { name: '恢复为上一版本' }).click()
  await expect.poll(() => calls.filter(call => call.path === '/api/preparations/1/lessons' && call.method === 'PUT').at(-1)?.body?.[0]?.contentMd).toBe('第一版正文')
})

test('without questions, confirming lessons goes straight to the ready check instead of generating questions', async ({ page }) => {
  const lessons = outline.chapters[0].lessons.map(lesson => ({ ...lesson, contentMd: `${lesson.title}正文`, status: 'GENERATED' }))
  const calls = await open(page, () => draft({ currentStage: 'LESSON_REVIEW', outline, lessons }, { includeQuestions: false }))
  await page.getByRole('button', { name: '确认课时，进入发布' }).click()
  await expect.poll(() => calls.filter(call => call.path === '/api/preparations/1/ready').length).toBe(1)
  expect(calls.some(call => call.path.endsWith('/generate-questions'))).toBe(false)
})
