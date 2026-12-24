import { test, expect } from '@playwright/test'
import { readFileSync } from 'node:fs'

const contractPath = new URL('../../ai-learning-backend/src/main/resources/learning-content/r19/', import.meta.url)
const readContract = name => JSON.parse(readFileSync(new URL(name, contractPath), 'utf8'))

// Controlled API contracts; live browser evidence is captured separately.
async function fixture(page, role = 'student', experience = { textbook: [] }) {
  const requests = []
  await page.addInitScript(role => {
    localStorage.setItem('token', 'ui-contract')
    localStorage.setItem('userId', '2')
    localStorage.setItem('roleCode', role)
    localStorage.setItem('username', '布局核验')
    localStorage.removeItem('courseLessonSidebarCollapsed')
  }, role)
  await page.route('**/backend/**', async route => {
    const url = new URL(route.request().url())
    const path = url.pathname.replace(/^\/backend/, '').replace(/^\/api/, '')
    requests.push(path)
    let data = []
    if (path === '/courses/1') data = { id: 1, title: '算法学习课程' }
    if (path === '/courses/1/chapters') data = [{ id: 1, title: '第一章' }]
    if (path === '/chapters/1/lessons') data = [{ id: 1, title: '算法基础', resourceType: 'text', content: '课程正文核验' }]
    if (path === '/courses/1/experience') data = experience
    if (path === '/rag/knowledge-bases') data = [{ id: 'kb', name: '课程知识库' }]
    if (path === '/rag/sessions') data = { id: 'session' }
    if (path.includes('/notes')) data = { title: '算法基础', contentMd: '已有笔记' }
    if (/^\/(homeworks|exams)\/1$/.test(path)) data = { id: 1, name: '基础练习' }
    if (/^\/(homework-submissions|submissions)\/1\/student$/.test(path)) {
      data = { id: 1, homeworkId: 1, examId: 1, homeworkName: '基础练习', examName: '基础练习',
        status: 'GRADED', totalScore: 90, objectiveScore: 50, subjectiveScore: 40, answers: [] }
    }
    return route.fulfill({ json: { code: '200', data } })
  })
  return requests
}

test('a published R19 lesson recalculates using its reactive response on a phone', async ({ page }) => {
  const lesson = readContract('examples/parameter-experiment.json')
  const courseReleaseId = 'course-fixture'
  const activityId = lesson.blocks[1].id
  const packet = {
    lessonId: 1, courseId: 1, classId: 1, courseReleaseId, lessonReleaseId: 'lesson-fixture',
    limits: readContract('limits.json'),
    content: {
      lesson,
      initialOutputs: {
        [activityId]: [{ label: '位置', view: 'series', values: [-4, 2, -1] }],
      },
    },
  }
  await page.setViewportSize({ width: 375, height: 960 })
  await fixture(page, 'student', {
    courseReleaseId, classId: 1,
    textbook: [{ id: 1, title: '第一章', lessons: [{ id: 1, title: lesson.title, resourceType: 'text', r19: packet }] }],
  })
  await page.goto('/course-learn/1?classId=1&lessonId=1')
  const interactive = page.getByTestId('r19-student-lesson')
  const position = interactive.getByTestId('r19-output-0')
  await interactive.getByText('本节导航', { exact: true }).click()
  await interactive.getByRole('link', { name: lesson.blocks[1].title }).click()
  await expect(page).toHaveURL(new RegExp('#r19-1-' + activityId + '$'))
  await expect(position).toHaveText('-4 → 2 → -1')
  const start = interactive.getByTestId('r19-control-x0')
  await start.press('ArrowRight')
  await start.press('ArrowRight')
  await expect(position).toHaveText('-2 → 1 → -0.5')
  await interactive.getByTestId('r19-reset').click()
  await expect(position).toHaveText('-4 → 2 → -1')
})

