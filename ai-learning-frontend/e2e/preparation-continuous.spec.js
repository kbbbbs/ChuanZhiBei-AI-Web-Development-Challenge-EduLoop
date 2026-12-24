import { test, expect } from '@playwright/test'
import { readFileSync } from 'node:fs'

// Synthetic responses only: one-run generation, optional questions, per-lesson recovery and the separate ready step.
const ok = data => ({ json: { code: '200', data } })
const outline = { courseDescription: '', chapters: [{ chapterKey: 'c1', title: '人工智能绪论', description: '', lessons: [
  { lessonKey: 'l1', title: '智能的定义', durationMinutes: 45 }, { lessonKey: 'l2', title: '图灵测试', durationMinutes: 45 },
] }] }
const draft = (overrides = {}, config = {}) => ({ id: 1, title: '人工智能导论', projectStatus: 'DRAFT', generationStatus: 'SUCCEEDED', version: 3,
  config: { title: '人工智能导论', categoryId: 1, audience: '本科生', includeQuestions: true, generationMode: 'CONTINUOUS', ...config },
  outline: null, lessons: [], questions: [], sourceFiles: [], sourcesReady: true, currentStage: 'CONFIG', ...overrides })

test('R19 saves a chapter reading requirement and an explicit exception for one section', async ({ page }) => {
  const calls = await open(page, () => draft({ outline, currentStage: 'OUTLINE_REVIEW' },
    { lessonContentSchemaVersion: 2, includeQuestions: false, generationMode: 'STEP' }))
  await page.getByRole('combobox', { name: '章节互动方式' }).selectOption('READ_ONLY')
  const scoped = page.locator('details.lesson-intents').filter({ hasText: '图灵测试的互动要求' })
  await scoped.locator('summary').click()
  await scoped.getByRole('button', { name: '添加小节要求' }).click()
  await scoped.getByPlaceholder('指定小节标题').fill('比较两个方案')
  await scoped.getByPlaceholder('组件标识（可选）').fill('condition-comparison')
  await expect.poll(() => calls.findLast(call => call.path.endsWith('/outline') && call.method === 'PUT')?.body)
    .toMatchObject({ chapters: [{ interactionMode: 'READ_ONLY', lessons: [
      { lessonKey: 'l1' },
      { lessonKey: 'l2', sectionIntents: [{ title: '比较两个方案', mode: 'REQUIRE', componentId: 'condition-comparison' }] },
    ] }] })
})

test('R19 keeps both teaching sections visible and retries only the failed activity', async ({ page }) => {
  let revision = 1
  const activity = {
    id: 'experiment-1', title: '调节学习率', componentId: 'parameter-experiment', reason: '比较梯度下降轨迹',
    status: 'FAILED', errors: [{ code: 'INVALID_STRUCTURE', message: '活动配置缺少参数' }],
  }
  const current = () => draft({
    outline, currentStage: 'LESSON_REVIEW', generationStatus: revision === 1 ? 'FAILED' : 'SUCCEEDED',
    lessons: [{ lessonKey: 'l1', title: '学习率', status: revision === 1 ? 'FAILED' : 'GENERATED', r19Revision: revision }],
  }, { lessonContentSchemaVersion: 2, includeQuestions: false })
  const calls = await open(page, current, {}, async () => {
    await page.route('**/backend/api/preparations/1/r19/drafts/l1/activities/experiment-1/retry', async route => {
      expect(route.request().postDataJSON()).toEqual({ expectedRevision: 1 })
      revision = 2
      await route.fulfill(ok(current()))
    })
    await page.route('**/backend/api/preparations/1/r19/drafts/l1', route => route.fulfill(ok({
      snapshot: { revision, draft: { sections: [
        { id: 'section-a', title: '第一段讲解', markdown: '调整参数前先判断方向。', activities: [revision === 1 ? activity : {
          ...activity, status: 'GENERATED', block: { fallback: '观察位置变化后继续阅读。' }
        }] },
        { id: 'section-b', title: '总结', markdown: '保留原有总结。', activities: [] },
      ] } }, limits: {}, initialOutputs: {},
    })))
  })
  await page.getByRole('heading', { name: '审核课时内容' }).waitFor()
  const region = page.getByTestId('r19-draft')
  await expect(region.getByText('保留原有总结。')).toBeVisible()
  await expect(region.getByText('活动配置缺少参数')).toBeVisible()
  await region.getByRole('button', { name: '重试此活动' }).click()
  await expect(region.getByText('观察位置变化后继续阅读。')).toBeVisible()
  await expect(region.getByText('保留原有总结。')).toBeVisible()
  expect(calls.some(call => call.method === 'PUT' && call.path.endsWith('/lessons'))).toBe(false)
})

