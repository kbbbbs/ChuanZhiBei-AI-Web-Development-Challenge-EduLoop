import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures'
import { installStudentFixtures } from './helpers/full-route-student-fixtures'

// Reproducible page snapshots. Visual smoke checks cover first paint, not writes.
const samples = [
  ['P01', 'guest', '/'],
  ['P02', 'guest', '/home'],
  ['P03', 'guest', '/login'],
  ['P04', 'guest', '/register'],
  ['P05', 'guest', '/setup'],
  ['P06', 'guest', '/setup/recovery'],
  ['P07', 'guest', '/page-missing'],
  ['P08', 'student', '/console'],
  ['P08', 'teacher', '/console'],
  ['P08', 'admin', '/console'],
  ['P09', 'student', '/notices'],
  ['P09', 'teacher', '/notices'],
  ['P09', 'admin', '/notices'],
  ['P10', 'student', '/profile'],
  ['P10', 'teacher', '/profile'],
  ['P10', 'admin', '/profile'],
  ['P11', 'teacher', '/operation-logs'],
  ['P11', 'admin', '/operation-logs'],
  ['P12', 'student', '/paper-search'],
  ['P12', 'teacher', '/paper-search'],
  ['P12', 'admin', '/paper-search'],
  ['P13', 'student', '/knowledge-base'],
  ['P13', 'teacher', '/knowledge-base'],
  ['P13', 'admin', '/knowledge-base'],
  ['P14', 'student', '/knowledge-graph'],
  ['P15', 'student', '/agent-chat'],
  ['P15', 'teacher', '/agent-chat'],
  ['P15', 'admin', '/agent-chat'],
  ['P16', 'teacher', '/courses'],
  ['P16', 'admin', '/courses'],
  ['P17', 'teacher', '/courses/drafts'],
  ['P18', 'teacher', '/courses/create'],
  ['P19', 'teacher', '/courses/5'],
  ['P20', 'teacher', '/course-libraries'],
  ['P21', 'teacher', '/lesson-preparation'],
  ['P22', 'teacher', '/resource-gen'],
  ['P23', 'teacher', '/teacher-knowledge-base'],
  ['P24', 'teacher', '/papers'],
  ['P24', 'admin', '/papers'],
  ['P25', 'teacher', '/homework-papers'],
  ['P25', 'admin', '/homework-papers'],
  ['P26', 'teacher', '/questions'],
  ['P26', 'admin', '/questions'],
  ['P27', 'teacher', '/teaching-classes'],
  ['P27', 'admin', '/teaching-classes'],
  ['P28', 'teacher', '/teaching-classes/7?courseId=5'],
  ['P29', 'teacher', '/assessment-create/homework?classId=7&courseId=5'],
  ['P30', 'teacher', '/homeworks'],
  ['P30', 'admin', '/homeworks'],
  ['P31', 'teacher', '/exams'],
  ['P31', 'admin', '/exams'],
  ['P32', 'teacher', '/homework/11/submissions'],
  ['P33', 'teacher', '/exams/21/grading'],
  ['P34', 'teacher', '/exams/21/results'],
  ['P35', 'teacher', '/grade-analysis'],
  ['P35', 'admin', '/grade-analysis'],
  ['P36', 'teacher', '/grade-analysis/reports/report-5/data?courseId=5'],
  ['P37', 'student', '/my-classes'],
  ['P38', 'student', '/learning-routes'],
  ['P39', 'student', '/learning-map/5'],
  ['P40', 'student', '/course-learn/5'],
  ['P41', 'student', '/course-learn/5/attempts'],
  ['P42', 'student', '/my-homeworks'],
  ['P43', 'student', '/my-exams'],
  ['P44', 'student', '/exam-taking/21'],
  ['P45', 'student', '/exam-result/31'],
  ['P46', 'student', '/my-grades'],
  ['P47', 'student', '/recommendation'],
  ['P48', 'student', '/work-study-jobs'],
  ['P49', 'student', '/my-work-study'],
  ['P50', 'admin', '/settings/services'],
  ['P51', 'admin', '/settings/models'],
  ['P52', 'admin', '/settings/assistants'],
  ['P53', 'admin', '/users'],
  ['P54', 'admin', '/teacher-applications'],
  ['P55', 'admin', '/administrative-classes'],
  ['P56', 'admin', '/categories'],
  ['P57', 'admin', '/home-course-recommendations'],
  ['P58', 'teacher', '/work-studies'],
  ['P58', 'admin', '/work-studies'],
  ['P59', 'teacher', '/work-study-students'],
  ['P59', 'admin', '/work-study-students'],
]
for (const [id,role,path] of samples) {
  test('U09 ' + id + ' ' + role, async ({ page }, info) => {
    const n=Number(id.slice(1))
    const errors=[]
    page.on('pageerror', e => errors.push(e.name))
    const data = n===9 || n===11 || (n>=17 && n<=36) ? installTeacherFixtures
      : [12,13,14,15,38,39,40,41,44,45,47,48,49].includes(n) ? installStudentFixtures : installRouteFixtures
    const unexpected=await data(page, role==='guest'?null:role,'light',data===installRouteFixtures?{dashboard:n===8}:data===installTeacherFixtures)
    const fixture=(pattern,data)=>page.route('**/backend/'+pattern,route=>route.request().method()==='GET'
      ?route.fulfill({json:{code:'200',data}}):route.fallback())
    if(n===20) await fixture('api/teacher/course-libraries*',{records:[],total:0})
    if(n===28) await fixture('courses/5/r19/classes/7/analytics*',{activities:[],students:[]})
    if(n===52) await fixture('api/agent/definitions*',[])
    await page.setViewportSize({width:1366,height:850})
    await page.goto(path)
    // Both entries can change route asynchronously after the initial shell is visible.
    if (n===15) await expect(page).toHaveURL(/\/knowledge-base(?:\?|$)/)
    if (n===21) await expect(page).toHaveURL(/\/courses\/5\?tab=preparation/)
    await page.locator('#app').getByText(/\S/).first().waitFor({state:'attached',timeout:8000})
    await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0)
    for(const width of [1366,375]){
      await page.setViewportSize({width,height:width===375?812:850})
      await page.evaluate(()=>document.fonts.ready)
      await page.screenshot({path:info.outputPath(id+'-'+role+'-'+width+'.png'),animations:'disabled'})
      const layout=await page.evaluate(()=>({
        overflow:Math.max(...[document.documentElement,document.querySelector('#app'),document.querySelector('.layout-main')].filter(Boolean).map(el=>el.scrollWidth-el.clientWidth)),
        visible:document.getElementById('app').innerText.trim().length
      }))
      if (width === 375 && (n === 36 || n === 57)) {
        const area = page.locator(n === 36 ? '.analysis-data' : '.manage-card')
        await expect(area).toContainText(n === 36 ? '作业提交率' : '添加第一门课程')
        expect(await area.locator('.el-scrollbar__wrap').evaluateAll(nodes =>
          nodes.filter(node => node.scrollWidth > node.clientWidth + 2).length
        )).toBe(0)
      }
      expect.soft(layout.visible).toBeGreaterThan(0)
      expect.soft(layout.overflow).toBeLessThanOrEqual(2)
    }
    expect(new URL(page.url()).pathname).toBe(n===15?'/knowledge-base':n===21?'/courses/5':path.split('?')[0])
    expect(errors).toEqual([])
    expect(unexpected).toEqual([])
  })
}

