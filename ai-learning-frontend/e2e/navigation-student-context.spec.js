import { test, expect } from './fixtures/navigation.js'

const classes = [
  { id: 11, courseId: 41, className: '算法一班' },
  { id: 12, courseId: 41, className: '算法二班' },
  { id: 13, courseId: 42, className: '数学一班' },
]

async function fixture(page) {
  const reads = []
  await page.addInitScript(() => {
    localStorage.setItem('token', 'synthetic-navigation-student')
    localStorage.setItem('userId', '5')
    localStorage.setItem('roleCode', 'student')
    localStorage.setItem('username', '测试学生')
  })
  await page.route('**/backend/**', async route => {
    if (route.request().method() !== 'GET') return route.fallback()
    const url = new URL(route.request().url())
    const path = url.pathname.replace(/^\/backend/, '')
    const classId = Number(url.searchParams.get('classId'))
    reads.push({ path, classId })
    const ok = data => route.fulfill({ json: { code: '200', data } })
    if (path === '/api/setup/status') return ok({ state: 'READY' })
    if (path === '/teaching-classes/my') return ok({ total: classes.length, records: classes })
    if (path === '/courses/41') return ok({ id: 41, title: '算法基础' })
    if (path === '/courses/42') return ok({ id: 42, title: '高等数学' })
    if (/^\/courses\/(41|42)\/experience$/.test(path)) {
      const item = classes.find(row => row.id === classId && path === `/courses/${row.courseId}/experience`)
      if (!item) return route.fulfill({ json: { code: '403', msg: '该班级没有开放此课程' } })
      const lessons = [61, 62, 63].map(id => ({
        id, title: item.className + '课时' + id, unlocked: id !== 63,
        progress: id === 61 ? 100 : 0, chapterTitle: '第一章', content: item.className + '课文',
      }))
      return ok({
        courseReleaseId: 'release-' + classId, classId, overview: { title: item.className + '地图' },
        textbook: [{ id: 51, title: '第一章', lessons }], path: lessons,
      })
    }
    if (path === '/learning-progress') return ok([{ lessonId: 61, classId, progress: 100 }])
    if (/^\/lessons\/\d+\/note$/.test(path)) return ok({ contentMd: '' })
    if (['/api/paper/course-directions', '/api/assistant/sessions'].includes(path)) return ok([])
    return route.fallback()
  })
  return reads
}

test('the second class map returns to the selected completed lesson after refresh', async ({ page }) => {
  const reads = await fixture(page)
  await page.goto('/my-classes')
  const card = page.getByRole('article').filter({ hasText: '算法二班' })
  await card.getByRole('button', { name: '选择课时', exact: true }).click()
  await expect(page).toHaveURL(/\/learning-map\/41\?classId=12$/)
  await page.getByRole('button', { name: /算法二班课时61/ }).click()
  await expect(page.getByRole('heading', { level: 1, name: '算法二班课时61' })).toBeVisible()
  await page.goBack()
  await expect(page.locator('.map-node[aria-current="step"]')).toContainText('算法二班课时61')
  await page.goForward()
  await page.getByRole('button', { name: '选择课时' }).click()
  await expect(page).toHaveURL(/\/learning-map\/41\?classId=12&lessonId=61$/)
  await page.reload()
  await expect(page.locator('.map-node[aria-current="step"]')).toContainText('算法二班课时61')
  await page.getByRole('button', { name: '继续学习' }).click()
  await expect(page.getByRole('heading', { level: 1, name: '算法二班课时61' })).toBeVisible()
  expect(reads.filter(row => row.path.endsWith('/experience') || row.path === '/learning-progress')
    .every(row => row.classId === 12)).toBe(true)
})

