import { test, expect } from '@playwright/test'

// Synthetic responses only: lesson Q&A draws on the course's granted materials and resumes per lesson.
const ok = data => ({ json: { code: '200', data } })

async function fixture(page) {
  await page.addInitScript(() => {
    localStorage.setItem('token', 'synthetic-lesson-chat')
    localStorage.setItem('userId', '3')
    localStorage.setItem('roleCode', 'student')
  })
  const calls = []
  await page.route('**/backend/**', async route => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/backend/, '')
    calls.push({ path, method: request.method(), body: request.postData() ? request.postDataJSON() : null })
    if (path === '/courses/1') return route.fulfill(ok({ id: 1, title: '人工智能导论' }))
    if (path === '/courses/1/chapters') return route.fulfill(ok([{ id: 1, title: '第一章' }]))
    if (path === '/chapters/1/lessons') return route.fulfill(ok([
      { id: 1, title: '什么是智能', resourceType: 'text', content: '第一课正文' },
      { id: 2, title: '图灵测试', resourceType: 'text', content: '第二课正文' },
    ]))
    return route.fulfill(ok([]))
  })
  return calls
}

// Current assistant contract. A course file is an answer source only when it is actually cited.
async function openChat(page, type) {
  const calls = await fixture(page)
  let session, sent
  const sourced = type === 'COURSE_MATERIAL'
  const content = sourced ? '依据讲义回答。' : '这是一段通用解释。'
  const message = {
    id: 21, role: 'assistant', status: 'COMPLETED', content,
    sections: [{ type, content }],
    citations: sourced ? [{ documentId: 'd1', chunkId: 'p1', title: '人工智能导论讲义.pdf', page: 2 }] : [],
  }
  await page.route('**/backend/api/assistant/sessions**', route => {
    const req = route.request()
    const path = new URL(req.url()).pathname
    if (path.endsWith('/sessions')) {
      if (req.method() === 'POST') session = { ...req.postDataJSON(), id: 18 }
      return route.fulfill(ok(req.method() === 'POST' ? session : session ? [session] : []))
    }
    if (path.endsWith('/18/messages')) {
      if (req.method() !== 'POST') return route.fulfill(ok(sent ? [message] : []))
      sent = req.postDataJSON()
      return route.fulfill(ok({ status: 'RUNNING', requestId: sent.requestId }))
    }
    if (path.includes('/18/requests/')) return route.fulfill(ok({ status: 'COMPLETED', message }))
    return route.abort()
  })
  await page.goto('/course-learn/1?classId=1&lessonId=1')
  await page.getByRole('tab', { name: '问答', exact: true }).click()
  const chat = page.locator('.quick-chat-card')
  await expect(chat.getByTestId('lesson-chat-scope')).toContainText('什么是智能')
  await expect(chat.getByRole('combobox', { name: /知识库/ })).toHaveCount(0)
  const input = chat.getByPlaceholder('输入问题')
  await chat.getByRole('button', { name: '举个例子' }).click()
  await expect(input).toHaveValue(/什么是智能/)
  expect(sent).toBeUndefined()
  await input.fill('智能如何定义？')
  await chat.getByRole('button', { name: '发送', exact: true }).click()
  await expect(chat).toContainText(content)
  expect(session).toMatchObject({ courseId: 1, lessonId: 1 })
  expect(sent).toMatchObject({ taskType: 'chat', content: '智能如何定义？' })
  expect(session).not.toHaveProperty('knowledgeBaseIds')
  expect(sent).not.toHaveProperty('knowledgeBaseIds')
  expect(calls.some(item => item.path === '/api/rag/sessions')).toBe(false)
  return chat
}

test('a lesson answer identifies the actual course source and page', async ({ page }) => {
  const chat = await openChat(page, 'COURSE_MATERIAL')
  await expect(chat.locator('.answer-source')).toHaveText('课程资料依据')
  await expect(chat.getByRole('button', { name: /人工智能导论讲义.pdf.*第 2 页/ })).toBeVisible()
})

test('returning to a lesson resumes its conversation', async ({ page }) => {
  await fixture(page)
  // The unified assistant resumes by course AND lesson, not by the latest conversation globally.
  const reads = []
  await page.route('**/backend/api/assistant/sessions**', route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/sessions')) return route.fulfill(ok([
      { id: 9, title: '其他课', courseId: 7, lessonId: 2 },
      { id: 1, title: '什么是智能', courseId: 1, lessonId: 1 },
      { id: 2, title: '图灵测试', courseId: 1, lessonId: 2 },
    ]))
    const session = Number(path.split('/').at(-2))
    reads.push(session)
    const section = session === 2
      ? { type: 'COURSE_MATERIAL', content: '上次的回答：判断机器能否表现出与人类相当的智能。' }
      : { type: 'GENERAL', content: '第一课的通用解释。' }
    return route.fulfill(ok([{ id: session * 10, role: 'assistant', content: section.content, sections: [section] }]))
  })
  await page.goto('/course-learn/1?classId=1&lessonId=2')
  await page.getByRole('tab', { name: '问答', exact: true }).click()
  const chat = page.locator('.quick-chat-card')
  await expect(chat).toContainText('上次的回答')
  await expect(chat).toContainText('课程资料依据')
  await page.getByRole('button', { name: '上一课时', exact: true }).click()
  await expect(chat).toContainText('第一课的通用解释。')
  await expect(chat).toContainText('通用知识补充')
  await expect(chat).not.toContainText('课程资料依据')
  await expect(chat).not.toContainText('上次的回答')
  await page.getByRole('button', { name: '下一课时', exact: true }).click()
  await expect(chat).toContainText('上次的回答')
  await expect(chat).not.toContainText('第一课的通用解释。')
  expect(reads).toContain(1)
  expect(reads).toContain(2)
  expect(reads).not.toContain(9)
})

test('a general explanation is clearly separated from granted materials', async ({ page }) => {
  const chat = await openChat(page, 'GENERAL')
  await expect(chat.locator('.answer-source')).toHaveText('通用知识补充')
  await expect(chat.locator('.rag-citations')).toHaveCount(0)
  await expect(chat).not.toContainText('课程资料依据')
})