test('published activity instances keep playback state separate and stop timers on lesson change', async ({ page }) => {
  const lesson = readContract('examples/step-sequence.json')
  const state = lesson.blocks[1]
  const second = { ...state, id: 'another-sequence', title: '另一份流程' }
  const lessonReleaseId = 'lesson-seq'
  const packet = {
    lessonId: 1, courseId: 1, classId: 1, courseReleaseId: 'course-fixture', lessonReleaseId,
    limits: readContract('limits.json'),
    content: { lesson: { ...lesson, blocks: [...lesson.blocks, second] }, initialOutputs: {} },
  }
  const requests = await fixture(page, 'student', {
    courseReleaseId: 'course-fixture', classId: 1,
    textbook: [{ id: 1, title: '第一章', lessons: [
      { id: 1, title: lesson.title, resourceType: 'text', r19: packet },
      { id: 2, title: '下一课的正文', resourceType: 'text', content: '独立正文' },
    ] }],
  })
  await page.clock.install()
  await page.goto('/course-learn/1?classId=1&lessonId=1')
  const firstCard = page.getByTestId('r19-block-' + state.id)
  const secondCard = page.getByTestId('r19-block-' + second.id)
  await firstCard.getByRole('button', { name: '播放', exact: true }).click()
  await page.clock.runFor(1080)
  await expect(firstCard.getByText('第 2 / 3 步')).toBeVisible()
  await expect(secondCard.getByText('第 1 / 3 步')).toBeVisible()
  await firstCard.getByRole('button', { name: '暂停', exact: true }).click()
  await page.clock.runFor(1100)
  await expect(firstCard.getByText('第 2 / 3 步')).toBeVisible()
  await secondCard.getByRole('button', { name: '下一步', exact: true }).click()
  await firstCard.getByRole('button', { name: '重置流程', exact: true }).click()
  await expect(firstCard.getByText('第 1 / 3 步')).toBeVisible()
  await expect(secondCard.getByText('第 2 / 3 步')).toBeVisible()
  await firstCard.getByRole('button', { name: '播放', exact: true }).click()
  await page.getByRole('button', { name: '下一课时', exact: true }).click()
  const startedEvents = requests.filter(path => path === '/courses/1/r19/events').length
  await page.clock.runFor(3200)
  await expect(page.getByRole('heading', { name: '下一课的正文' }).first()).toBeVisible()
  expect(requests.filter(path => path === '/courses/1/r19/events')).toHaveLength(startedEvents)
})

test('a network retry reuses the answer event, while an expired release keeps its explanation readable', async ({ page }) => {
  const lesson = readContract('examples/prediction-feedback.json')
  const block = lesson.blocks[1]
  delete block.config.grading
  const courseReleaseId = 'course-fixture'
  await fixture(page, 'student', {
    courseReleaseId, classId: 1,
    textbook: [{ id: 1, title: '第一章', lessons: [{
      id: 1, title: lesson.title, resourceType: 'text',
      r19: { lessonId: 1, courseId: 1, classId: 1, courseReleaseId, lessonReleaseId: 'lesson-predict',
        limits: readContract('limits.json'), content: { lesson, initialOutputs: {} } },
    }] }],
  })
  const keys = []
  await page.route('**/backend/courses/1/r19/events', async route => {
    const event = route.request().postDataJSON()
    if (event.type === 'participate') return route.fulfill({ json: { code: '200', data: { completed: false } } })
    keys.push(event.eventId)
    if (keys.length === 1) return route.abort('failed')
    if (keys.length === 3) return route.fulfill({ status: 409, json: {
      code: '409', msg: '课件已更新，请加载当前版本后继续', data: { errorCode: 'RELEASE_EXPIRED' },
    } })
    return route.fulfill({ json: { code: '200', data: { completed: true, outcome: { correct: false, feedback: '核对符号。' } } } })
  })
  await page.goto('/course-learn/1?classId=1&lessonId=1')
  const tile = page.getByTestId('r19-block-' + block.id)
  await tile.getByRole('radio', { name: '−2', exact: true }).check()
  await tile.getByRole('button', { name: '提交预测', exact: true }).click()
  await tile.getByRole('button', { name: '重试提交', exact: true }).click()
  await expect(tile.getByTestId('r19-answer-outcome')).toContainText('核对符号。')
  expect(keys[0]).toBe(keys[1])
  await tile.getByRole('button', { name: '重新作答', exact: true }).click()
  await tile.getByRole('radio', { name: '2', exact: true }).check()
  await tile.getByRole('button', { name: '提交预测', exact: true }).click()
  await expect(tile.getByRole('button', { name: '加载当前课件', exact: true })).toBeVisible()
  await expect(page.getByTestId('r19-block-conclusion')).toContainText('更新方向')
  expect(keys[2]).not.toBe(keys[1])
})

test('published R19 markdown rejects remote images and script links while continuing the lesson', async ({ page }) => {
  const courseReleaseId = 'course-fixture'
  const rejectedLinks = []
  await page.route('https://r19-fixture.invalid/**', async route => {
    rejectedLinks.push(route.request().url())
    await route.abort()
  })
  const lesson = {
    schemaVersion: 2, title: '安全渲染', blocks: [
      { type: 'markdown', id: 'example', title: '检查示例', origins: [],
        content: '![远程插图](https://r19-fixture.invalid/fixture.png)\n\n[脚本测试](javascript:void(0))' },
      { type: 'markdown', id: 'summary', title: '小结', origins: [], content: '后续教学内容可以继续读。' },
    ],
  }
  await fixture(page, 'student', {
    courseReleaseId, classId: 1,
    textbook: [{ id: 1, title: '第一章', lessons: [{
      id: 1, title: lesson.title, resourceType: 'text',
      r19: { lessonId: 1, courseId: 1, classId: 1, courseReleaseId, lessonReleaseId: 'lesson-safe',
        limits: readContract('limits.json'), content: { lesson, initialOutputs: {} } },
    }] }],
  })
  await page.goto('/course-learn/1?classId=1&lessonId=1')
  const section = page.getByTestId('r19-block-example')
  await expect(section.locator('img, a[href^="javascript:"]')).toHaveCount(0)
  await expect(page.getByTestId('r19-block-summary')).toContainText('后续教学内容可以继续读。')
  expect(rejectedLinks).toHaveLength(0)
})

