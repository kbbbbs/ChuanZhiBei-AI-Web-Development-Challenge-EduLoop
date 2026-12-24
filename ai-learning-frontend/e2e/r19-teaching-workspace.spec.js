import { test, expect } from '@playwright/test'

const longTitle = '两次迭代实验：改变学习率与起点，比较梯度下降轨迹和损失变化'
const lessons = ['梯度的定义', longTitle].map((title, i) => ({
  lessonKey: 'l' + i, title, durationMinutes: 45, status: 'GENERATED', r19Revision: 3,
}))
const chapters = [{ chapterKey: 'c1', title: '优化算法', lessons }]
const classes = [{ id: 9, courseId: 41, name: '机器学习一班' }]
const releases = [{ id: 'v3', projectId: 21 }]
const project = {
  id: 21, currentStage: 'LESSON_REVIEW', projectStatus: 'DRAFT', generationStatus: 'SUCCEEDED',
  config: { targetCourseId: 41, lessonContentSchemaVersion: 2, title: '机器学习', categoryId: 1,
    audience: '本科生', includeQuestions: false, generationMode: 'STEP' },
  outline: { chapters }, lessons, questions: [],
}

async function open(page) {
  const writes = []
  await page.addInitScript(() => {
    localStorage.setItem('token', 'synthetic-teaching-workspace')
    localStorage.setItem('roleCode', 'teacher')
    localStorage.setItem('userId', '7')
  })
  await page.route('**/backend/**', async route => {
    const req = route.request(), path = new URL(req.url()).pathname.replace(/^\/backend/, '')
    if (req.method() !== 'GET') writes.push(path)
    const ok = data => route.fulfill({ json: { code: '200', data } })
    if (path === '/courses') return ok({records:[{id:41,title:'机器学习'}],total:1})
    if (path === '/teaching-classes') return ok({records:classes.map(row=>({...row,className:row.name})),total:classes.length})
    if (path === '/courses/41' || path === '/courses/41/setup') return ok({ id: 41, teacherId: 7, title: '机器学习', categoryId: 1, status: 1 })
    if (path === '/api/rag/courses/41/knowledge-base/current') return ok({ id: 'kb', owner_id: 7 })
    if (path === '/categories') return ok([{ id: 1, name: '计算机' }])
    if (path === '/api/preparations') return ok([project])
    if (path === '/api/preparations/21') return ok(project)
    if (path.includes('/r19/drafts/')) {
      const lesson = lessons.find(row => path.endsWith(row.lessonKey))
      return ok({ reviewed: true, components: [], snapshot: { revision: 3, draft: { ...lesson,
        sections: ['问题引入', '试一试'].map((title, index) => ({
          title, id: 's' + index, markdown: '用一阶导数描述局部变化率。', activities: [],
        })),
      } } })
    }
    if (path.endsWith('/application')) return ok({ courseId: 41, classes, chapters, blockers: [], existingLessons: [], releases })
    if (path.endsWith('/publications')) return ok({ classes, releases, active: [{ classId: 9, releaseId: 'v3' }], history: {} })
    if (path.endsWith('/analytics')) return ok({ periods: [{ id: 'p1', pointerVersion: 1 }], periodId: 'p1', rosterSize: 8, learners: [],
      activities: [{ lessonReleaseId: 11, activityId: 1, activityVersion: 1, lessonTitle: longTitle, title: '先预测',
        participants: 4, completed: 3, participationRate: 0.5, completionRate: 0.375, attempts: 6, firstCorrectRate: 0, latestCorrectRate: null }] })
    return ok([])
  })
  await page.goto('/courses/41?tab=preparation&projectId=21')
  await expect(page.getByTestId('r19-draft').getByText('问题引入', { exact: true })).toBeVisible()
  return writes
}

test('focus preview hides edit tools, keeps real content and returns to the right lesson', async ({ page }) => {
  const writes = await open(page)
  const draft = page.getByTestId('r19-draft')
  await expect(page.getByPlaceholder('课时名称')).toHaveCount(0)
  await page.getByRole('tab', { name: longTitle }).click()
  await expect(page.getByRole('heading', { name: longTitle })).toBeVisible()
  const preview = page.getByRole('button', { name: '专注预览', exact: true })
  await preview.click()
  await expect(draft.getByRole('button', { name: '编辑小节' })).toHaveCount(0)
  await expect(draft.getByText('用一阶导数描述局部变化率。')).toHaveCount(2)
  await page.getByRole('button', { name: '退出预览' }).click()
  await expect(draft.getByRole('button', { name: '编辑小节' })).toHaveCount(2)
  await draft.getByRole('button', { name: '更多小节操作' }).first().click()
  await expect(page.getByRole('menuitem', { name: '删除小节' })).toBeVisible()
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: '下一步：检查与保存' }).click()
  await expect(page.getByTestId('save-lesson-draft')).toBeVisible()
  await expect(page.getByTestId('r19-publication-panel')).toHaveCount(0)
  expect(writes).toEqual([])
})

test('compact teacher review supports long lesson titles and reports missing rates without a false zero', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 })
  const writes = await open(page)
  await page.getByRole('tab', { name: longTitle }).click()
  await expect(page.getByRole('heading', { name: longTitle })).toBeVisible({ timeout: 2500 })
  await expect(page.locator('.interactive-review')).toBeVisible()
  expect(await page.locator('.interactive-review').evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
  await expect(page.getByTestId('r19-analytics-launch')).toHaveCount(0)
  await page.goto('/teaching-classes/9?courseId=41&tab=analytics')
  const report = page.getByRole('region', { name: '活动总体统计' })
  await expect(report.getByRole('meter', { name: '参与' })).toHaveAttribute('aria-valuenow', '50')
  await expect(report.getByRole('meter', { name: '首次正确率' })).toHaveAttribute('aria-valuenow', '0')
  await expect(report.getByRole('meter', { name: '最近正确率' })).toHaveCount(0)
  await expect(report).toContainText('—')
  expect(writes).toEqual([])
})

test('interactive outline keeps duration, reorder controls and delete on the same row', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  const writes = await open(page)
  await page.getByRole('button', { name: '章节骨架', exact: true }).click()
  const row = page.locator('.lesson-skeleton').first()
  await expect(row).toBeVisible()
  const align = await row.evaluate(el => {
    const centers = [...el.children].map(child => child.offsetTop + child.offsetHeight / 2)
    return Math.max(...centers) - Math.min(...centers)
  })
  expect(align).toBeLessThan(3)
  await expect(row.getByRole('button', { name: '删除课时' })).toBeVisible()
  expect(writes).toEqual([])
})
