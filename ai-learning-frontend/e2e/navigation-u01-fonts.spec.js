import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'
import { setup } from './helpers/interactive-lesson-fixtures.js'

// CSS font-family alone doesn't tell us whether Chrome actually used those Chinese glyphs.
async function checkGlyphs(page, selector, mathSymbols = 0) {
  const target = page.locator(selector).first()
  await expect(target).toBeVisible()
  await target.evaluate(() => document.fonts.ready)
  const session = await page.context().newCDPSession(page)
  try {
    await session.send('DOM.enable')
    await session.send('CSS.enable')
    const { root } = await session.send('DOM.getDocument')
    let { nodeId } = await session.send('DOM.querySelector', { nodeId: root.nodeId, selector })
    if (await target.evaluate(el => el instanceof HTMLTextAreaElement)) {
      // Chrome renders native textarea text in the user-agent shadow tree.
      const { node } = await session.send('DOM.describeNode', { nodeId, depth: -1, pierce: true })
      const findText = el => el.nodeType === 3 && el.nodeValue ? el : el.children?.map(findText).find(Boolean)
      const text = findText(node.shadowRoots[0])
      const { nodeIds } = await session.send('DOM.pushNodesByBackendIdsToFrontend', { backendNodeIds: [text.backendNodeId] })
      nodeId = nodeIds[0]
    }
    const { fonts } = await session.send('CSS.getPlatformFontsForNode', { nodeId })
    await test.info().attach(selector, {
      body: JSON.stringify({ fonts, weight: await target.evaluate(el => getComputedStyle(el).fontWeight) }),
      contentType: 'application/json',
    })
    expect(fonts.some(font => /Noto Sans SC/i.test(font.familyName) && font.glyphCount > 0)).toBe(true)
    expect(fonts.filter(font => !font.isCustomFont || !/Noto Sans SC|KaTeX_Math/i.test(font.familyName))).toEqual([])
    const math = fonts.filter(font => /KaTeX_Math/i.test(font.familyName))
    expect(math.reduce((count, font) => count + font.glyphCount, 0)).toBe(mathSymbols)
  } finally {
    await session.detach()
  }
}

test('U01 卷库使用本地汉字分片，普通桌面列表保持 26/15/13 与 56 像素行高', async ({ page }) => {
  await page.setViewportSize({ width: 1366, height: 768 })
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const fonts = new Set()
  page.on('response', response => {
    if (response.request().resourceType() === 'font') fonts.add(response.url())
  })
  await page.goto('/papers?courseId=5')
  await expect(page.getByText('验收试卷名称', { exact: false }).first()).toBeVisible()
  await page.reload()
  await expect(page.getByText('验收试卷名称', { exact: false }).first()).toBeVisible()
  await expect.soft(page.locator('body')).toHaveCSS('background-color', 'rgb(255, 255, 255)', { timeout: 1500 })
  const title = page.locator('.workspace-page-header h1')
  await expect.soft(title).toHaveCSS('font-size', '26px', { timeout: 1500 })
  const row = page.locator('.el-table__row').first()
  await expect.soft(row).toHaveCSS('font-size', '15px', { timeout: 1500 })
  await expect.soft(page.locator('th.el-table__cell').first()).toHaveCSS('font-size', '13px')
  expect.soft((await row.boundingBox()).height).toBeCloseTo(56, 0)
  await checkGlyphs(page, '.workspace-page-header h1')
  await checkGlyphs(page, 'th.el-table__cell .cell')
  await checkGlyphs(page, '.el-table__row .paper-name')
  const slices = [...fonts].filter(url => url.includes('noto-sans-sc'))
  expect(slices.length).toBeGreaterThan(0)
  expect(slices.every(url => new URL(url).origin === new URL(page.url()).origin)).toBe(true)
  await page.setViewportSize({ width: 375, height: 812 })
  await expect(title).toHaveCSS('font-size', '22px')
  expect(unexpected).toEqual([])
})

