import { selectLibrary } from './helpers/library-navigation.js'
import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

for (const width of [1366, 375, 320]) {
  test('题库紧凑筛选、顶部导航及课程范围 ' + width, async ({ page }, info) => {
    await page.setViewportSize({ width, height: 812 })
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
    await page.goto('/questions?courseId=5&classId=7&keyword=old')
    const bank = page.locator('.question-list')
    const tabs = bank.getByRole('navigation', { name: '题库与试卷' })
    await expect(bank.getByRole('heading', { name: '浏览器测试课程 · 题库' })).toBeVisible()
    await expect(tabs).toHaveCount(0)
    const filter = bank.getByRole('region', { name: '筛选题目' })
    await expect(filter.getByRole('textbox', { name: '关键词' })).toBeVisible()
    await expect(bank.getByRole('button', { name: '新建题目' })).toBeInViewport({ ratio: 1 })
    await expect(bank.getByRole('button', { name: 'AI 出题' })).toBeInViewport({ ratio: 1 })
    await expect(bank.getByRole('button', { name: '编辑', exact: true })).toBeInViewport({ ratio: 1 })
    await expect(bank.getByRole('button', { name: /更多操作/ })).toBeInViewport({ ratio: 1 })
    await expect(bank.getByText('验收题目内容')).toHaveCSS('font-size', '15px')
    if (width > 720) {
      await expect(bank.getByRole('heading')).toHaveCSS('font-size', '26px')
      expect((await filter.boundingBox()).height).toBeLessThanOrEqual(44)
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    await page.screenshot({ path: info.outputPath('question-list.png') })
    await filter.getByRole('combobox', { name: '题目类型' }).press('Enter')
    await expect(page.getByRole('option')).toHaveText(['单选题', '多选题', '判断题', '填空题', '简答题', '文件上传题'])
    await page.keyboard.press('Escape')
    await bank.getByRole('button', { name: /导入.*导出/ }).click()
    await expect(page.getByRole('menuitem')).toHaveText(['导入题目', '导出 Excel', '导出 CSV'])
    await page.keyboard.press('Escape')
    await selectLibrary(page, '作业卷管理')
    await expect(page).toHaveURL(/\/homework-papers\?courseId=5$/)
    await selectLibrary(page, '考试卷管理')
    await expect(page).toHaveURL(/\/papers\?courseId=5$/)
    await selectLibrary(page, '题库管理')
    await expect(page).toHaveURL(/\/questions\?courseId=5$/)
    await expect(bank.getByText('验收题目内容')).toBeVisible()
    expect(errors).toEqual([])
    expect(unexpected).toEqual([])
  })
}

test('管理员题库保留所属教师，隐藏教师工作入口', async ({ page }, info) => {
  await page.setViewportSize({ width: 768, height: 900 })
  const unexpected = await installTeacherFixtures(page, 'admin', 'dark', true)
  await page.goto('/questions')
  const bank = page.locator('.question-list')
  await expect(bank.getByText('所属教师')).toBeVisible()
  await expect(bank.getByRole('button', { name: 'AI 出题' })).toHaveCount(0)
  await expect(bank.getByRole('navigation', { name: '题库与试卷' })).toHaveCount(0)
  await expect(bank.getByRole('button', { name: /更多操作/ })).toBeInViewport({ ratio: 1, timeout: 2500 })
  expect((await bank.getByRole('region', { name: '筛选题目' }).boundingBox()).height).toBeLessThanOrEqual(44)
  await page.screenshot({ path: info.outputPath('admin-questions.png') })
  expect(unexpected).toEqual([])
})

test('手机上班内考核保留本班配对，不出现题库链接', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 740 })
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  await page.goto('/exams?classId=7')
  const tabs = page.getByRole('navigation', { name: '本班考核' })
  await expect(tabs.getByRole('link')).toHaveText(['验收教学班', '作业管理', '考试管理'])
  await expect(tabs.getByRole('link', { name: '作业管理' })).toHaveAttribute('href', '/teaching-classes/7?courseId=5&tab=homeworks')
  await expect(tabs.getByRole('link', { name: '考试管理' })).toHaveAttribute('href', '/teaching-classes/7?courseId=5&tab=exams')
  expect(await tabs.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  expect(unexpected).toEqual([])
})

