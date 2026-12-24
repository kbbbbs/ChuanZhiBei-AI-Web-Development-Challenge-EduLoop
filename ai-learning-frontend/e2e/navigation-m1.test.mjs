import { test } from 'node:test'
import assert from 'node:assert/strict'
import * as nav from '../src/layout/navigation.js'

const paths = ['console', 'courses', 'teaching-classes', 'questions', 'papers', 'homework-papers',
  'homeworks', 'exams', 'paper-search', 'knowledge-base', 'knowledge-graph', 'grade-analysis',
  'my-classes', 'learning-routes', 'my-grades', 'my-homeworks', 'my-exams', 'settings/models',
  'settings/assistants', 'users', 'teacher-applications', 'course-libraries', 'lesson-preparation']
const routes = paths.map(path => ({ path, meta: { title: path } }))
const groups = role => nav.buildNavigation(role, routes)
const list = role => groups(role).flatMap(group => group.items)
const byPath = (role, path) => list(role).find(item => item.path === path)

test('homework routes keep homework names even when they share exam views', () => {
  for (const [name, title] of [['ExamTaking','作业作答'],['ExamResult','作业结果']]) {
    const route = {name, path:'/shared/7', meta:{title:'考试'}, query:{assessmentType:'HOMEWORK'}}
    assert.equal(nav.navigationCrumbs(groups('student'), route, 'student').at(-1).title, title)
  }
})

test('three workspaces have distinct task entries, not a shared list of teacher actions', () => {
  assert.deepEqual(['teacher','student','admin'].map(role => byPath(role, '/console').title),
    ['AI 教学工作台', 'AI 学习工作台', '平台管理工作台'])
  assert.equal(byPath('teacher','/course-libraries').title, '知识库')
  assert.equal(byPath('teacher','/lesson-preparation').title, '智能备课')
  assert.equal(byPath('teacher','/knowledge-base').title, '智能助手')
  assert.ok(byPath('student','/knowledge-graph'))
  assert.equal(byPath('student','/learning-routes').title, '课时进度')
  assert.equal(nav.resolveActivePath({name:'StudentAttemptHistory'},'student'), '/learning-routes')
  assert.equal(groups('admin').find(g => g.items.some(i => i.path === '/settings/models')).title, 'AI 服务管理')
  for (const role of ['admin','student']) assert.equal(byPath(role, '/course-libraries'), undefined)
  assert.deepEqual(groups('guest'), [])
  for (const role of ['teacher','admin','student']) assert.equal(new Set(list(role).map(i=>i.path)).size, list(role).length)
})

test('M75 paper libraries are independent from class operations; admin retains legacy links', () => {
  const teacher = groups('teacher')
  assert.deepEqual(teacher.find(g=>g.title==='题库与试卷').items.map(i=>i.path), ['/questions','/homework-papers','/papers'])
  assert.deepEqual(teacher.find(g=>g.title==='教学管理').items.map(i=>i.path), ['/teaching-classes','/grade-analysis'])
  for (const path of ['/exams','/homeworks']) assert.equal(byPath('teacher',path),undefined)
  for (const name of ['AssessmentCreate','TeachingClassDetail','ExamList','HomeworkList','HomeworkSubmissions','ExamResults','ExamGrading'])
    assert.equal(nav.resolveActivePath({name},'teacher'), '/teaching-classes')
  assert.equal(nav.resolveActivePath({name:'ReportDataDetail'},'teacher'),'/grade-analysis')
  const route={name:'TeachingClassDetail',path:'/teaching-classes/7',query:{tab:'analytics'},meta:{title:'班级概览'}}
  for (const [tab,title] of [['analytics','班级概览'],['overview','班级概览'],['homeworks','作业管理'],['exams','考试管理']]) {
    assert.equal(nav.navigationCrumbs(teacher,{...route,query:{tab}},'teacher').at(-1).title,title)
  }
  assert.equal(nav.resolveActivePath({name:'PaperList'},'teacher'),'/papers')
  assert.equal(nav.resolveActivePath({name:'HomeworkPaperList'},'teacher'),'/homework-papers')
  for (const role of ['admin']) {
    assert.deepEqual(groups(role).find(g => g.id === 'assessment').items.map(i=>i.path), ['/questions','/homeworks','/exams'])
    for (const [name,path,parent,keyword] of [['PaperList','/papers','/exams','试卷管理'],['HomeworkPaperList','/homework-papers','/homeworks','作业题卷']]) {
      assert.equal(nav.resolveActivePath({name,path},role), parent)
      assert.equal(nav.filterNavigation(groups(role),keyword)[0].items[0].path, parent)
    }
  }
})
test('same course address highlights the actual task, with accessible breadcrumb labels', () => {
  for (const [tab,active] of [['materials','/course-libraries'],['chat','/course-libraries'],['preparation','/lesson-preparation'],['content','/courses']]) {
    const route = {name:'CourseDetail',path:'/courses/7',query:{tab},meta:{title:'课程详情'}}
    assert.equal(nav.resolveActivePath(route, 'teacher'), active)
    const trail = nav.navigationCrumbs(groups('teacher'), route, 'teacher')
    assert.equal(new Set(trail.map(x=>x.title)).size, trail.length)
    if (tab==='materials') assert.equal(trail.at(-1).title, '课程资料')
  }
  assert.equal(nav.resolveActivePath({name:'CourseDetail',query:{tab:'graph'}}, 'student'),'/knowledge-graph')
  const lesson = nav.navigationCrumbs(groups('student'), {name:'CourseLearn', path:'/course-learn/7', meta:{title:'课程学习'}}, 'student')
  assert.equal(lesson.at(-1).title, '课时学习')
  assert.equal(new Set(lesson.map(x=>x.title)).size, lesson.length)
  assert.equal(nav.resolveActivePath({name:'ExamTaking',query:{assessmentType:'HOMEWORK'}}, 'student'),'/my-homeworks')
})
test('teacher links carry validated context only to supported destinations', () => {
  const ctx={ready:true,courseId:54,classId:17}
  const dest=(path,role='teacher')=>nav.navigationTarget(path,role,ctx)
  assert.deepEqual(dest('/grade-analysis'),{path:'/grade-analysis',query:{courseId:54}})
  assert.deepEqual(dest('/homeworks'),{path:'/homeworks',query:{classId:17}})
  assert.deepEqual(dest('/questions'),{path:'/questions',query:{courseId:54}})
  assert.equal(dest('/course-libraries'),'/course-libraries')
  assert.equal(dest('/knowledge-base','student'),'/knowledge-base')
  assert.equal(dest('/questions','admin'),'/questions')
  ctx.invalidLink=true
  assert.equal(dest('/grade-analysis'),'/grade-analysis')
  ctx.invalidLink=false; ctx.ready=false
  assert.equal(dest('/grade-analysis'),'/grade-analysis')
})
test('route role restrictions still apply after menu reorganization', () => {
  const restricted=routes.map(r=>r.path==='course-libraries'?{...r,meta:{roles:['admin']}}:r)
  assert.ok(!nav.buildNavigation('teacher',restricted).flatMap(x=>x.items).some(x=>x.path==='/course-libraries'))
})
