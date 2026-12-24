import { positiveId, documentContext, preparationContext } from '../teacher/courseHandoff.js'
import { wizardPath } from '../../components/assessment/wizard.js'

export const buckets = { TODO:'教学待办', PROCESSING:'处理中', UPCOMING:'近期安排' }
export const kinds = {
  DOCUMENT:'课程资料', PREPARATION:'智能备课', QUESTION_TASK:'AI 出题',
  EXAM_DRAFT:'考试草稿', HOMEWORK_DRAFT:'作业草稿', EXAM_SESSION:'考试', HOMEWORK_SESSION:'作业',
  EXAM_GRADING:'考试阅卷', HOMEWORK_GRADING:'作业批改',
}
export const isGrading = item => item.kind.endsWith('_GRADING')
export const totals = (data,bucket) => Number.isSafeInteger(data?.counts?.[bucket]) ? data.counts[bucket] : null
export const canPoll = (data,hidden) => !hidden && (totals(data,'PROCESSING')>0 ||
  (totals(data,'PROCESSING')===null && data?.items?.some(row=>row.bucket==='PROCESSING')===true))

export function navigationLabel(row) {
  if (row.kind.endsWith('_DRAFT')) return '继续创建'
  if (row.kind.endsWith('_SESSION')) return '查看安排'
  if (isGrading(row)) return '去批改'
  if (row.bucket==='PROCESSING') return '查看进度'
  if (row.kind==='QUESTION_TASK') return '审核题目'
  if (row.kind==='PREPARATION') return row.target?.unbound ? '关联课程' : '继续备课'
  return '核对资料'
}

// Never execute a server-supplied URL or carry prompt text, drafts or answers into a query.
export function targetFor(row) {
  const { kind, target:t, objectId }=row
  if (!Object.hasOwn(kinds,kind) || !t || objectId==null) return null
  const courseId=positiveId(row.courseId), classId=positiveId(row.classId)
  const matches=key=>key!=null && String(key)===String(objectId)
  if (kind==='PREPARATION' && t.unbound===true && row.courseId==null) {
    const projectId=positiveId(t.projectId)
    return matches(projectId) ? {path:'/resource-gen',query:{projectId}} : null
  }
  const id=positiveId(objectId)
  if (kind.endsWith('_DRAFT') && id && matches(t.draftId))
    return {path:wizardPath(kind.split('_')[0],id)}
  if (!courseId) return null
  const path='/courses/'+courseId
  if (kind==='DOCUMENT') {
    const doc=documentContext(t)
    return matches(doc.documentId)?{path,query:{tab:'materials',...doc}}:null
  }
  if (kind==='PREPARATION') {
    const project=preparationContext(t)
    return matches(project.projectId)?{path,query:{tab:'preparation',...project}}:null
  }
  if (kind==='QUESTION_TASK') {
    return matches(t.taskId) && /^[\w:-]{1,128}$/.test(String(t.taskId))
      ? {path,query:{tab:'materials',taskId:String(t.taskId)}}:null
  }
  if (!id || !matches(t.sessionId)) return null
  const exam=kind.startsWith('EXAM_')
  if (isGrading(row)) return {path:exam?'/exams/'+id+'/grading':'/homework/'+id+'/submissions'}
  if (kind.endsWith('_SESSION') && classId)
    return {path:exam?'/exams':'/homeworks',query:{sessionId:id,courseId,classId}}
  return null
}

export function courseRows(rows,scope) {
  const unique=new Map()
  for(const row of rows) {
    if (!row?.key || !Object.hasOwn(kinds,row.kind)) continue
    if (scope.courseId && String(row.courseId)!==String(scope.courseId)) continue
    if (scope.classId && row.classId!=null && String(row.classId)!==String(scope.classId)) continue
    const key = row.kind.endsWith('_DRAFT') && row.objectId ? row.kind + ':' + row.objectId : row.key
    unique.set(key,row)
  }
  return [...unique.values()]
}