test('手机多选题保存保留首项和第二项的答案编号', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 740 })
  const unexpected = await installTeacherFixtures(page, 'teacher', 'dark', true)
  const submissions = []
  const deprecated = []
  page.on('console', message => {
    if (/label act as value|label.*deprecated/i.test(message.text())) deprecated.push(message.type())
  })
  await page.route('**/backend/api/questions', route => {
    if (route.request().method() !== 'POST') return route.fallback()
    submissions.push(route.request().postDataJSON())
    return route.fulfill({ json: { code: '200', data: { id: 32 } } })
  })
  await page.goto('/questions?courseId=5')
  await expect(page.getByText('验收题目内容')).toBeVisible()
  await page.getByRole('button', { name: '新建题目' }).click()
  const dialog = page.getByRole('dialog', { name: '新建题目' })
  await dialog.getByLabel('题目类型').press('Enter')
  await page.getByRole('option', { name: '多选题' }).click()
  await dialog.getByLabel('题目内容').fill('哪些属于分类模型？')
  await dialog.getByPlaceholder('选项A').fill('决策树')
  await dialog.getByPlaceholder('选项B').fill('逻辑回归')
  await dialog.getByText('决策树', { exact: true }).click()
  await dialog.getByText('逻辑回归', { exact: true }).click()
  expect(await dialog.locator('.el-dialog').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog).toBeHidden()
  expect(submissions).toHaveLength(1)
  expect(submissions[0]).toMatchObject({
    courseId: 5, type: 'MULTIPLE_CHOICE',
    answers: [{ answerContent: 'A', sortOrder: 1 }, { answerContent: 'B', sortOrder: 2 }],
  })
  expect(deprecated).toEqual([])
  expect(unexpected).toEqual([])
})

test('清空课程筛选后切换卷库，不带回先前的课程或关键词', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  await page.goto('/questions?courseId=5')
  const bank = page.locator('.question-list')
  await expect(bank.getByText('验收题目内容')).toBeVisible()
  await bank.getByRole('textbox', { name: '关键词' }).fill('收敛')
  await bank.getByRole('button', { name: '重置' }).click()
  await expect(page).toHaveURL(/\/questions$/)
  await expect(bank.getByRole('textbox', { name: '关键词' })).toHaveValue('')
  await selectLibrary(page, '作业卷管理')
  await expect(page).toHaveURL(/\/homework-papers$/)
  expect(unexpected).toEqual([])
})

test('课程无效时不误导为题库为空，不允许按全部范围导出', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const reads = []
  page.on('request', req => {
    if (new URL(req.url()).pathname === '/backend/api/questions') reads.push(req.method())
  })
  await page.goto('/questions?courseId=999')
  const bank = page.locator('.question-list')
  await expect(page.getByRole('status').filter({ hasText: '链接中的课程或教学班不可用' })).toBeVisible()
  await expect(bank.getByText('暂无题目')).toHaveCount(0)
  await page.locator('.desktop-nav').getByRole('button', {name:'题库与试卷'}).click()
  await expect(page.locator('#workspace-panel').getByRole('link', { name: '考试卷管理' })).toHaveAttribute('href', '/papers')
  await page.keyboard.press('Escape')
  await bank.getByRole('button', { name: /导入.*导出/ }).click()
  for (const name of ['导出 Excel', '导出 CSV']) {
    await expect(page.getByRole('menuitem', { name })).toBeDisabled()
  }
  expect(reads).toEqual([])
  expect(unexpected).toEqual([])
})

test('题库导入入口及带筛选导出，失败后可重试', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const exports = []
  await page.route('**/backend/api/imports/questions/export?*', route => {
    const params = Object.fromEntries(new URL(route.request().url()).searchParams)
    exports.push(params)
    if (exports.length === 1) return route.fulfill({ status: 503, body: '' })
    return route.fulfill({ contentType: 'text/csv', body: '题干\n收敛' })
  })
  await page.goto('/questions?courseId=5')
  const bank = page.locator('.question-list')
  const menu = bank.getByRole('button', { name: /导入.*导出/ })
  await expect(bank.getByText('验收题目内容')).toBeVisible()
  await menu.click()
  await page.getByRole('menuitem', { name: '导入题目' }).click()
  const dialog = page.getByRole('dialog', { name: '题库导入' })
  await expect(dialog.getByRole('button', { name: '下载模板' })).toBeVisible()
  await dialog.getByRole('button', { name: '取消' }).click()
  await bank.getByRole('combobox', { name: '题目类型' }).press('Enter')
  await page.getByRole('option', { name: '简答题' }).click()
  await bank.getByRole('textbox', { name: '关键词' }).fill('  收敛  ')
  await bank.getByRole('button', { name: '查询' }).click()
  await menu.click()
  await page.getByRole('menuitem', { name: '导出 Excel' }).click()
  await expect(page.getByText(/导出失败/)).toBeVisible({ timeout: 2500 })
  await menu.click()
  const downloaded = page.waitForEvent('download')
  await page.getByRole('menuitem', { name: '导出 CSV' }).click()
  expect((await downloaded).suggestedFilename()).toMatch(/^题库_.*\.csv$/)
  const scope = { courseId: '5', teacherId: '2', keyword: '收敛', type: 'SHORT_ANSWER' }
  expect(exports).toEqual([{ ...scope, format: 'xlsx' }, { ...scope, format: 'csv' }])
  expect(unexpected).toEqual([])
})

test('删除前明确题号、题干和后果，取消不提交', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  await page.goto('/questions?courseId=5')
  await page.getByRole('button', { name: '更多操作，题号 31' }).click()
  await page.getByRole('menuitem', { name: '删除题目' }).click()
  const confirm = page.getByRole('dialog')
  await expect(confirm).toContainText(/31.*验收题目内容.*无法恢复/, { timeout: 2500 })
  await confirm.getByRole('button', { name: '取消' }).click()
  await expect(confirm).toBeHidden()
  expect(unexpected).toEqual([])
})