test('U01 阅读页标题、正文与课时标记层级清晰，打开工具前无提交', async ({ page }) => {
  await page.setViewportSize({ width: 1366, height: 768 })
  const state = await setup(page)
  await page.goto('/course-learn/5?classId=7&lessonId=42')
  await expect(page.getByTestId('r19-student-lesson')).toBeVisible()
  await expect.soft(page.locator('.lesson-header h1')).toHaveCSS('font-size', '30px', { timeout: 1500 })
  await expect.soft(page.locator('.lesson-context')).toHaveCSS('font-size', '14px', { timeout: 1500 })
  await expect.soft(page.locator('.lesson-blocks .reading').first()).toHaveCSS('font-size', '16px', { timeout: 1500 })
  await checkGlyphs(page, '.lesson-header h1')
  await checkGlyphs(page, '.lesson-blocks .reading p', 1) // α is a math glyph outside Noto Sans SC.
  for (const width of [641, 640]) {
    await page.setViewportSize({ width, height: 812 })
    await expect(page.locator('.lesson-header h1')).toHaveCSS('font-size', width > 640 ? '30px' : '24px')
  }
  await page.setViewportSize({ width: 375, height: 812 })
  await expect(page.locator('.lesson-header h1')).toBeInViewport()
  await expect(page.locator('.lesson-header h1')).toHaveCSS('font-size', '24px')
  // Exercise the same title element with a long, mixed-script heading.
  await page.locator('.lesson-header h1').evaluate(el => {
    el.textContent = '第十二课时　梯度下降与学习率超参数对比 ' + 'GradientDescent'.repeat(5)
  })
  await checkGlyphs(page, '.lesson-header h1')
  expect(await page.locator('.lesson-header h1').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  expect(state.events).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('U01 笔记编辑器的中文提示使用本地字体，不触发笔记保存', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 })
  const state = await setup(page)
  await page.goto('/course-learn/5?classId=7&lessonId=42')
  await page.getByRole('tab', { name: '笔记', exact: true }).click()
  await checkGlyphs(page, '.note-editor .cm-placeholder')
  expect(state.notes).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('U01 暗色手机弹窗、输入与表单校验不回退系统中文字体', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 })
  const unexpected = await installTeacherFixtures(page, 'teacher', 'dark', true)
  await page.goto('/questions?courseId=5')
  await page.getByRole('button', { name: '新建题目', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '新建题目' })
  await expect(dialog).toBeVisible()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await checkGlyphs(page, '.el-dialog__title')
  const remove = dialog.getByRole('button', { name: '删除', exact: true }).first()
  const contrast = await remove.evaluate(button => {
    const { color, backgroundColor } = getComputedStyle(button)
    const luminance = rgb => {
      const [r, g, b] = rgb.match(/\d+/g).slice(0, 3).map(channel => Number(channel) / 255)
        .map(c => c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4)
      return .2126 * r + .7152 * g + .0722 * b
    }
    const [a, b] = [color, backgroundColor].map(luminance).sort((x, y) => x - y)
    return (b + .05) / (a + .05)
  })
  expect(contrast).toBeGreaterThanOrEqual(4.5)
  const question = dialog.locator('textarea').first()
  await expect(question).toHaveCSS('font-family', /Noto Sans SC/)
  await question.fill('请写出导数的定义。')
  await checkGlyphs(page, '.el-dialog textarea')
  await question.clear()
  await dialog.getByRole('button', { name: /保存|确定/ }).click()
  await checkGlyphs(page, '.el-dialog .el-form-item__error')
  expect(await dialog.locator('.el-dialog').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  expect(unexpected).toEqual([])
})

test('U01 登录页在仅允许本地网络的环境下重载并显示校验错误', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 720 })
  const unexpected = await installRouteFixtures(page, null)
  await page.goto('/login')
  await page.reload()
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await checkGlyphs(page, '.el-form-item__error')
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  expect(unexpected).toEqual([])
})

async function observeCanvas(page, labels) {
  await page.addInitScript(labels => {
    window.firstDraw = {}
    // Cytoscape caches text on offscreen canvases before drawing the network.
    for (const api of [CanvasRenderingContext2D, window.OffscreenCanvasRenderingContext2D].filter(Boolean)) {
      const fill = api.prototype.fillText
      api.prototype.fillText = function (text, ...args) {
        if (labels.includes(text)) window.firstDraw[text] ??= { font: this.font, ready: document.fonts.check(this.font, text) }
        return fill.call(this, text, ...args)
      }
    }
  }, labels)
  return async () => {
    await expect.poll(() => page.evaluate(() => Object.keys(window.firstDraw).length)).toBe(labels.length)
    const firstDraw = await page.evaluate(() => window.firstDraw)
    await test.info().attach('画布首次绘制', { body: JSON.stringify(firstDraw), contentType: 'application/json' })
    for (const name of labels) {
      expect(firstDraw[name]).toEqual({ font: expect.stringMatching(/Noto Sans SC/), ready: true })
    }
  }
}

test('U01 成绩图例绘制时使用已加载的本地中文字体', async ({ page }) => {
  const unexpected = await installRouteFixtures(page, 'student')
  await page.route(/\/api\/(homework-)?submissions\?/, route => route.fulfill({ json: {
    code: '200', data: { records: [{ id: 4, examName: '课堂练习', status: 2, fullScore: 100,
      classAvgScore: 75, totalScore: 90, submittedAt: '2026-05-05' }] },
  } }))
  const checkCanvas = await observeCanvas(page, ['班级平均', '我的成绩'])
  await page.goto('/my-grades')
  await expect(page.locator('#compare-heading')).toBeVisible()
  await checkCanvas()
  expect(unexpected).toEqual([])
})

test('U01 知识图谱首次绘制时节点与关系均使用本地中文字体', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  const unexpected = await installTeacherFixtures(page, 'teacher', 'dark', true)
  const course = { id: 5, teacherId: 2, title: '人工智能基础', status: 1, setupStage: 'COMPLETED' }
  const graph = {
    courseId: 5, title: course.title, status: 'READY', canManage: true, storage: 'NEO4J',
    nodes: [{ id: 'gd', label: '梯度下降', type: 'ALGORITHM' }, { id: 'loss', label: '损失函数', type: 'METRIC' }],
    relations: [{ id: 'r1', source: 'gd', target: 'loss', label: '优化' }],
  }
  const mock = data => route => route.fulfill({ json: { code: '200', data } })
  await page.route('**/backend/courses/5', mock(course))
  await page.route('**/backend/courses/5/setup', mock(course))
  await page.route('**/backend/api/courses/5/knowledge-graph/scope-options*', mock({ chapters: [], documents: [] }))
  await page.route('**/backend/api/courses/5/knowledge-graph*', mock(graph))
  const checkCanvas = await observeCanvas(page, ['梯度下降', '损失函数', '优化'])
  await page.goto('/courses/5?tab=materials&material=graph')
  await page.getByTestId('graph-stage').scrollIntoViewIfNeeded()
  await checkCanvas()
  expect(unexpected).toEqual([])
})
