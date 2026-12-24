import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function setup(page, theme = 'light') {
  const unexpected = await installTeacherFixtures(page, 'teacher', theme, true)
  const course = { id: 5, title: '人工智能基础', teacherId: 2, status: 1, setupStage: 'COMPLETED', categoryId: 1 }
  const classes = ['一班', '二班', '三班', '四班'].map((className, i) => ({ id: i + 1, className, studentCount: 25, semester: '2026秋季' }))
  const writes = []
  await page.route('**/backend/**', async route => {
    const req = route.request()
    const { pathname, searchParams } = new URL(req.url())
    const path = pathname.slice('/backend'.length)
    const ok = data => route.fulfill({ json: { code: '200', data } })
    if (req.method() !== 'GET') writes.push({ path, body: req.postDataJSON() })
    if (path === '/courses') return ok({ records: [searchParams.get('box') === 'drafts' ? { ...course, setupStage: 'MATERIALS', status: 2 } : course], total: 11 })
    if (path === '/courses/5') return ok(course)
    if (path === '/courses/5/r19/publications') return ok([])
    if (path === '/api/rag/courses/5/knowledge-base/current') return ok(null)
    if (path === '/courses/5/publication') return ok({ classIds: writes.length ? [1, 2, 4] : [1, 2], classes, workflowVersion: 3 + writes.length })
    if (path === '/courses/5/publish') return writes.length === 1
      ? route.fulfill({ status: 409, json: { code: '409', msg: '其他人已修改开放范围' } }) : ok(course)
    if (path === '/api/teacher/course-libraries') return ok({ total: 1, records: [{ ...course, courseId: 5, libraryState: 'ACTIVE', documentCount: 4, readyCount: 2, processingCount: 1, attentionCount: 1 }] })
    return route.fallback()
  })
  return { writes, unexpected }
}

for (const width of [1366, 375]) test('开放范围展示增减班级，版本冲突后保留其他班级 ' + width, async ({ page }, info) => {
  await page.setViewportSize({ width, height: 840 })
  const { writes, unexpected } = await setup(page, width === 375 ? 'dark' : 'light')
  await page.goto('/courses')
  const row = page.locator('tr').filter({ hasText: '人工智能基础' })
  await expect(row).toBeVisible()
  if (width === 375) await row.getByRole('button', { name: /的操作/ }).click()
  await page.getByRole('button', { name: '开放范围', exact: true }).click({ timeout: 3000 })
  const dialog = page.getByRole('dialog', { name: '调整开放范围' })
  await dialog.getByRole('row').filter({ hasText: '一班' }).locator('.el-checkbox').click()
  await dialog.getByRole('row').filter({ hasText: '三班' }).locator('.el-checkbox').click()
  await expect(dialog).toContainText('新增三班')
  await expect(dialog).toContainText('移除一班')
  await expect(dialog).toContainText('不改变教学内容版本')
  await page.screenshot({ path: info.outputPath('scope.png') })
  expect(writes).toEqual([])
  await dialog.getByRole('button', { name: '保存开放范围' }).click()
  await dialog.getByRole('button', { name: '重新加载' }).click()
  await expect(dialog.getByRole('checkbox', { name: '选择四班' })).toBeChecked()
  await dialog.getByRole('button', { name: '保存开放范围' }).click()
  await expect.poll(() => writes.map(w => w.body)).toEqual([{ classIds: [2, 3], workflowVersion: 3 }, { classIds: [2, 3, 4], workflowVersion: 4 }])
  expect(unexpected).toEqual([])
})

test('课程详情刷新及页签切换后可回到原筛选和页码', async ({ page }) => {
  const { writes } = await setup(page)
  await page.goto('/courses?title=人工&pageNum=2&pageSize=5')
  await page.getByRole('button', { name: '课程详情' }).click()
  await expect(page.getByRole('heading', { name: '人工智能基础' })).toBeVisible()
  await page.reload()
  await page.getByRole('tab', { name: '课程资料' }).click()
  await page.getByRole('button', { name: '返回列表' }).click()
  await expect(page.getByPlaceholder('请输入课程名称')).toHaveValue('人工', { timeout: 2500 })
  expect(new URL(page.url()).searchParams.get('pageNum')).toBe('2')
  expect(writes).toEqual([])
})

test('创建中课程与备课稿区分，退出首屏无写入', async ({ page }) => {
  const { writes } = await setup(page)
  await page.goto('/courses/drafts')
  await expect(page.getByRole('button', { name: '继续创建' })).toBeVisible({ timeout: 3000 })
  await page.getByRole('button', { name: '新建课程' }).click()
  await expect(page.getByRole('button', { name: '下一步，上传课程资料' })).toBeVisible()
  await page.getByPlaceholder('请输入课程名称').fill('未创建的课程')
  await page.getByRole('button', { name: '退出', exact: true }).click()
  await expect(page).toHaveURL(/courses\/drafts$/)
  expect(writes).toEqual([])
})

for (const width of [1366, 375]) test('知识库状态和入口 ' + width, async ({ page }, info) => {
  await page.setViewportSize({ width, height: 812 })
  await setup(page, width === 375 ? 'dark' : 'light')
  await page.goto('/course-libraries')
  await expect(page.locator('.library')).toContainText('1 份待处理')
  await expect(page.locator('.header-description')).toHaveCount(0, { timeout: 1200 })
  await expect(page.getByRole('link', { name: /进入知识库/ })).toBeVisible()
  expect(await page.locator('main').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBeTruthy()
  await page.screenshot({ path: info.outputPath('library.png') })
})
