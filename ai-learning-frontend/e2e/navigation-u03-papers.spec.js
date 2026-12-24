import { selectLibrary } from './helpers/library-navigation.js'
import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

const exam = '/api/papers'
const homework = '/api/homework-papers'
const button = (scope, name) => scope.getByRole('button', { name, exact: true })
const row = (page, name) => page.getByRole('row').filter({ hasText: name }).first()
const longName = '机器学习基础与应用期末综合练习'.repeat(5)
function papers(kind) {
  const draft = { id: 12, courseId: 5, teacherId: 2, name: kind === exam ? '期中补考' : '第一周练习',
    totalScore: 80, durationMinutes: 55, status: 'DRAFT', snapshotStatus: 'DRAFT',
    paperQuestions: [{ id: 31, questionId: 11, questionType: 'SHORT_ANSWER', questionContent: '什么是过拟合？', score: 80 }] }
  const frozen = { ...draft, status: 'PUBLISHED', snapshotStatus: 'FROZEN', id: 13, name: '模型评估', sourcePaperId: 3 }
  return [draft, frozen, { ...frozen, id: 14, name: '往届试题', status: 'ARCHIVED' },
    { ...frozen, id: 15, name: '旧版测验', snapshotStatus: 'REVIEW_REQUIRED', snapshotMessage: '请核对历史分值' },
    { ...draft, id: 16, name: longName }]
}

async function setup(page, { role = 'teacher', theme = 'light', warnings = [], many = false } = {}) {
  const unexpected = await installTeacherFixtures(page, role, theme, true)
  const reads = [], writes = [], checks = []
  const sets = { [exam]: papers(exam), [homework]: papers(homework) }
  if (many) for (let i = 5; i < 12; ++i) sets[exam].push({ ...sets[exam][0], id: 12 + i, name: '期中考卷 ' + i })
  await page.route('**/backend/**', async route => {
    const req = route.request(), url = new URL(req.url())
    const path = url.pathname.slice('/backend'.length), params = Object.fromEntries(url.searchParams)
    const ok = data => route.fulfill({ json: { code: '200', data } })
    if (path === '/api/questions') return ok([{ id: 11, content: '什么是过拟合？', type: 'SHORT_ANSWER' }])
    const base = Object.keys(sets).find(key => path === key || path.startsWith(key + '/'))
    if (!base) return route.fallback()
    const items = sets[base]
    if (path === base && req.method() === 'GET') {
      reads.push({ path, params })
      return ok(items.filter(item => !params.keyword || item.name.includes(params.keyword)))
    }
    const item = items.find(p => path.startsWith(base + '/' + p.id))
    if (item && req.method() === 'GET') return ok(item)
    if (path === base + '/preflight') {
      checks.push(req.postDataJSON())
      return ok({ warnings })
    }
    if (req.method() !== 'GET') {
      const data = req.postData() ? req.postDataJSON() : null
      writes.push({ path, data, method: req.method() })
      if (item && req.method() === 'DELETE') items.splice(items.indexOf(item), 1)
      if (item && (path.endsWith('/publish') || data?.status === 'PUBLISHED')) {
        Object.assign(item, { status: 'PUBLISHED', snapshotStatus: 'FROZEN' })
      }
      return ok(item || {})
    }
    return route.fallback()
  })
  return { unexpected, reads, writes, checks, sets }
}

test('空卷库、课程暂无卷和关键词无匹配分别提示，重试保留当前课程', async ({ page }) => {
  const { sets, reads, unexpected } = await setup(page)
  sets[exam].length = 0
  await page.goto('/papers')
  const list = page.locator('.paper-list')
  await expect(list.getByText('暂无考试卷', { exact: true })).toBeVisible()
  await list.getByRole('combobox', { name: '课程' }).press('Enter')
  await page.getByRole('option', { name: '浏览器测试课程' }).click()
  await button(list, '查询').click()
  await expect(list).toContainText('本课程暂无考试卷')
  await list.getByPlaceholder('请输入考试卷名称').fill('无匹配')
  await list.getByPlaceholder('请输入考试卷名称').press('Enter')
  await expect(list).toContainText('没有符合筛选条件的考试卷')
  await button(list,'清除关键词').click()
  await expect(list).toContainText('本课程暂无考试卷')
  expect(reads.at(-1).params).toMatchObject({ courseId: '5' })
  expect(unexpected).toEqual([])
})

