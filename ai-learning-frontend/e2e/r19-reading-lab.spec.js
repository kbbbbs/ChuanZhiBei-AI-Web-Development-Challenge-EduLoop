import { test, expect } from '@playwright/test'
import { readFileSync } from 'node:fs'

// No real learning data: every API route, including participation, is intercepted.
const spec = file => JSON.parse(readFileSync(new URL(
  '../../ai-learning-backend/src/main/resources/learning-content/r19/' + file + '.json', import.meta.url
), 'utf8'))

async function openLesson(page, width, instructions) {
  await page.setViewportSize({ width, height: 950 })
  await page.addInitScript(() => {
    localStorage.setItem('token', 'reading-lab-fixture')
    localStorage.setItem('roleCode', 'student')
    localStorage.setItem('userId', '4')
    localStorage.setItem('username', '林同学')
  })
  const lesson = spec('examples/parameter-experiment')
  const prediction = spec('examples/prediction-feedback').blocks[1]
  if (instructions) prediction.instructions = instructions
  delete prediction.config.grading
  const { id } = lesson.blocks[1]
  lesson.blocks.splice(1, 0, prediction)
  const courseReleaseId = 'course-test'
  const r19 = {
    courseId: 1, classId: 1, lessonId: 2, lessonReleaseId: 'lesson-test', courseReleaseId, limits: spec('limits'),
    content: { lesson, initialOutputs: { [id]: [
      { label: '参数轨迹 x', view: 'series', values: [-4, 2, -1] },
      { label: '损失 x²', view: 'series', values: [16, 4, 1] },
      { label: '第二次更新后的损失', view: 'value', values: [1] },
    ] } },
  }
  const chapter = { id: 1, title: '梯度下降入门', lessons: [
    { id: 1, title: '梯度的定义', resourceType: 'text' },
    { id: 2, title: lesson.title, resourceType: 'text', r19 },
    { id: 3, title: '如何选择学习率', resourceType: 'text' },
  ] }
  const events = []
  await page.route('**/backend/**', route => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/backend(\/api)?/, '')
    let data = []
    if (path === '/courses/1') data = { id: 1, title: '机器学习基础' }
    if (path === '/courses/1/chapters') data = [chapter]
    if (path === '/chapters/1/lessons') data = chapter.lessons
    if (path === '/courses/1/experience') data = { textbook: [chapter], courseReleaseId, classId: 1 }
    if (path === '/learning-progress') data = [{ lessonId: 1, progress: 100 }]
    if (path.includes('/notes')) data = { title: lesson.title, contentMd: '' }
    if (path === '/courses/1/r19/events') {
      const event = request.postDataJSON()
      events.push(event.type)
      data = event.type === 'submit'
        ? { completed: true, outcome: { correct: true, feedback: '第一次更新后到达 2。' } }
        : { completed: false }
    }
    return route.fulfill({ json: { code: '200', data } })
  })
  await page.goto('/course-learn/1?classId=1&lessonId=2')
  await expect(page.getByTestId('r19-student-lesson')).toBeVisible()
  return events
}