test('R19 draft conflict keeps the typed edit while showing the latest saved lesson', async ({ page }) => {
  let revision = 1
  const current = () => draft({
    outline, currentStage: 'LESSON_REVIEW',
    lessons: [{ lessonKey: 'l1', title: '学习率', status: 'GENERATED', r19Revision: revision }],
  }, { lessonContentSchemaVersion: 2, includeQuestions: false })
  await open(page, current, {}, async () => {
    await page.route('**/backend/api/preparations/1/r19/drafts/l1', async route => {
      if (route.request().method() === 'PATCH') {
        const request = route.request().postDataJSON()
        expect(request.expectedRevision).toBe(1)
        expect(request.operations[0]).toMatchObject({ type: 'edit-section', targetId: 'conclusion', markdown: '我的未保存结论' })
        revision = 2
        return route.fulfill({ status: 409, json: { code: '409', msg: '课时草稿已更新，请重新确认' } })
      }
      return route.fulfill(ok({ snapshot: { revision, draft: {
        lessonId: 'lesson-l1', title: '学习率', sections: [
          { id: 'conclusion', title: '结论', markdown: revision === 1 ? '原结论' : '另一窗口的最新结论', activities: [] },
        ],
      } }, limits: {}, initialOutputs: {}, reviewed: false, components: [] }))
    })
  })
  const region = page.getByTestId('r19-draft')
  await region.getByRole('button', { name: '编辑小节' }).click()
  const modal = page.getByRole('dialog', { name: '编辑小节' })
  await modal.getByRole('textbox', { name: '小节讲解' }).fill('我的未保存结论')
  await modal.getByRole('button', { name: '保存修改' }).click()
  await expect(modal.getByTestId('r19-edit-error')).toContainText('课时草稿已更新')
  await expect(modal.getByRole('textbox', { name: '小节讲解' })).toHaveValue('我的未保存结论')
  await modal.getByRole('button', { name: '取消' }).click()
  await expect(region.getByText('另一窗口的最新结论')).toBeVisible()
})

async function open(page, current, props = {}, configureRoutes = async () => {}) {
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
    if (path === '/courses/12') return route.fulfill(ok({ id: 12, title: '人工智能导论', categoryId: 1 }))
    if (path === '/api/rag/courses/12/knowledge-base/current') return route.fulfill(ok({ id: 'course-library' }))
    if (path === '/api/preparations' && request.method() === 'GET') return route.fulfill(ok([{ id: 1, title: '人工智能导论', currentStage: current().currentStage }]))
    if (path === '/api/preparations/1') return route.fulfill(ok(current()))
    if (path.startsWith('/api/preparations/1/')) return route.fulfill(ok({ ...current(), generationStatus: 'SUCCEEDED' }))
    return route.fulfill(ok([]))
  })
  await configureRoutes()
  // Mount the retained editor directly because the legacy route now redirects to course assignment.
  const source = await (await page.request.get('/src/views/teacher/IntelligentResourceGen.vue')).text()
  const store = await (await page.request.get('/src/store/user.js')).text()
  const dep = name => (source + store).match(new RegExp('/node_modules/[^"\\s]*' + name + '\\.js\\?v=[a-z0-9]+'))?.[0]
  await page.route('**/__preparation-continuous', route => route.fulfill({ contentType: 'text/html', body: `<html><body><div id="app"></div><script type="module">
import {createApp} from '${dep('vue')}'
import {createPinia} from '${dep('pinia')}'
import ElementPlus from '${dep('element-plus')}'
import {createRouter,createMemoryHistory} from '${dep('vue-router')}'
import Component from '/src/views/teacher/IntelligentResourceGen.vue'
const app=createApp(Component, ${JSON.stringify(props.courseId ? { ...props, initialProjectId: 1 } : props)})
app.use(createPinia());app.use(ElementPlus);app.use(createRouter({history:createMemoryHistory(),routes:[]}));app.mount('#app')
</script></body></html>` }))
  await page.goto('/__preparation-continuous')
  if (props.courseId) await expect(page.getByRole('textbox', { name: '教学目标' })).toBeVisible()
  else {
    await page.getByRole('combobox', { name: '继续最近的备课草稿' }).click()
    await page.getByRole('option', { name: /人工智能导论/ }).click()
  }
  return calls
}