test('删除最后一页的唯一草稿后回到有效页，取消不删除', async ({ page }) => {
  const { sets, writes } = await setup(page, { many: true })
  sets[exam].pop()
  await page.goto('/papers?courseId=5')
  await page.locator('.paper-list .btn-next').click()
  const last = row(page, '期中考卷 10')
  await button(last, '删除').click()
  const prompt = page.locator('.el-message-box')
  await expect(prompt).toContainText('期中考卷 10')
  await button(prompt, '取消').click()
  await expect(prompt).toBeHidden()
  expect(writes).toEqual([])
  await button(last, '删除').click()
  await button(prompt, '确定').click()
  await expect(row(page, '期中补考')).toBeVisible()
  await expect(page.locator('.paper-list .el-pagination')).toHaveCount(0)
  expect(writes).toEqual([{ method: 'DELETE', path: exam + '/22', data: null }])
})

test('作业卷草稿保存保留组卷警告，取消后不写入', async ({ page }) => {
  const { checks, writes } = await setup(page, { warnings: ['TOTAL_NOT_100'] })
  await page.goto('/homework-papers?courseId=5')
  await button(row(page, '第一周练习'), '编辑').click()
  const edit = page.getByRole('dialog', { name: '编辑作业卷' })
  await button(edit, '下一步').click()
  await button(edit, '下一步').click()
  await button(edit, '保存').click()
  const check = page.getByRole('dialog', { name: '组卷检查' })
  await expect(check).toContainText('80 分')
  await expect(check).not.toContainText('确认启用')
  await button(check, '返回修改').click()
  expect(writes).toEqual([])
  await button(edit, '保存').click()
  await button(check, '忽略问题并保存').click()
  await expect(edit).toBeHidden()
  expect(checks).toHaveLength(2)
  expect(writes).toHaveLength(1)
  expect(writes[0]).toMatchObject({ path: homework + '/12', data: { status: 'DRAFT', ignoreWarnings: true } })
})

test('离开卷库后迟到的预检不得提交到另一卷库', async ({ page }) => {
  const { writes } = await setup(page)
  let release
  const gate = new Promise(resolve => { release = resolve })
  await page.route('**/backend/api/homework-papers/preflight', async route => { await gate; await route.fallback() })
  await page.goto('/papers?courseId=5')
  await selectLibrary(page, '作业卷管理')
  await button(row(page, '第一周练习'), '编辑').click()
  const edit = page.getByRole('dialog', { name: '编辑作业卷' })
  await button(edit, '下一步').click()
  await button(edit, '下一步').click()
  const pending = page.waitForRequest('**/backend/api/homework-papers/preflight')
  await button(edit, '保存').click()
  await pending
  await page.goBack()
  await expect(row(page, '期中补考')).toBeVisible()
  const finished = page.waitForResponse('**/backend/api/homework-papers/preflight')
  release()
  await finished
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect(writes).toEqual([])
})

test('卷库导出保留课程和关键词，失败时提示并可重试', async ({ page }) => {
  const { writes } = await setup(page)
  const exports = []
  await page.route('**/backend/api/imports/homework-papers/export*', route => {
    const url = new URL(route.request().url())
    exports.push(Object.fromEntries(url.searchParams))
    if (exports.length === 1) return route.fulfill({ status: 503, body: '' })
    return route.fulfill({ body: 'mock', contentType: 'text/csv' })
  })
  await page.goto('/homework-papers?courseId=5')
  const list = page.locator('.paper-list')
  await list.getByPlaceholder('请输入作业卷名称').fill('第一周')
  await button(list, '查询').click()
  await expect(row(page, '旧版测验')).toBeHidden()
  await button(list, '更多').click()
  await page.getByRole('menuitem', { name: /Excel/ }).click()
  await expect(page.getByText(/导出失败/)).toBeVisible()
  await button(list, '更多').click()
  const download = page.waitForEvent('download')
  await page.getByRole('menuitem', { name: /CSV/ }).click()
  expect((await download).suggestedFilename()).toMatch(/作业卷_.*\.csv$/)
  expect(exports).toMatchObject(['xlsx', 'csv'].map(format => ({ courseId: '5', keyword: '第一周', format })))
  expect(writes).toEqual([])
})

test('手机端通过作业卷操作面板启用，取消和重试均可用', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 740 })
  const { writes } = await setup(page)
  await page.goto('/homework-papers?courseId=5')
  const target = row(page, '第一周练习')
  const confirm = page.getByRole('dialog', { name: '启用作业卷' })
  for (const action of ['取消', '确认启用']) {
    await button(target, '第一周练习 的操作').click()
    await button(page.locator('.row-action-sheet'), '启用').click()
    await expect(confirm).toBeVisible()
    await expect(page.locator('.row-action-sheet:visible')).toHaveCount(0)
    await button(confirm, action).click()
    await expect(confirm).toBeHidden()
    expect(writes).toHaveLength(action === '取消' ? 0 : 1)
  }
  await expect(target).toContainText('启用')
  expect(writes[0].path).toBe(homework + '/12/publish')
})

