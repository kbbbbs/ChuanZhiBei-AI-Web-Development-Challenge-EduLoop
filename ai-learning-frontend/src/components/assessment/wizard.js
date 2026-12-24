import { formatLocalDateTime } from '../../utils/apiHelpers.js'

export const names = { HOMEWORK: '作业', EXAM: '考试' }
export const steps = ['基本信息', '组卷选题', '班级与时间', '确认发布']
export const classSteps = ['选择题卷', '发布说明', '班级与时间', '确认发布']
export const types = {SHORT_ANSWER:'简答题', SINGLE_CHOICE:'单选题', MULTIPLE_CHOICE:'多选题', TRUE_FALSE:'判断题', FILL_BLANK:'填空题'}
export const localPrefix = owner => 'eduloop:assessment:teacher:' + owner + ':'
export const localKey = (owner, kind, id) => localPrefix(owner) + kind + ':' + (id || 'new')
export function pendingKeys(owner) {
  try { return Object.keys(sessionStorage).filter(k=>k.startsWith(localPrefix(owner))) }
  catch { return [] }
}
export const newId = () => crypto.randomUUID?.() ?? Array.from(crypto.getRandomValues(new Uint32Array(4))).join('-')
export const listPath = kind => kind === 'HOMEWORK' ? '/homeworks' : '/exams'
export const wizardPath = (kind, id) => '/assessment-create/' + kind.toLowerCase() + (id ? '/' + id : '')
// Keep the classroom entry point across autosave and refresh, without a free-form return URL.
export function classOrigin(query) {
  if (query.fromClass !== '1') return null
  const {courseId, classId} = query
  if (![courseId, classId].every(v => typeof v === 'string' && /^[1-9]\d*$/.test(v) && Number(v) <= 2147483647)) return null
  return { courseId:Number(courseId), classId:Number(classId) }
}
export const classLink = (kind, origin, sessionId) => ({
  path:'/teaching-classes/' + origin.classId,
  query:{courseId:origin.courseId, tab:listPath(kind).slice(1), sessionId:sessionId || undefined},
})
export function classEntry(path, courseId, classId) {
  return courseId && classId ? {path, query:{courseId, classId, fromClass:'1'}} : path
}
export const showTime = date => date?.replace('T',' ').slice(0,16) || '尚未设置'
export function makeDraft() {
  return { courseId:null, classId:null, name:'', description:'', mode:'NEW', paperId:null, questions:[],
    startTime:null, endTime:null, durationMinutes:60, maxScreenSwitches:3, disableClipboard:false, publishNotice:false }
}
export function newInline(type='SHORT_ANSWER') {
  const labels = type === 'TRUE_FALSE' ? ['正确','错误'] :
    type.endsWith('_CHOICE') ? ['', '', '', ''] : []
  return { requiredAnswer:true, score:10, inlineQuestion:{
    content:'', type, difficulty:'MEDIUM', knowledgePoint:'', status:'ACTIVE', analysis:'',
    options: labels.map((optionContent,i)=>({optionKey:String.fromCharCode(65+i), optionContent, sortOrder:i+1})),
    answers: labels.length ? [] : [{answerContent:'',sortOrder:1}],
  }}
}
export function finishAt(p,kind) {
  if (kind === 'HOMEWORK') return p.endTime
  if (!p.startTime || !p.durationMinutes) return null
  const date = new Date(p.startTime)
  date.setMinutes(date.getMinutes()+Number(p.durationMinutes))
  return formatLocalDateTime(date)
}
export function checkStep(step,p,kind,now=Date.now()) {
  if (step === 1) {
    if (!p.courseId) return '请选择所属课程'
    if (!p.name?.trim()) return '请输入'+names[kind]+'名称'
  }
  if (step === 2) {
    if (p.mode==='REUSE') return p.paperId ? '' : '请选择一份已启用的题卷'
    if (!p.questions.length) return '请从题库选题，或添加一道自编题'
    for (const [index,row] of p.questions.entries()) {
      const prefix='第 '+(index+1)+' 题'
      if (!(row.score>0) || !/^\d+(\.\d{1,2})?$/.test(String(row.score))) return prefix+'分值应大于零，最多两位小数'
      const q=row.inlineQuestion
      if (!q) continue
      if (!q.content.trim()) return prefix+'请填写题干'
      if (q.options.some(o=>!o.optionContent.trim())) return prefix+'请填写全部选项或移除空选项'
      if (q.answers.length<(q.type==='MULTIPLE_CHOICE'?2:1) || q.answers.some(a=>!a.answerContent.trim()))
        return prefix+(q.type==='MULTIPLE_CHOICE'?'请至少选择两个正确答案':'请填写或选择答案')
    }
  }
  if (step===3) {
    if (!p.classId) return '请选择教学班'
    const start=Date.parse(p.startTime), end=Date.parse(finishAt(p,kind))
    if (!Number.isFinite(start)) return '请设置开始时间'
    if (kind==='EXAM') {
      if (!Number.isInteger(p.durationMinutes)||p.durationMinutes<1) return '请填写有效的考试时长'
      if (!Number.isInteger(p.maxScreenSwitches)||p.maxScreenSwitches<0) return '允许切屏次数应为非负整数'
    }
    if (!Number.isFinite(end) || end<=start) return '截止时间应晚于开始时间'
    if (end<=now) return '结束时间已过，请重新安排'
  }
  return ''
}
export function pack(p) {
  const data=JSON.parse(JSON.stringify(p))
  for (const name of ['durationMinutes','maxScreenSwitches','classId','courseId','paperId'])
    if (data[name]==='') data[name]=null
  for (const name of ['startTime','endTime']) data[name]=formatLocalDateTime(data[name])
  data.questions.forEach((q,i)=>{
    q.sortOrder=i+1
    if(q.score==='')q.score=null
  })
  return data
}

// Mutations arriving during a write must be sent with the revision it returns.
export function queueSaves(dirty, write) {
  let active
  return () => {
    if (!active) active=(async()=>{
      while (dirty()) await write()
    })().finally(()=>{active=null})
    return active
  }
}
