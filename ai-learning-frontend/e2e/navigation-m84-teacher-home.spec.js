import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

async function setup(page) {
  const unexpected = await installRouteFixtures(page, 'teacher', 'light', { dashboard: true })
  const read = []
  const classes = [7, 8].map(id => ({
    id, teacherId: 2, courseId: 5, className: id === 7 ? '一班' : '二班', status: 1, courseOpen: true,
  }))
  const drafts = ['讲授版', '实验版', '其他课程', '修改未保存', '局部练习'].map((draftName, i) => ({
    id: i + 1, teacherId: 2, draftName, draftSaved: i !== 3, projectStatus: 'DRAFT', courseDraft: i !== 4,
    config: { targetCourseId: i === 2 ? 6 : 5, lessonContentSchemaVersion: 2 },
    lessons: Array.from({ length: 3 }, () => ({ reviewed: true, r19Revision: 1 })),
    outline: { chapters: [{ lessons: [{}, {}] }, { lessons: [{}] }] },
  }))
  await page.route('**/backend/**', async route => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.slice('/backend'.length)
    read.push([request.method(), path, url.searchParams.get('courseId')])
    const ok = data => route.fulfill({ json: { code: '200', data } })
    if (path === '/teaching-classes') return ok({ records: classes, total: 2 })
    if (path === '/api/preparations') return ok(drafts)
    if (path === '/api/teacher/work-items') return ok({ counts: { TODO: 0, PROCESSING: 0, UPCOMING: 0 }, items: [] })
    for (const group of classes) {
      if (path === '/class-students/class/' + group.id) return ok([{ status: 1 }, { status: 0 }])
      if (path === '/courses/5/r19/publications/classes/' + group.id) {
        return ok({ courseId: 5, classId: group.id, current: { title: group.id === 7 ? '讲授版' : '实验版' },
          versions: [{ projectId: 1 }, { projectId: 2 }] })
      }
    }
    return route.fallback()
  })
  return { read, unexpected }
}

for (const width of [1440, 375]) test('M84 course drafts and class-specific current versions ' + width, async ({ page }, info) => {
  const { read, unexpected } = await setup(page)
  await page.setViewportSize({ width, height: 900 })
  await page.goto('/console?courseId=5')
  const drafts = page.getByRole('region', { name: '课程草稿' })
  const groups = page.getByRole('region', { name: '教学班', exact: true })
  await expect(drafts).toContainText('讲授版', { timeout: 3500 })
  await expect(drafts).toContainText('实验版')
  await expect(drafts).toContainText('2 章 · 3 课时')
  await expect(drafts).not.toContainText('其他课程')
  await expect(drafts).not.toContainText('修改未保存')
  await expect(drafts.getByRole('link', { name: '预览实验版', exact: true }))
    .toHaveAttribute('href', '/teaching-classes?courseId=5&projectId=2')
  await expect(drafts.getByRole('link', { name: '编辑局部练习' })).toHaveAttribute('href', /tab=preparation&projectId=5/)
  await expect(drafts.getByRole('link', { name: '预览局部练习' })).toHaveCount(0)
  await expect(groups.getByRole('listitem').filter({ hasText: '一班' })).toContainText('讲授版')
  await expect(groups.getByRole('listitem').filter({ hasText: '二班' })).toContainText('实验版')
  await expect(groups.getByText('1 人')).toHaveCount(2)
  await expect(groups.getByRole('link', { name: '一班班级概览' })).toHaveAttribute('href', /teaching-classes\/7\?courseId=5/)
  await expect(page.getByRole('navigation', { name: '教学快捷操作' }).getByRole('button')).toHaveCount(6)
  await expect(page.getByRole('tablist', { name: '任务分类' }).getByRole('tab')).toHaveCount(3)
  await expect(page.getByTestId('teaching-class-picker')).toHaveCount(0)
  await expect(page.getByPlaceholder('输入问题')).toBeVisible()
  await page.screenshot({ path: info.outputPath('course.png'), fullPage: true })
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  expect(unexpected).toEqual([])
  expect(read.every(([method]) => method === 'GET')).toBe(true)
  expect(read).toContainEqual(['GET', '/api/preparations', '5'])
})

test('M84 retains saved drafts for review and never links incomplete or unowned work to a class', async ({page}) => {
  const { unexpected } = await setup(page)
  const pending = {
    teacherId: 2, draftName: '尚未审核的活动', draftSaved: true, projectStatus: 'DRAFT', courseDraft: true,
    config: { targetCourseId: 5, lessonContentSchemaVersion: 2 },
    lessons: [{ reviewed: false, r19Revision: 2 }], outline: { chapters: [{ lessons: [{}] }] },
  }
  await page.route('**/backend/api/preparations*',r => r.fulfill({ json: { code:'200', data: [
    { ...pending, id: 8 }, { ...pending, id: 9, teacherId: 3, draftName: '其他教师的版本' },
  ] } }))
  await page.goto('/console')
  const drafts = page.getByRole('region', { name:'课程草稿' })
  await expect(drafts).toContainText('待审核')
  await expect(drafts).toContainText('浏览器测试课程')
  await expect(drafts).not.toContainText('其他教师的版本')
  await expect(drafts.getByRole('link', { name: '编辑尚未审核的活动' })).toHaveAttribute('href', '/courses/5?tab=preparation&projectId=8')
  await expect(drafts.getByRole('link', { name: /预览/ })).toHaveCount(0)
  expect(unexpected).toEqual([])
})