test('窄屏创建作业卷，题目分值及操作无需横向滚动，明确确认后启用', async ({ page }, info) => {
  const warnings = []
  page.on('console', message => {
    if (message.type() === 'warning' && /ElRadio|ElCheckbox|label act as value/i.test(message.text())) warnings.push(message.text())
  })
  await page.setViewportSize({ width: 320, height: 740 })
  const { writes, checks } = await setup(page)
  await page.goto('/homework-papers?courseId=5')
  const list = page.locator('.paper-list')
  await expect(row(page,'第一周练习')).toBeVisible()
  await button(list, '创建作业卷').click()
  const edit = page.getByRole('dialog', { name: '创建作业卷' })
  await edit.getByRole('textbox', { name: '作业卷名称' }).fill('计算方法练习')
  await edit.getByText('启用', { exact: true }).click()
  await button(edit, '下一步').click()
  await edit.getByText('什么是过拟合？', { exact: true }).click()
  await edit.getByRole('spinbutton').fill('100')
  await edit.getByRole('spinbutton').blur()
  await page.screenshot({ path: info.outputPath('mobile-create.png'), animations: 'disabled' })
  for (const wrap of await edit.locator('.el-table__body-wrapper .el-scrollbar__wrap').all()) {
    expect(await wrap.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
  }
  await button(edit, '下一步').click()
  await button(edit, '保存并启用').click()
  const confirm = page.getByRole('dialog', { name: '启用作业卷' })
  await expect(confirm).toContainText('计算方法练习')
  await expect(confirm).toContainText('100 分')
  expect(writes).toEqual([])
  await button(confirm, '确认启用').click()
  await expect(edit).toBeHidden()
  expect(checks).toHaveLength(1)
  expect(writes).toHaveLength(1)
  expect(writes[0]).toMatchObject({ method: 'POST', path: homework, data: { status: 'PUBLISHED', name: '计算方法练习', questions: [{ questionId: 11, score: 100 }] } })
  expect(warnings).toEqual([])
})

test('双卷库切换保留有效课程、清除筛选分页并丢弃迟到的编辑响应', async ({ page }) => {
  const { reads, unexpected } = await setup(page, { many: true })
  await page.goto('/papers?courseId=5')
  await expect(row(page, '期中补考')).toBeVisible()
  await page.getByPlaceholder('请输入考试卷名称').fill('期中')
  await button(page, '查询').click()
  await expect(row(page, '模型评估')).toBeHidden()
  await page.getByPlaceholder('请输入考试卷名称').fill('')
  await button(page, '查询').click()
  await page.locator('.paper-list .btn-next').click()
  await expect(row(page, '期中考卷 11')).toBeVisible()
  await page.getByPlaceholder('请输入考试卷名称').fill('不要带入另一库')
  let finish
  const gate = new Promise(resolve => { finish = resolve })
  await page.route('**/backend/api/papers/23', async route => { await gate; await route.fallback() })
  const pending = page.waitForRequest('**/backend/api/papers/23')
  await button(row(page, '期中考卷 11'), '编辑').click()
  await pending
  await selectLibrary(page, '作业卷管理')
  await expect(page).toHaveURL(/homework-papers\?courseId=5/)
  finish()
  await expect(row(page, '第一周练习')).toBeVisible()
  await expect(page.getByPlaceholder('请输入作业卷名称')).toHaveValue('')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect(reads.at(-1).params).toMatchObject({ courseId: '5' })
  expect(reads.at(-1).params.keyword).toBeUndefined()
  await page.goBack()
  await expect(row(page, '期中补考')).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: '考试卷管理' })).toBeVisible()
  expect(unexpected).toEqual([])
})

for (const [path, title] of [['papers', '期中补考'], ['homework-papers', '第一周练习']]) {
  test(path + ' 行内启用明确冻结后果，取消零写入，连续确认只提交一次', async ({ page }) => {
    const { writes } = await setup(page)
    await page.goto('/' + path + '?courseId=5')
    await expect(button(page, path === 'papers' ? '创建考试卷' : '创建作业卷')).toBeVisible()
    const target = row(page, title)
    await button(target, '启用').click()
    const confirm = page.getByRole('dialog', { name: /启用/ })
    await expect(confirm).toContainText(title)
    await expect(confirm).toContainText('浏览器测试课程')
    await expect(confirm).toContainText(/题目.*分值.*固定|冻结.*题目.*分值/)
    await button(confirm, '取消').click()
    await expect(confirm).toBeHidden()
    expect(writes).toEqual([])
    await button(target, '启用').click()
    await button(confirm, '确认启用').evaluate(node => { node.click(); node.click() })
    await expect(button(target, '查看')).toBeVisible()
    await expect(button(target, '编辑')).toHaveCount(0)
    expect(writes.map(w => w.path)).toEqual(['/api/' + path + '/12/publish'])
  })
}

