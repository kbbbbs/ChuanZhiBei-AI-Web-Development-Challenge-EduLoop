import { test, expect } from '@playwright/test'

test('unified assistant confirmation shows only supplied course information', async ({ page }) => {
  const pendingAction = { actionId: 'course-fixture', actionCode: 'course.create', actionName: '创建课程', parameters: {
    rawRequest: '帮我建立一门课程，名字叫AA，课程分类BB',
    title: 'AA', categoryName: 'BB', status: 2,
    requiredFields: ['title'], optionalFields: ['description', 'status'], requiredConstraints: ['title'],
    parameterExtraction: { source: 'model' },
    parameterSchema: [
      { name: 'title', label: '课程名称', required: true },
      { name: 'categoryName', label: '课程分类' },
      { name: 'description', label: '课程描述' },
      { name: 'status', label: '课程状态' },
    ],
  } }
  let submitted
  await page.addInitScript(() => {
    localStorage.setItem('token', 'confirmation-fixture')
    localStorage.setItem('userId', '8')
    localStorage.setItem('roleCode', 'teacher')
  })
  await page.route('**/backend/**', async route => {
    const path = new URL(route.request().url()).pathname.replace(/^\/backend/, '')
    const ok = data => route.fulfill({ json: { code: '200', data } })
    if (path === '/api/assistant/sessions') return ok([{ id: 91, title: '创建课程', scope: 'GENERAL' }])
    if (path.endsWith('/messages')) return ok([{ id: 1, role: 'assistant', content: '待确认', pendingAction }])
    if (path === '/api/agent/actions/confirm') {
      submitted = route.request().postDataJSON()
      return ok({ message: '课程已创建' })
    }
    return ok([])
  })
  await page.goto('/knowledge-base?sessionId=91')
  await page.getByRole('button', { name: '查看并确认操作' }).click()
  const dialog = page.getByRole('dialog', { name: '确认操作', exact: true })
  await expect(dialog.locator('dt')).toHaveText(['课程名称', '课程分类'])
  await expect(dialog.locator('dd')).toHaveText(['AA', 'BB'])
  await dialog.screenshot({ path: '../docs/competition/development/agent-records/2026-11-17-K08-agent-course-fix/confirmation.png' })
  await dialog.getByRole('button', { name: '确认执行' }).click()
  await expect.poll(() => submitted?.actionId).toBe('course-fixture')
  await expect(page.locator('.action-result')).toContainText('课程已创建')
})