for (const width of [1440, 375]) {
  test(`R19 reading at ${width}px shows actual progress and compares experimental trajectories`, async ({ page }) => {
    const events = await openLesson(page, width)
    if (width === 375) await page.getByRole('button', { name: '展开课程目录' }).click()
    const progress = page.getByRole('progressbar', { name: '课时完成进度' })
    await expect(progress).toHaveAttribute('aria-valuenow', '1', { timeout: 2500 })
    await expect(progress).toHaveAttribute('aria-valuemax', '3')
    await expect(page.getByText('2 个互动活动', { exact: true })).toBeVisible()
    const plot = page.getByTestId('r19-chart-0')
    const line = plot.locator('polyline[data-track="current"]')
    await expect(line).toBeVisible()
    const baseline = await line.getAttribute('points')
    const points = baseline.split(' ').map(point => point.split(',').map(Number))
    expect(points).toHaveLength(3)
    expect(points[0][1]).toBeGreaterThan(points[2][1])
    expect(points[1][1]).toBeLessThan(points[2][1])
    expect(events).toEqual([])
    await page.getByTestId('r19-control-x0').press('ArrowRight')
    await expect(page.getByTestId('r19-output-0')).toHaveText('-3 → 1.5 → -0.75')
    await expect(line).not.toHaveAttribute('points', baseline)
    await expect(plot.locator('polyline[data-track="initial"]')).toHaveAttribute('points', baseline)
    await page.getByTestId('r19-reset').click()
    await expect(line).toHaveAttribute('points', baseline)
    await expect(plot.locator('polyline[data-track="initial"]')).toHaveCount(0)
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    expect(await plot.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
  })
}

test('R19 prediction feedback remains accessible and resets the choice for a retry', async ({ page }) => {
  await openLesson(page, 1080)
  const option = page.getByRole('radio', { name: '2', exact: true })
  await option.check()
  await page.getByRole('button', { name: '提交预测' }).click()
  await expect(page.getByTestId('r19-answer-outcome')).toContainText('第一次更新后到达 2。')
  await page.getByRole('button', { name: '重新作答' }).click()
  await expect(option).not.toBeChecked()
  await expect(page.getByRole('button', { name: '提交预测' })).toBeDisabled()
})

test('R19 keeps lengthy activity instructions readable on demand without obscuring the controls', async ({ page }) => {
  const text = '对比损失与参数的变化。'.repeat(14) + '最后记下你的解释。'
  const events = await openLesson(page, 375, text)
  const instructions = page.getByText(text, { exact: true })
  await expect(instructions).toBeHidden({ timeout: 2000 })
  await page.getByText('查看完整操作说明', { exact: true }).click()
  await expect(instructions).toBeVisible()
  await page.getByText('查看完整操作说明', { exact: true }).click()
  await expect(instructions).toBeHidden()
  await expect(page.getByRole('radio', { name: '2', exact: true })).toBeEnabled()
  expect(events).toEqual([])
})

test('R19 charts fill a wide presentation pane even when a scalar follows the charts', async ({ page }) => {
  await openLesson(page, 1920)
  const results = page.locator('.parameter-results')
  const width = await results.evaluate(el => el.clientWidth)
  const chartWidth = await results.locator('.parameter-result').first().evaluate(el => el.offsetWidth)
  expect(chartWidth).toBeGreaterThan(width * .45)
})

// Current assistant requests carry scope at session creation and source labels on each answer.
// The separate legacy RAG assertions for pre-selecting a material and disabling input are unchanged.
for (const [type, label] of [['COURSE_MATERIAL', '课程资料依据'], ['GENERAL', '通用知识补充']]) {
  test(`R19 quick chat sends only the current lesson scope and distinguishes ${type}`, async ({ page }) => {
    let session = null, sent = null
    const message = { id: 81, role: 'assistant', status: 'COMPLETED', content: '梯度为 2x。',
      sections: [{ type, content: '梯度为 2x。' }], citations: [] }
    await openLesson(page, 1280)
    await page.route('**/backend/api/assistant/sessions**', route => {
      const req = route.request()
      const path = new URL(req.url()).pathname
      let data
      if (path.endsWith('/sessions')) {
        if (req.method() === 'POST') session = { ...req.postDataJSON(), id: 7 }
        data = req.method() === 'POST' ? session : session ? [session] : []
      } else if (path.endsWith('/7/messages')) {
        if (req.method() === 'POST') {
          sent = req.postDataJSON()
          data = { status: 'RUNNING', requestId: sent.requestId }
        } else data = sent ? [message] : []
      } else if (path.includes('/7/requests/')) data = { status: 'COMPLETED', message }
      else return route.abort()
      return route.fulfill({ json: { code: '200', data } })
    })
    await page.getByRole('tab', { name: '问答', exact: true }).click()
    const chat = page.locator('.quick-chat-card')
    await chat.getByPlaceholder('输入问题').fill('梯度是多少？')
    await chat.getByRole('button', { name: '发送', exact: true }).click()
    await expect(chat).toContainText('梯度为 2x。')
    await expect(chat.locator('.answer-source')).toHaveText(label)
    expect(session).toMatchObject({ courseId: 1, lessonId: 2 })
    expect(sent).toMatchObject({ taskType: 'chat', content: '梯度是多少？' })
    expect(session).not.toHaveProperty('knowledgeBaseIds')
    expect(sent).not.toHaveProperty('knowledgeBaseIds')
    await expect(chat.getByRole('combobox', { name: /知识库/ })).toHaveCount(0)
  })
}