async function openInteractiveSteps(page, { includeQuestions = false, blockers = [], failed = false, published = false } = {}) {
  const lessons = outline.chapters[0].lessons.map(l => ({ ...l, status: failed ? 'FAILED' : 'GENERATED', r19Revision: 1 }))
  let stage = 'LESSON_REVIEW'
  const current = () => draft({ outline, currentStage: stage, lessons,
    questions: stage === 'QUESTION_REVIEW' ? [{ chapterKey: 'c1', chapterTitle: '人工智能绪论',
      questions: [{ type: 'SHORT_ANSWER', content: '简述图灵测试', answers: [] }] }] : [],
  }, { lessonContentSchemaVersion: 2, includeQuestions, generationMode: 'STEP' })
  const writes = []
  await open(page, current, {}, async () => {
    const classes = [{ id: 21, name: '演示班' }, { id: 22, name: '其他班' }]
    const releases = published ? [{ id: 'release-a', projectId: 1 }, { id: 'release-b', projectId: 2 }] : []
    await page.route('**/backend/courses/12/r19/publications', route => route.fulfill(ok({ classes, releases,
      active: [{ classId: 21, releaseId: 'release-a' }, { classId: 22, releaseId: 'release-b' }], history: {} })))
    await page.route('**/backend/api/preparations/1/**', route => {
      const req = route.request(), path = new URL(req.url()).pathname.split('/').pop()
      if (req.method() !== 'GET') writes.push(path)
      if (path === 'generate-questions') stage = 'QUESTION_REVIEW'
      if (path === 'application') return route.fulfill(ok({ courseId: 12, chapters: outline.chapters,
        existingLessons: [], classes, releases, blockers }))
      if (path === 'apply-preview') return route.fulfill(ok({ classIds: req.postDataJSON().classIds, lessons }))
      if (path === 'l1' || path === 'l2') return route.fulfill(ok({ reviewed: !blockers.length, snapshot: {
        revision: 1, draft: { title: '课时', sections: [] } }, components: [], limits: {}, initialOutputs: {} }))
      return route.fulfill(ok(current()))
    })
  })
  await expect(page.getByRole('heading', { name: '审核课时内容' })).toBeVisible()
  return writes
}

test('R19 pipeline skips disabled questions and previews only after the final step', async ({ page }) => {
  const writes = await openInteractiveSteps(page)
  await expect(page.getByTestId('r19-publication-launch')).toHaveCount(0)
  await expect(page.getByRole('button', { name: '章节题目', exact: true })).toBeDisabled()
  await page.getByRole('button', { name: '下一步：检查与发布' }).click()
  await expect(page.getByRole('button', { name: '检查与发布', exact: true })).toHaveAttribute('aria-current', 'step')
  await expect(page.getByRole('heading', { name: '互动课件应用与发布' })).toBeVisible()
  expect(writes).toEqual([])
  await page.getByRole('button', { name: '返回互动课时' }).click()
  await page.getByRole('button', { name: '下一步：检查与发布' }).click()
  await page.getByText('应用并发布到选定班级', { exact: true }).click()
  await page.getByText('演示班', { exact: true }).click()
  await page.getByRole('button', { name: '预览应用' }).click()
  await expect(page.getByTestId('r19-publication-preview')).toContainText('演示班')
  expect(writes).toEqual(['apply-preview'])
})

