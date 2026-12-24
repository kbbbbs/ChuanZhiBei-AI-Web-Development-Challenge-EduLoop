import { test, expect } from '@playwright/test'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

test.beforeEach(async ({}, info) => {
  test.skip(!info.config.metadata.navigationIsolation, 'Requires the isolated navigation fixture')
})

async function admin(page) {
  const unexpected = await installTeacherFixtures(page, 'admin', 'light')
  const roles = ['generation','planning','embedding','ocr']
  const writes = []
  const responses = {ocr:'MODEL_HTTP_402',embedding:'MODEL_HTTP_429'}
  await page.route('**/backend/api/**', route => {
    const path = new URL(route.request().url()).pathname.slice('/backend/api'.length)
    const ok = data => route.fulfill({json:{code:'200',data}})
    if (route.request().method() !== 'GET') writes.push(path)
    if (path === '/setup/status') return ok({state:'READY'})
    if (path === '/admin/models/status') return ok(roles.map(role => ({
      role, model:'示例模型 · '+role, adapterImplemented:true, configuration:'CONFIGURED_UNVERIFIED',
    })))
    if (path === '/admin/settings/models') return ok({
      editableRevision:'v1', activeRevision:'v1', roles:Object.fromEntries(roles.map(role => [role,{
        model:'示例模型 · '+role, enabled:true, secretConfigured:true, timeoutSeconds:12,
        configuration:'CONFIGURED_UNVERIFIED', baseUrl:'https://example.invalid/v1',
      }])),
    })
    const role = path.match(/^\/admin\/models\/(ocr|embedding)\/probe$/)?.[1]
    if (role) {
      const detail = responses[role]
      const status = detail === 'OK' ? 'PASS' : 'FAIL'
      return ok({role, status, checks:[{name:role === 'ocr' ? 'OCR_IMAGE':'EMBEDDING',status,latencyMs:143,detail}]})
    }
    return route.fallback()
  })
  return {writes,responses,unexpected}
}

test('M7 service checks show actionable diagnostics only for the selected capabilities',async({page},info) => {
  const {writes,responses,unexpected} = await admin(page)
  await page.setViewportSize({width:1440,height:1000})
  await page.goto('/settings/services')
  const ocr = page.getByTestId('capability-ocr')
  const embedding = page.getByTestId('capability-embedding')
  await ocr.getByRole('button',{name:'检测此项'}).click()
  await embedding.getByRole('button',{name:'检测此项'}).click()
  await expect(ocr).toContainText('检测未通过')
  await expect(embedding).toContainText('检测未通过')
  await page.screenshot({path:info.outputPath('admin.png'), animations:'disabled',fullPage:true})
  await expect.soft(ocr).toContainText(/HTTP 402.*核对.*计费/,{timeout:1000})
  await expect.soft(embedding).toContainText(/HTTP 429.*稍后/,{timeout:1000})
  await expect(ocr).not.toContainText(/余额不足|欠费|HTTP 429/)
  await page.setViewportSize({width:375,height:812})
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  responses.ocr = 'MODEL_HTTP_402 PRIVATE_DIAGNOSTICS'
  await ocr.getByRole('button',{name:'重试检测'}).click()
  await expect(ocr).toContainText('检测未通过')
  await expect(ocr).not.toContainText(/PRIVATE_DIAGNOSTICS|HTTP 402/)
  responses.ocr = 'OK'
  await ocr.getByRole('button',{name:'重试检测'}).click()
  await expect(ocr).toContainText('检测通过')
  await expect(ocr).not.toContainText(/核对|HTTP 402/)
  expect(writes).toEqual(['/admin/models/ocr/probe','/admin/models/embedding/probe','/admin/models/ocr/probe','/admin/models/ocr/probe'])
  expect(unexpected).toEqual([])
})

test('M7 active model settings use the same sanitized diagnostics as the overview',async({page}) => {
  const {writes,unexpected} = await admin(page)
  await page.goto('/settings/models?role=ocr')
  const ocr = page.getByRole('article',{name:'OCR 识别',exact:true})
  await ocr.getByRole('button',{name:'探测当前生效配置'}).click()
  await expect(ocr).toContainText(/HTTP 402.*核对.*计费/,{timeout:2000})
  expect(writes).toEqual(['/admin/models/ocr/probe'])
  expect(unexpected).toEqual([])
})

async function teacher(page, docs) {
  const unexpected = await installTeacherFixtures(page,'teacher','light',true)
  await page.route('**/backend/**',route => {
    const path = new URL(route.request().url()).pathname.slice('/backend'.length)
    const ok = data => route.fulfill({json:{code:'200',data}})
    if(path === '/courses/5') return ok({id:5,title:'人工智能基础',teacherId:2,setupStage:'COMPLETED'})
    if(path === '/api/rag/courses/5/knowledge-base/current') return ok({id:'kb',owner_id:2,knowledge_count:docs.length})
    if(path === '/api/rag/knowledge-bases/kb/documents') return ok(docs)
    if(path === '/api/rag/courses/5/document-access'||path === '/api/assistant/sessions'||path.endsWith('/page-edits')) return ok([])
    return route.fallback()
  })
  return unexpected
}