for (const warn of [false, true]) {
  test('组卷启用只需一次确认，' + (warn ? '并入预检警告' : '无警告时同样确认'), async ({ page }) => {
    const { writes, checks } = await setup(page, { warnings: warn ? [{ message: '总分偏低，请核对' }] : [] })
    await page.goto('/papers?courseId=5')
    await button(row(page, '期中补考'), '编辑').click()
    const edit = page.getByRole('dialog', { name: '编辑考试卷' })
    await edit.getByText('启用', { exact: true }).click()
    await button(edit, '下一步').click()
    await button(edit, '下一步').click()
    await button(edit, '保存并启用').click()
    const confirm = page.getByRole('dialog', { name: /启用/ })
    await expect(confirm).toContainText('期中补考')
    await expect(confirm).toContainText('80')
    if (warn) await expect(confirm).toContainText('总分偏低，请核对')
    await button(confirm, '取消').click()
    await expect(confirm).toBeHidden()
    expect(writes).toEqual([])
    await button(edit, '保存并启用').click()
    await button(confirm, '确认启用').click()
    await expect(page.getByRole('dialog')).toHaveCount(0)
    expect(checks).toHaveLength(2)
    expect(writes).toHaveLength(1)
    expect(writes[0]).toMatchObject({ path: exam + '/12', method: 'PUT', data: { status: 'PUBLISHED', ignoreWarnings: warn } })
  })
}

for (const [width, role, theme] of [[1366, 'teacher', 'light'], [768, 'admin', 'light'], [375, 'teacher', 'light'], [320, 'admin', 'dark']]) {
  test('卷库标题、版本、冻结状态和窄屏操作 ' + width, async ({ page }, info) => {
    await page.setViewportSize({ width, height: width > 720 ? 768 : 812 })
    const { writes } = await setup(page, { role, theme })
    await page.goto('/papers?courseId=5')
    const list = page.locator('.paper-list')
    await expect(list.getByRole('heading', { name: '考试卷管理' })).toBeVisible()
    if (role === 'admin') {
      await expect(list.getByRole('navigation', { name: '考试管理' }).getByRole('link')).toHaveText(['考试列表', '试卷管理'])
    }
    await expect(button(list, '更多')).toBeVisible()
    await expect(list.locator('.workspace-page-header button')).toHaveCount(2)
    await expect(list.locator('.el-pagination')).toHaveCount(0)
    const frozen = row(page, '模型评估')
    await expect(frozen.getByRole('cell').first()).toContainText('#13')
    await expect(frozen.getByRole('cell').first()).toContainText('#3')
    await expect(row(page, '往届试题')).toContainText('已归档')
    await expect(row(page, '旧版测验')).toContainText('待核对')
    await expect(row(page, longName)).toBeVisible()
    expect(await list.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
    expect(await list.locator('.el-table__body-wrapper .el-scrollbar__wrap').first().evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
    if (width > 720) {
      await expect(list.getByRole('heading')).toHaveCSS('font-size', '26px')
      await expect(frozen.getByText('模型评估', { exact: true })).toHaveCSS('font-size', '15px')
      expect((await list.locator('.filter-panel').boundingBox()).height).toBeLessThanOrEqual(44)
      if (width >= 1000) expect((await frozen.boundingBox()).height).toBeCloseTo(56, 0)
      await expect(button(row(page,'往届试题'), '另存新版')).toHaveCount(0)
      await expect(button(row(page,'旧版测验'), '另存新版')).toHaveCount(0)
    } else {
      await expect(frozen).toContainText('80 分')
      await expect(frozen).toContainText('55 分钟')
      await button(frozen, '模型评估 的操作').click()
      await expect(button(page.getByRole('dialog'), '另存新版')).toBeVisible()
      await page.keyboard.press('Escape')
      await expect(page.locator('.row-action-sheet:visible')).toHaveCount(0)
    }
    await page.screenshot({ path: info.outputPath('papers-' + width + '.png'), animations: 'disabled' })
    await button(list, '更多').click()
    await expect(page.getByRole('menuitem', { name: /导入/ })).toBeVisible()
    await expect(page.getByRole('menuitem', { name: /Excel/ })).toBeVisible()
    await expect(page.getByRole('menuitem', { name: /CSV/ })).toBeVisible()
    expect(writes).toEqual([])
  })
}