test('R19 pipeline saves optional questions and uses the interactive publication check', async ({ page }) => {
  const writes = await openInteractiveSteps(page, { includeQuestions: true })
  await page.getByRole('button', { name: '下一步：生成章节题目' }).click({ timeout: 5000 })
  await expect(page.getByRole('heading', { name: '审核章节题目' })).toBeVisible()
  await page.getByRole('button', { name: '下一步：检查与发布' }).click()
  await expect(page.getByRole('button', { name: '预览应用' })).toBeEnabled()
  expect(writes).toEqual(['generate-questions', 'questions'])
  await page.getByRole('button', { name: '返回章节题目' }).click()
  await page.getByRole('button', { name: '返回课时' }).click()
  await page.getByRole('button', { name: '下一步：审核章节题目' }).click()
  await expect(page.getByRole('heading', { name: '审核章节题目' })).toBeVisible()
  expect(writes).toEqual(['generate-questions', 'questions'])
})

test('R19 pipeline shows the pending lesson and prevents applying unreviewed drafts', async ({ page }) => {
  const writes = await openInteractiveSteps(page, { blockers: ['请处理并审核课时「图灵测试」'] })
  await page.getByRole('button', { name: '下一步：检查与发布' }).click({ timeout: 5000 })
  await expect(page.getByText('请处理并审核课时「图灵测试」')).toBeVisible()
  await expect(page.getByRole('button', { name: '预览应用' })).toBeDisabled()
  await page.getByRole('button', { name: '返回互动课时' }).click()
  await expect(page.getByRole('heading', { name: '审核课时内容' })).toBeVisible()
  expect(writes).toEqual([])
})

test('R19 pipeline keeps failed lessons in the repair step', async ({ page }) => {
  await openInteractiveSteps(page, { failed: true })
  await expect(page.getByRole('button', { name: '下一步：检查与发布' })).toBeDisabled({ timeout: 3000 })
  await expect(page.getByRole('button', { name: '检查与发布', exact: true })).toBeDisabled()
  await expect(page.getByTestId('fill-missing-lessons')).toBeEnabled()
})

test('R19 pipeline identifies only classes already using a release from this project', async ({ page }) => {
  const writes = await openInteractiveSteps(page, { published: true })
  await page.getByRole('button', { name: '下一步：检查与发布' }).click()
  const current = page.getByTestId('r19-active-classes')
  await expect(current).toContainText('演示班', { timeout: 2500 })
  await expect(current).not.toContainText('其他班')
  await expect(page.getByRole('checkbox', { name: '应用并发布到选定班级' })).not.toBeChecked()
  expect(writes).toEqual([])
})