test('M7 teachers can distinguish missing pages, usable text and unavailable vectors',async({page},info) => {
  const doc = {id:'outline',title:'人工智能基础 · 教学大纲.pdf',file_name:'人工智能基础 · 教学大纲.pdf',document_version:1,
    active_index_version:'idx1',chunk_count:1,page_count:2,parse_progress:100,jobId:'j1',
    processing_state:'PARTIAL',unindexed_pages:[2],embedding_status:'provider_unavailable'}
  const full = {...doc,id:'handout',title:'第四章 · 学习率实验.pdf',file_name:'第四章 · 学习率实验.pdf',jobId:'j2',processing_state:'READY',unindexed_pages:[]}
  const unexpected = await teacher(page, [
    doc,full,{...full,id:'notes',title:'课程导读.pdf',file_name:'课程导读.pdf',jobId:'j3',embedding_status:'indexed'},
  ])
  await page.route('**/backend/**',route => {
    const path = new URL(route.request().url()).pathname.slice('/backend'.length)
    const ok = data => route.fulfill({json:{code:'200',data}})
    if(path.startsWith('/api/rag/jobs/')) {
      const partial = path.endsWith('/j1')
      return ok({jobId:path.split('/').at(-1),stage:partial?'PARTIAL':'COMPLETED',totalPages:2,
        failedPages:partial?[2]:[],completedPages:partial?1:2,documentState:partial?'PARTIAL':'READY',progress:100})
    }
    if(path === '/api/rag/documents/outline/pages') return ok([
      {pageNo:1,pageNumber:1,pageStatus:'TEXT_READY',chosenText:'课程目标',method:'TEXT'},
      {pageNo:2,pageNumber:2,pageStatus:'FAILED',errorCode:'MODEL_HTTP_402',method:'OCR_OR_PARSE',chosenText:''},
    ])
    if(path.endsWith('/preview')) return route.fulfill({contentType:'image/svg+xml',
      body:'<svg xmlns="http://www.w3.org/2000/svg" width="420" height="120"><text x="20" y="55">第四章 · 学习率与收敛</text></svg>'})
    return route.fallback()
  })
  await page.setViewportSize({width:1520,height:1080})
  await page.goto('/courses/5?tab=materials')
  const partial = page.getByTestId('processing-status-outline')
  const ready = page.getByTestId('processing-status-handout')
  await expect(partial).toContainText('缺失页：2')
  await expect(ready).toContainText('可用页：2/2')
  await page.screenshot({path:info.outputPath('teacher.png'),animations:'disabled',fullPage:true})
  await expect.soft(ready).toContainText(/关键词检索可用.*向量索引未就绪/,{timeout:1000})
  await expect.soft(partial).toContainText('向量索引未就绪',{timeout:1000})
  await expect.soft(partial.getByRole('progressbar')).toHaveCount(0,{timeout:1000})
  await expect.soft(ready.getByRole('progressbar')).toHaveCount(0,{timeout:1000})
  await expect(page.getByTestId('processing-status-notes')).not.toContainText('向量索引未就绪')
  await partial.getByRole('button',{name:'重建向量索引'}).waitFor()
  await page.locator('tr').filter({has:partial}).getByRole('button',{name:'查看与修改'}).click()
  const review = page.getByTestId('document-page-review')
  await review.getByTestId('review-page-2').click()
  await expect(review.getByTestId('edit-page-text')).toBeVisible()
  await expect(review.getByAltText('原始页面预览')).toBeVisible()
  await page.screenshot({path:info.outputPath('ocr.png'),animations:'disabled'})
  await expect(review).toContainText(/联系管理员.*识别服务.*修改文字/,{timeout:1000})
  await expect(review).toContainText('原文提取或识别',{timeout:1000})
  await expect(page.locator('body')).not.toContainText(/402|MODEL_HTTP|计费|额度/)
  expect(unexpected).toEqual([])
})

test('M7 teachers see no premature retrieval claims or completion percentages',async({page}) => {
  const docs = [
    {id:'failed',processing_state:'FAILED',chunk_count:0,embedding_status:'provider_unavailable'},
    {id:'running',processing_state:'EMBEDDING',chunk_count:1,embedding_status:'provider_unavailable',parse_progress:88},
    {id:'disabled',processing_state:'READY',chunk_count:1,embedding_status:'not_configured'},
    {id:'missing',processing_state:'READY',chunk_count:1,embedding_status:'configuration_incomplete'},
    {id:'old',processing_state:'READY',chunk_count:1},
  ].map(doc => ({...doc,file_name:doc.id+'.pdf',page_count:2,document_version:1}))
  const unexpected = await teacher(page, docs)
  await page.goto('/courses/5?tab=materials')
  const status = key => page.getByTestId('processing-status-'+key)
  await expect(status('running').getByRole('progressbar')).toHaveAttribute('aria-valuenow','88')
  for (const key of ['failed','running','old']) {
    await expect(status(key)).toBeVisible()
    await expect(status(key)).not.toContainText(/关键词检索可用|向量索引未就绪|可用页：0/)
  }
  await expect(status('disabled')).toContainText('未启用语义向量')
  await expect(status('missing')).toContainText('向量索引未就绪')
  expect(unexpected).toEqual([])
})