for (const width of [375, 768, 1080, 1440]) {
  test(`lesson tools remain readable and usable at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 960 })
    await fixture(page)
    await page.goto('/course-learn/1?classId=1&lessonId=1')
    await expect(page.locator('.lesson-main-card')).toContainText('课程正文核验')
    await expect(page.locator('.note-header')).toBeHidden()
    await page.getByRole('tab', { name: '笔记', exact: true }).click()
    await expect(page.locator('.note-header')).toBeVisible()
    await expect(page.locator('.ai-note-assistant')).toBeVisible()
    const sizes = await page.evaluate(() => {
      const rect = selector => {
        const e = document.querySelector(selector), r = e.getBoundingClientRect()
        return { width: r.width, height: r.height, right: r.right, scroll: e.scrollWidth, client: e.clientWidth }
      }
      return { viewport: innerWidth, document: document.documentElement.scrollWidth,
        main: rect('.lesson-main-card'),
        note: rect('.note-card'), title: rect('.ai-note-assistant strong'), actions: rect('.note-ai-actions'),
        assistant: rect('.ai-note-assistant') }
    })
    expect(sizes.document).toBeLessThanOrEqual(sizes.viewport + 1)
    expect(sizes.main.width).toBeGreaterThanOrEqual(280)
    expect(sizes.note.width).toBeGreaterThanOrEqual(280)
    expect(sizes.title.height).toBeLessThanOrEqual(30)
    expect(sizes.actions.width).toBeGreaterThanOrEqual(125)
    expect(sizes.actions.right).toBeLessThanOrEqual(sizes.assistant.right + 1)
    await page.getByRole('tab', { name: '问答', exact: true }).click()
    await expect(page.locator('.quick-chat-card')).toBeVisible()
    await page.getByRole('tab', { name: '笔记', exact: true }).click()
    await page.getByRole('button', { name: '展开课程目录', exact: true }).click()
    await expect(page.getByRole('tab', { name: '阅读', exact: true })).toHaveAttribute('aria-selected', 'true')
    await page.getByRole('button', { name: '收起课程目录', exact: true }).click()
    await page.getByRole('button', { name: '展开课程目录', exact: true }).click()
    await expect(page.locator('.lesson-sidebar-card')).toBeVisible()
  })
}

test('same submission id switches result API when assessment query changes', async ({ page }) => {
  const requests = await fixture(page)
  await page.goto('/exam-result/1')
  await expect(page.locator('.exam-result .card-header')).toContainText('考试结果')
  await expect.poll(() => requests.includes('/submissions/1/student')).toBe(true)
  await page.evaluate(() => {
    history.pushState({}, '', '/exam-result/1?assessmentType=HOMEWORK')
    window.dispatchEvent(new PopStateEvent('popstate'))
  })
  await expect(page.locator('.exam-result .card-header')).toContainText('作业结果')
  await expect.poll(() => requests.includes('/homework-submissions/1/student')).toBe(true)
  await expect(page.locator('.el-descriptions')).toContainText('作业名称')
})

test('result description columns respond to desktop to mobile resize', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 960 })
  await fixture(page)
  await page.goto('/exam-result/1')
  const rows = page.locator('.el-descriptions tbody tr')
  await expect(rows.first().locator('.el-descriptions__label')).toHaveCount(2)
  await page.setViewportSize({ width: 375, height: 960 })
  await expect(rows.first().locator('.el-descriptions__label')).toHaveCount(1)
})

test('mobile lesson navigation keeps the first content block nearby', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 960 })
  await fixture(page)
  await page.goto('/course-learn/1?classId=1&lessonId=1')
  await expect(page.locator('.page-block')).toContainText('课程正文核验')
  const gap = await page.evaluate(() => document.querySelector('.block-stack').getBoundingClientRect().top -
    document.querySelector('.page-nav').getBoundingClientRect().bottom)
  expect(gap).toBeLessThanOrEqual(24)
})

for (const kind of ['HOMEWORK', 'EXAM']) {
  const label = kind === 'HOMEWORK' ? '作业' : '考试'
  test(`${kind} grading retains its own label`, async ({ page }) => {
    await fixture(page, 'teacher')
    await page.goto(kind === 'HOMEWORK' ? '/homework/1/submissions' : '/exams/1/grading')
    await expect(page.locator('.exam-grading h1')).toContainText(`${label}批改：基础练习`)
  })
  test(`${kind} result retains its own labels`, async ({ page }) => {
    await fixture(page)
    await page.goto(`/exam-result/1${kind === 'HOMEWORK' ? '?assessmentType=HOMEWORK' : ''}`)
    await expect(page.locator('.exam-result .card-header')).toContainText(`${label}结果`)
    await expect(page.locator('.el-descriptions')).toContainText(`${label}名称`)
  })
}