test('R19 sample preview runs the shared parameter experiment without writing a draft', async ({ page }) => {
  const calls = await open(page, () => draft({ config: { targetCourseId: 12 } }), { courseId: 12, creationMode: true })
  const lesson = JSON.parse(readFileSync(new URL('../../ai-learning-backend/src/main/resources/learning-content/r19/examples/parameter-experiment.json', import.meta.url), 'utf8'))
  const limits = JSON.parse(readFileSync(new URL('../../ai-learning-backend/src/main/resources/learning-content/r19/limits.json', import.meta.url), 'utf8'))
  const initialOutputs = [
    { label: '参数轨迹 x', view: 'series', values: [-4, 2, -1] },
    { label: '损失 x²', view: 'series', values: [16, 4, 1] },
    { label: '第二次更新后的损失', view: 'value', values: [1] },
  ]
  let previewRequests = 0
  await page.route('**/backend/learning-content/r19/preview/parameter-experiment', route => {
    expect(route.request().method()).toBe('GET')
    previewRequests++
    return route.fulfill(ok({ lesson: { ...lesson, lessonReleaseId: 'preview-parameter-experiment' }, limits, initialOutputs }))
  })
  await page.getByTestId('r19-preview-launch').click()
  const preview = page.getByTestId('r19-preview-dialog')
  await expect(preview).toBeVisible()
  await expect(preview.getByText('读前提示', { exact: true })).toBeVisible()
  await expect(preview.getByText('学习小结', { exact: true })).toBeVisible()
  await expect(preview.getByTestId('r19-output-0')).toContainText(/[-−]4\D*2\D*[-−]1/)
  await expect(preview.getByTestId('r19-output-1')).toContainText(/16\D*4\D*1/)
  const origin = preview.getByTestId('r19-control-x0')
  const steppingKey = await origin.getAttribute('type') === 'range' ? 'ArrowRight' : 'ArrowUp'
  await origin.press(steppingKey)
  await origin.press(steppingKey)
  await expect(preview.getByTestId('r19-output-0')).toContainText(/[-−]2\D*1\D*[-−]0\.5/)
  await expect(preview.getByTestId('r19-output-1')).toContainText(/4\D*1\D*0\.25/)
  await page.setViewportSize({ width: 375, height: 812 })
  await expect.poll(async () => {
    const { x, width } = await preview.boundingBox() || { x: -1, width: Infinity }
    return x >= 0 && x + width <= 376
  }).toBe(true)
  await preview.getByTestId('r19-reset').click()
  await expect(preview.getByTestId('r19-output-0')).toContainText(/[-−]4\D*2\D*[-−]1/)
  await page.route(/\/parameterExperiment\.worker\.js(?:\?|$)/, route => route.fulfill({
    contentType: 'text/javascript',
    body: 'self.onmessage = () => {}',
  }))
  await origin.press(steppingKey)
  await expect(preview.getByTestId('r19-preview-fallback')).toContainText('本次计算超时')
  await expect(preview.getByText('学习小结', { exact: true })).toBeVisible()
  await preview.getByTestId('r19-reset').click()
  await expect(preview.getByTestId('r19-output-0')).toContainText(/[-−]4\D*2\D*[-−]1/)
  expect(previewRequests).toBe(1)
  expect(calls.filter(call => call.method !== 'GET')).toEqual([])
})

test('R19 sample switching shows spatial and relationship results without editing the draft', async ({ page }) => {
  const calls = await open(page, () => draft({ config: { targetCourseId: 12 } }), { courseId: 12, creationMode: true })
  const resource = name => JSON.parse(readFileSync(new URL(`../../ai-learning-backend/src/main/resources/learning-content/r19/${name}`, import.meta.url), 'utf8'))
  const limits = resource('limits.json')
  const reads = []
  await page.route('**/backend/learning-content/r19/preview/*', route => {
    const kind = new URL(route.request().url()).pathname.split('/').pop()
    reads.push(kind)
    return route.fulfill(ok({
      lesson: { ...resource(`examples/${kind}.json`), lessonReleaseId: `preview-${kind}` },
      limits,
      initialOutputs: [],
    }))
  })
  await page.getByTestId('r19-preview-launch').click()
  const preview = page.getByTestId('r19-preview-dialog')
  await preview.getByTestId('r19-sample-spatial-interaction').click()
  const x = preview.getByTestId('r19-spatial-x-p')
  const result = preview.getByTestId('r19-spatial-result')
  await expect(result).toContainText('A 类')
  const steppingKey = await x.getAttribute('type') === 'range' ? 'ArrowRight' : 'ArrowUp'
  await x.press(steppingKey)
  await expect(result).toContainText('边界')
  await x.press(steppingKey)
  await expect(result).toContainText('B 类')
  await preview.getByTestId('r19-spatial-reset').click()
  await expect(result).toContainText('A 类')
  await preview.getByTestId('r19-sample-relationship-structure').click()
  await preview.getByTestId('r19-relationship-node-book').press('Enter')
  await preview.getByTestId('r19-relationship-node-chapter').press('Enter')
  await preview.getByTestId('r19-relationship-edge-chapter-section').press('Enter')
  const edge = preview.getByTestId('r19-relationship-result')
  await expect(edge).toContainText('包含小节')
  await expect(edge).toContainText('第一章')
  await expect(edge).toContainText('第一节')
  await expect(preview.getByText('学习小结', { exact: true })).toBeVisible()
  await page.setViewportSize({ width: 375, height: 812 })
  await expect.poll(async () => {
    const { x, width } = await preview.boundingBox() || { x: -1, width: Infinity }
    return x >= 0 && x + width <= 376
  }).toBe(true)
  expect(reads).toEqual(['parameter-experiment', 'spatial-interaction', 'relationship-structure'])
  expect(calls.filter(call => call.method !== 'GET')).toEqual([])
})