test('a link without a class prompts for that course only, then switching courses clears the old lesson', async ({ page }) => {
  const reads = await fixture(page)
  await page.goto('/course-learn/41?lessonId=61')
  await expect(page.getByText('请选择本课程的教学班')).toBeVisible()
  expect(reads.map(row => row.path)).not.toContain('/courses/41/experience')
  const picker = page.getByRole('combobox', { name: '切换课程或班级' })
  await picker.click()
  await expect(page.getByRole('option', { name: /数学一班/ })).toHaveCount(0)
  await page.getByRole('option', { name: /算法二班/ }).click()
  await expect(page.getByRole('heading', { level: 1, name: '算法二班课时61' })).toBeVisible()
  await picker.click()
  await page.getByRole('option', { name: /高等数学.*数学一班/ }).click()
  await expect(page.getByRole('heading', { level: 1, name: '数学一班课时62' })).toBeVisible()
  await expect(page).toHaveURL(/\/course-learn\/42\?classId=13&lessonId=62$/)
  await page.goBack()
  await expect(page.getByRole('heading', { level: 1, name: '算法二班课时61' })).toBeVisible()
})

test('an inaccessible class cannot fall back to shared lessons or progress, and malformed links do not load', async ({ page }) => {
  const reads = await fixture(page)
  await page.goto('/course-learn/41?classId=13&lessonId=61')
  await expect(page.getByText('当前课程或教学班不可用，请重新选择。')).toBeVisible()
  await expect(page.locator('.study-layout')).toHaveCount(0)
  await page.goto('/learning-map/41?classId=12&classId=11')
  await expect(page.getByText('学习链接无效，请重新选择课程和班级。')).toBeVisible()
  expect(reads.filter(row => row.path.startsWith('/courses/') || row.path === '/learning-progress'))
    .toEqual([{ path: '/courses/41/experience', classId: 13 }])
})

test('invalid lesson links do not silently open the first unlocked lesson', async ({ page }) => {
  await fixture(page)
  await page.goto('/course-learn/41?classId=12&lessonId=63')
  await expect(page.getByText('该课时不存在或尚未解锁，请从课程目录重新选择。')).toBeVisible()
  await expect(page.locator('.lesson-main-card')).toHaveCount(0)
  await page.goto('/learning-map/41?classId=12&lessonId=88')
  await expect(page.getByRole('button', { name: '继续学习' })).toBeDisabled()
  await expect(page.locator('.map-node[aria-current="step"]')).toHaveCount(0)
})

test('the map overview lists authorized classes separately and opens their own progress', async ({ page }) => {
  const reads = await fixture(page)
  await page.goto('/learning-routes')
  await expect(page.locator('.route-card')).toHaveCount(3)
  await page.locator('.route-card').filter({ hasText: '算法二班' }).getByRole('button', { name: '进入当前课时' }).click()
  await expect(page.getByRole('heading', { level: 1, name: '算法二班课时62' })).toBeVisible()
  expect(reads.filter(row => row.path === '/learning-progress')).toEqual([{ path: '/learning-progress', classId: 12 }])
})

test('a slow class response after Back cannot overwrite the current map or a replacement account', async ({ page }) => {
  const reads = await fixture(page)
  await page.goto('/learning-map/41?classId=12')
  const mapTitle = page.getByText('算法二班地图', { exact: true })
  await expect(mapTitle).toBeVisible()
  const first = Promise.withResolvers()
  const release = Promise.withResolvers()
  await page.route('**/backend/courses/41/experience?classId=11', async route => {
    first.resolve()
    await release.promise
    await route.fallback()
  })
  await page.getByRole('combobox', { name: '切换课程或班级' }).click()
  await page.getByRole('option', { name: /算法一班/ }).click()
  await first.promise
  await page.goBack()
  await expect(mapTitle).toBeVisible()
  const lateResponse = page.waitForResponse(response => response.url().endsWith('/experience?classId=11'))
  release.resolve()
  await lateResponse
  await expect(mapTitle).toBeVisible()
  await page.route('**/backend/courses/41/experience?classId=12', route =>
    route.fulfill({ json: { code: '403', msg: '新账号没有此班级权限' } }))
  await page.evaluate(async () => {
    const { useUserStore } = await import('/src/store/user.js')
    useUserStore().userId = '6'
  })
  await expect(page.getByText('当前课程或教学班不可用，请重新选择。')).toBeVisible()
  await expect(page.locator('.map-node')).toHaveCount(0)
  expect(reads.filter(row => row.path === '/learning-progress')).toEqual([])
})
