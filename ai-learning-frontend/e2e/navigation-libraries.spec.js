import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

const api = '**/backend/api/teacher/course-libraries?*'
const active = {
  courseId: 5, title: '人工智能基础', status: 1, setupStage: 'COMPLETED', libraryState: 'ACTIVE',
  documentCount: 7, readyCount: 4, processingCount: 2, attentionCount: 1, updatedAt: '2026-10-01T12:00:00',
}

function respond(route, records, total = records.length) {
  return route.fulfill({ json: { code: '200', data: { records, total } } })
}

test('N04 one course stays in the read-only overview with accurate activity counts', async ({ page }, info) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const calls = []
  page.on('request', req => {
    const url = new URL(req.url())
    if (url.pathname.startsWith('/backend/')) calls.push([req.method(), url.pathname])
  })
  await page.route(api, route => respond(route, [active]))
  await page.goto('/course-libraries?courseId=5')
  const item = page.locator('.library')
  await expect(item).toHaveCount(1)
  for (const text of ['当前课程', '人工智能基础', '7 份资料', '4 份可用', '2 份处理中', '1 份待处理', '2026-10-01']) {
    await expect(item).toContainText(text)
  }
  await expect(item.getByRole('link', { name: '进入知识库' })).toHaveAttribute('href', '/courses/5?tab=materials&from=course-libraries&libraryPage=1')
  expect(calls.filter(([method, path]) => method !== 'GET' || path.includes('/rag/'))).toEqual([])
  expect(calls.filter(([, path]) => path.endsWith('/course-libraries'))).toHaveLength(1)
  expect(unexpected).toEqual([])
  await page.screenshot({ path: info.outputPath('overview.png'), animations: 'disabled' })
})

test('N04 page links preserve the submitted search and distinguish empty, missing and unreadable', async ({ page }, info) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'dark', true)
  const records = [
    { courseId: 6, title: '课程甲', libraryState: 'NOT_CREATED', setupStage: 'COMPLETED' },
    { courseId: 7, title: '课程乙', libraryState: 'EMPTY', setupStage: 'COMPLETED' },
    { courseId: 8, title: '课程丙', libraryState: 'UNAVAILABLE', setupStage: 'COMPLETED' },
    { courseId: 9, title: '课程丁', libraryState: 'NOT_CREATED', setupStage: 'CONTENT' },
    { courseId: 10, title: '课程戊', libraryState: 'ARCHIVED', setupStage: 'COMPLETED' },
  ]
  const requests = []
  await page.route(api, route => {
    requests.push(Object.fromEntries(new URL(route.request().url()).searchParams))
    return respond(route, records, 17)
  })
  await page.setViewportSize({ width: 375, height: 800 })
  await page.goto('/course-libraries?title=课程&page=2')
  await expect(page.locator('.library')).toHaveCount(5)
  expect(requests).toEqual([{ keyword: '课程', page: '2', size: '12' }])
  await page.getByPlaceholder('输入课程名称').fill('未提交')
  for (const [index, text] of ['尚未建库', '暂无资料', '资料暂不可读', '创建中', '已归档'].entries()) {
    await expect(page.locator('.library').nth(index)).toContainText(text)
  }
  for (const n of [2, 4]) await expect(page.locator('.library').nth(n).getByRole('link')).toHaveCount(0)
  const href = await page.locator('.library').first().getByRole('link').getAttribute('href')
  expect(Object.fromEntries(new URL(href, page.url()).searchParams)).toEqual({
    tab: 'materials', from: 'course-libraries', libraryPage: '2', libraryTitle: '课程',
  })
  await expect(page.locator('.library').nth(3).getByRole('link', { name: '继续创建课程' })).toBeVisible()
  expect(await page.locator('main').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBeTruthy()
  expect(unexpected).toEqual([])
  await page.screenshot({ path: info.outputPath('mobile.png'), fullPage: true })
})

test('N04 errors are retriable without silently using old data or claiming empty libraries', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  let calls = 0
  await page.route(api, route => ++calls === 1
    ? route.fulfill({ status: 503, json: { code: '503' } }) : respond(route, [active]))
  await page.goto('/course-libraries')
  await expect(page.getByRole('alert')).toContainText('暂时无法读取')
  await expect(page.locator('.library')).toHaveCount(0)
  await page.getByRole('button', { name: '重试' }).click()
  await expect(page.locator('.library')).toContainText('人工智能基础')
  expect(calls).toBe(2)
  expect(unexpected).toEqual([])
})

test('N04 denied access never falls back to the legacy course list', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const listRequests = []
  page.on('request', request => {
    const url = new URL(request.url())
    if (url.pathname === '/backend/courses' && url.searchParams.get('box') === 'all') listRequests.push(url.pathname)
  })
  await page.route(api, route => route.fulfill({ status: 403, json: { code: '403' } }))
  await page.goto('/course-libraries')
  await expect(page.getByRole('alert')).toContainText('无权查看')
  await expect(page.locator('.library')).toHaveCount(0)
  expect(listRequests).toEqual([])
  expect(unexpected).toEqual([])
})

test('N04 only a missing API falls back to course titles without fabricated counts', async ({ page }) => {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  await page.route(api, route => route.fulfill({ status: 405, json: { code: '405' } }))
  await page.goto('/course-libraries')
  await expect(page.locator('.library')).toContainText('浏览器测试课程')
  await expect(page.locator('.library')).toContainText('暂无资料统计')
  await expect(page.locator('.library')).not.toContainText('0 份资料')
  expect(unexpected).toEqual([])
})