test('course creation keeps question settings and the complete draft defaults without the delivery card', async ({ page }) => {
  const calls = await open(page, () => draft({ config: { targetCourseId: 12, audience: '本科生' } }), { courseId: 12, creationMode: true })
  await expect(page.getByTestId('generation-options')).toHaveCount(0)
  await expect(page.getByRole('heading', { name: '题目生成设置' })).toBeVisible()
  await page.getByRole('button', { name: '保存并生成完整草稿' }).click()
  await expect.poll(() => calls.filter(call => call.path.endsWith('/generate-all')).length).toBe(1)
  expect(calls.find(call => call.path.endsWith('/config'))?.body).toMatchObject({ includeQuestions: true, generationMode: 'CONTINUOUS' })
})

test('each preparation step opens independently without generating or applying incomplete content', async ({ page }) => {
  const calls = await open(page, () => draft({ config: { targetCourseId: 12, audience: '本科生' } }), { courseId: 12, creationMode: true })
  const steps = page.getByRole('navigation', { name: '备课步骤' })
  const outlineStep = steps.getByRole('button', { name: '章节骨架', exact: true })
  await outlineStep.getByText('2', { exact: true }).click()
  await expect(outlineStep).toHaveAttribute('aria-current', 'step')
  await expect(page.getByText('尚未生成章节骨架')).toBeVisible()
  await expect(page.getByRole('button', { name: '确认骨架并生成课时' })).toBeDisabled()
  await steps.getByText('课时内容', { exact: true }).click()
  await expect(page.getByText('尚未生成课时内容')).toBeVisible()
  await steps.getByRole('button', { name: '章节题目', exact: true }).press('Enter')
  await expect(page.getByText('尚未生成题目')).toBeVisible()
  await expect(steps.getByRole('button', { name: '生成完成', exact: true })).toBeDisabled()
  await expect(page.getByRole('button', { name: '预览并应用到课程' })).toHaveCount(0)
  await steps.getByRole('button', { name: '生成设置', exact: true }).click()
  await expect(page.getByRole('textbox', { name: '教学目标' })).toBeVisible()
  expect(calls.filter(call => call.method !== 'GET')).toEqual([])
})

test('generation progress leaves the manually opened preparation panel in view', async ({ page }) => {
  let current = draft({ currentStage: 'OUTLINE_REVIEW', generationStatus: 'RUNNING', outline })
  const calls = await open(page, () => current)
  const steps = page.getByRole('navigation', { name: '备课步骤' })
  const questionsStep = steps.getByRole('button', { name: '章节题目', exact: true })
  await questionsStep.click()
  await expect(page.getByText('尚未生成题目')).toBeVisible()
  const reads = calls.filter(call => call.path === '/api/preparations/1').length
  const lessons = outline.chapters[0].lessons.map(lesson => ({ ...lesson, contentMd: '# 草稿正文', status: 'GENERATED' }))
  current = { ...current, currentStage: 'LESSON_REVIEW', generationStatus: 'SUCCEEDED', lessons }
  await expect.poll(() => calls.filter(call => call.path === '/api/preparations/1').length).toBeGreaterThan(reads)
  await expect(page.getByText('可以离开页面，生成进度会保存在草稿中。')).toHaveCount(0)
  await expect(questionsStep).toHaveAttribute('aria-current', 'step')
  await expect(page.getByText('尚未生成题目')).toBeVisible()
  await steps.getByRole('button', { name: '课时内容', exact: true }).click()
  await expect(page.locator('.markdown-editor .cm-content')).toHaveText('# 草稿正文')
  expect(calls.filter(call => call.method !== 'GET')).toEqual([])
})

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

