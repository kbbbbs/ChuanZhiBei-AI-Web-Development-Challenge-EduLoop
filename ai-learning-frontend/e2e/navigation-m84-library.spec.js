import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function materials(page, { readOnly = false } = {}) {
  page.setDefaultTimeout(10000)
  const unexpected = await installTeacherFixtures(page,'teacher','light',true)
  const writes = []
  const common = { file_name:'人工智能基础_本学期教学大纲.pdf', document_version:2, page_count:2, unindexed_pages:[] }
  const docs = [
    {...common,id:'course',processing_state:'READY',active_index_version:'i2',chunk_count:13,embedding_status:'indexed'},
    {...common,id:'missing',file_name:'实验讲义.pdf',processing_state:'PARTIAL',unindexed_pages:[2],chunk_count:3},
    {...common,id:'failed',file_name:'补充说明.pdf',processing_state:'FAILED',error_code:'OCR_EMPTY_RESULT'},
    {...common,id:'waiting',file_name:'导读.pdf',processing_state:'PARSING',parse_progress:11},
  ]
  await page.route('**/backend/**',route => {
    const req = route.request()
    const {pathname,searchParams} = new URL(req.url())
    const path = pathname.slice('/backend'.length)
    const ok = data => route.fulfill({json:{code:'200',data}})
    if(req.method() !== 'GET') writes.push([path, req.postDataJSON()])
    if(path === '/courses/5') return ok({id:5,title:'人工智能基础',teacherId:2,setupStage:'COMPLETED'})
    if(path === '/api/rag/courses/5/knowledge-base/current') return ok({id:'kb',owner_id:2,read_only:readOnly,knowledge_count:docs.length})
    if(path === '/api/rag/knowledge-bases/kb/documents') return ok(docs)
    if(path === '/api/rag/courses/5/document-access') return ok([{document_id:'course',document_version:2,read_excerpt:true,download_allowed:false}])
    if(path === '/api/assistant/sessions') return ok([])
    if(path === '/api/rag/documents/course/pages' && searchParams.get('version')==='2') return ok([{pageNo:1,pageNumber:1}])
    if(path.endsWith('/preview')) return route.fulfill({contentType:'image/svg+xml',body:'<svg xmlns="http://www.w3.org/2000/svg" width="40" height="30"/>'})
    if(path.endsWith('/parse-retry') || path.endsWith('/reindex')) return ok({})
    return route.fallback()
  })
  await page.goto('/courses/5?tab=materials')
  await expect(page.getByTestId('processing-status-course')).toBeVisible()
  return {unexpected,writes}
}
const row = (page,id) => page.locator('tr').filter({has:page.getByTestId('processing-status-'+id)})
const button = (area,name) => area.getByRole('button',{name,exact:true})
const more = area => area.getByRole('button',{name:/更多/})

for(const width of [1366,375]) test('资料名称、页数、访问范围和出处无需横向滚动 '+width,async({page}, info)=>{
  await page.setViewportSize({width,height:width===375?812:768})
  const {unexpected,writes}=await materials(page)
  const ready=row(page,'course')
  await expect(ready.locator('.file-name strong')).toHaveText('人工智能基础_本学期教学大纲.pdf')
  await expect(ready).toContainText('可用页：2/2')
  await expect(ready).toContainText('开放给学生')
  await expect(ready).not.toContainText(/重建向量索引|重新解析|删除|下载|切片/)
  await expect(page.getByRole('columnheader',{name:'出处片段'})).toHaveCount(0)
  await expect(page.locator('.el-pagination')).toHaveCount(0)
  for(const locator of [ready.locator('.el-select'),button(ready,'查看出处'),button(ready,'查看与修改'),more(ready)]) {
    const box = await locator.boundingBox()
    expect(box.x).toBeGreaterThanOrEqual(0)
    expect(box.x+box.width).toBeLessThanOrEqual(width)
  }
  await page.screenshot({path:info.outputPath('materials.png'),animations:'disabled'})
  await button(ready,'查看出处').click()
  await expect(page.getByTestId('source-page-image')).toBeVisible()
  expect(writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('索引详情只读，维护操作只作用于当前资料，删除需要确认',async({page})=>{
  const {writes,unexpected}=await materials(page)
  const ready=row(page,'course')
  await more(ready).click()
  const item=name=>page.getByRole('menuitem',{name,exact:true})
  for (const label of ['下载','重新解析全部','重建向量索引','删除']) await expect(item(label)).toBeVisible()
  await item('索引详情').click()
  const details=page.getByRole('dialog',{name:'索引详情'})
  await expect(details).toContainText('13')
  await expect(details).toContainText('i2')
  await expect(details).toContainText('已建立')
  await page.keyboard.press('Escape')
  await expect(details).toBeHidden()
  await more(ready).click()
  await item('删除').click()
  await expect(page.getByText(/删除“人工智能基础_本学期教学大纲/)).toBeVisible()
  await page.keyboard.press('Escape')
  expect(writes).toEqual([])
  await more(ready).click()
  await item('重建向量索引').click()
  await expect.poll(()=>writes.map(w=>w[0])).toEqual(['/api/rag/documents/course/reindex'])
  expect(unexpected).toEqual([])
})

test('缺页只重试失败页，失败可直接重试，处理中无重试',async({page})=>{
  const {writes,unexpected}=await materials(page)
  const missing=row(page,'missing')
  await expect(missing).toContainText('可用页：1/2')
  await expect(button(row(page,'failed'),'重新解析全部')).toBeVisible()
  await expect(row(page,'waiting')).not.toContainText(/重试|可用页|重新解析/)
  await button(missing,'重试失败页').click()
  await expect.poll(()=>writes).toEqual([['/api/rag/documents/missing/parse-retry',{pages:[2],forceOcr:false}]])
  expect(unexpected).toEqual([])
})

test('只读资料保留出处，不允许从更多菜单操作原件',async({page})=>{
  const {writes,unexpected}=await materials(page,{readOnly:true})
  const ready=row(page,'course')
  await expect(ready).toContainText('可问答和查看')
  await expect(ready.getByRole('combobox')).toHaveCount(0)
  await expect(button(ready,'查看出处')).toBeVisible()
  await more(ready).click()
  await expect(page.getByRole('menuitem',{name:'索引详情'})).toBeVisible()
  await expect(page.getByRole('menuitem',{name:/删除|重建|解析/})).toHaveCount(0)
  await expect(button(row(page,'missing'),'重试失败页')).toHaveCount(0)
  expect(unexpected).toEqual([])
  expect(writes).toEqual([])
})