test('partially generated lessons with null content remain navigable through polling and completion', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  const lessons = Array.from({ length: 18 }, (_, index) => ({
    lessonKey: `l${index + 1}`, chapterKey: 'c1', title: `课时 ${index + 1}`, durationMinutes: 45,
    contentMd: index === 0 ? '# 已生成正文' : null, status: index === 0 ? 'GENERATED' : 'PENDING',
  }))
  let current = draft({ currentStage: 'LESSON_REVIEW', generationStatus: 'RUNNING', outline, lessons })
  const calls = await open(page, () => current)
  const editor = page.locator('.markdown-editor .cm-content')
  await expect(editor).toHaveCount(1)
  await expect(editor).toHaveText('# 已生成正文')
  await expect(editor).toHaveAttribute('aria-readonly', 'true')
  await editor.click()
  await editor.press('x')
  await expect(editor).toHaveText('# 已生成正文')
  await page.getByRole('tab', { name: '⚠ 课时 2', exact: true }).click()
  await expect(editor).toHaveText('')
  const reads = calls.filter(call => call.path === '/api/preparations/1').length
  await expect.poll(() => calls.filter(call => call.path === '/api/preparations/1').length).toBeGreaterThan(reads)
  await expect(page.getByRole('tab', { name: '⚠ 课时 2', exact: true })).toHaveAttribute('aria-selected', 'true')
  expect(calls.filter(call => call.method === 'PUT')).toHaveLength(0)

  current = { ...current, generationStatus: 'SUCCEEDED' }
  await expect(editor).toBeEditable()
  await editor.fill('人工补充课时正文')
  await expect.poll(() => calls.findLast(call => call.path === '/api/preparations/1/lessons')?.body?.[1]?.contentMd).toBe('人工补充课时正文')
  await page.getByRole('button', { name: '返回骨架', exact: true }).click()
  await expect(page.getByRole('button', { name: '返回配置', exact: true })).toBeVisible()
  await page.getByRole('button', { name: '返回配置', exact: true }).click()
  await expect(page.getByRole('button', { name: /保存并生成完整草稿/ })).toBeVisible()
  expect(errors).toEqual([])
})

test('a locally restored legacy lesson with null content can be edited and saved', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await page.addInitScript(() => {
    localStorage.setItem('eduloop:preparation:1:LESSON_REVIEW', JSON.stringify({ at: Date.now(), value: [
      { lessonKey: 'l1', title: '恢复的课时', contentMd: null, status: 'FAILED' },
    ] }))
  })
  const calls = await open(page, () => draft({ currentStage: 'LESSON_REVIEW', outline, lessons: [
    { lessonKey: 'l1', title: '服务器课时', contentMd: '已有正文', status: 'GENERATED' },
  ] }))
  const editor = page.locator('.markdown-editor .cm-content')
  await expect(page.getByPlaceholder('课时名称')).toHaveValue('恢复的课时')
  await expect(editor).toHaveText('')
  await editor.fill('恢复后编辑')
  await expect.poll(() => calls.findLast(call => call.path === '/api/preparations/1/lessons')?.body?.[0]?.contentMd).toBe('恢复后编辑')
  expect(errors).toEqual([])
})

test('outline generation allows viewing while keeping unsavable edits disabled', async ({ page }) => {
  const calls = await open(page, () => draft({ currentStage: 'OUTLINE_REVIEW', generationStatus: 'RUNNING', outline }))
  await expect(page.getByPlaceholder('章节名称')).toBeDisabled()
  await expect(page.getByPlaceholder('课时名称').first()).toBeDisabled()
  await expect(page.getByRole('button', { name: '添加章节', exact: true })).toBeDisabled()
  await expect(page.getByRole('button', { name: '确认骨架并生成课时', exact: true })).toBeDisabled()
  await expect(page.getByRole('button', { name: '返回配置', exact: true })).toBeEnabled()
  expect(calls.filter(call => call.method === 'PUT')).toHaveLength(0)
})
