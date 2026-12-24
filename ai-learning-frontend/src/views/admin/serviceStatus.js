import { Connection, EditPen, Picture, Search } from '@element-plus/icons-vue'
import { MODEL_ROLES, ROLE_META, configurationState, checkLabel, checkStatusLabel } from '@/utils/modelConfig'

const definitions = {
  generation: {icon:EditPen, use:'备课、出题与课程问答', tests:['TEXT','JSON_OBJECT','STREAM','CONTEXT_SAMPLE']},
  planning: {icon:Connection, use:'分析教学意图与安排执行步骤', tests:['TEXT','JSON_OBJECT','STREAM','CONTEXT_SAMPLE']},
  embedding: {icon:Search, use:'从课程资料中检索相关片段', tests:['EMBEDDING']},
  ocr: {icon:Picture, use:'识别扫描页、插图与公式', tests:['OCR_IMAGE']},
}

// The status endpoint describes the active worker. Never infer inheritance from identical names.
export function capabilities(data,loading) {
  return MODEL_ROLES.map(role=>{
    const rows=data.filter(r=>r?.role===role)
    const active=rows.length===1?rows[0]:null
    const implemented=active?.adapterImplemented===true
    const configured=active?.configuration==='CONFIGURED_UNVERIFIED'
    const canProbe=!!(configured && implemented && !loading)
    const config=loading?'读取中…':!active?'缺少状态，请刷新':!implemented?'适配器不可用':
      configured?'已配置':configurationState(active).label
    let origin=''
    if(role==='planning' && active?.inheritsGeneration===true) origin='继承内容生成'
    if(role==='planning' && active?.inheritsGeneration===false) origin='独立配置'
    return {role,...definitions[role],title:ROLE_META[role].title,config,canProbe,origin,
      name:typeof active?.model==='string' && active.model.trim()?active.model:'—'}
  })
}

// Only decode complete, known service codes. Never display response bodies or provider errors.
function failedCheckHint(code) {
  switch (code) {
    case 'MODEL_HTTP_401': return 'HTTP 401 · 核对本服务的访问凭证是否有效。'
    case 'MODEL_HTTP_402': return 'HTTP 402 · 请到服务商控制台核对账户计费状态、可用额度和模型授权。'
    case 'MODEL_HTTP_403': return 'HTTP 403 · 核对账户权限、模型授权和访问范围。'
    case 'MODEL_HTTP_404': return 'HTTP 404 · 核对服务地址、接口路径和模型名称。'
    case 'MODEL_HTTP_429': return 'HTTP 429 · 请稍后重试，并核对调用频率和可用额度。'
    case 'MODEL_HTTP_500': case 'MODEL_HTTP_502': case 'MODEL_HTTP_503': case 'MODEL_HTTP_504':
      return 'HTTP '+code.slice(-3)+' · 检查服务商和网关状态，稍后重试。'
    case 'MODEL_TIMEOUT': return '请求超时，请检查服务连通性和超时设置。'
    case 'UNEXPECTED_RESPONSE': return '样本结果不符合要求，请核对模型能力和接口格式。'
    case 'MODEL_CALL_FAILED': return '调用未完成，请核对服务地址和网络连接。'
    default: return '样本未通过，请核对当前模型设置后重试。'
  }
}

export function probeSummary(role,entry,busy) {
  const retry=label=>({label,tone:'problem',button:'重试检测'})
  if (busy) return {label:'检测中',tone:'waiting'}
  if (!entry) return {label:'未检测',button:'检测此项'}
  const {error,report}=entry
  if (error) return retry([408,504].includes(error.status) || /TIMEOUT/.test(error.errorCode)
    ? '检测超时' : '连接失败，请稍后重试')
  // Treat provider text and unexpected fields as untrusted. Expose only known check labels.
  const invalid=retry('无法核对检测结果')
  if (report?.role!==role || !Array.isArray(report.checks)) return invalid
  if (report.status==='SKIPPED') return retry('未执行，请刷新配置')
  const names=definitions[role].tests
  const checks=report.checks
  if (!['PASS','FAIL'].includes(report.status) || !checks.length ||
      new Set(checks.map(c=>c?.name)).size!==checks.length ||
      checks.some(c=>!names.includes(c?.name)||!['PASS','FAIL','SKIPPED'].includes(c.status))) return invalid
  const passed=report.status==='PASS'
  if (passed && (checks.length!==names.length || checks.some(c=>c.status!=='PASS'))) return invalid
  const timeout=checks.some(c=>c.status==='FAIL' && c.detail==='MODEL_TIMEOUT')
  const state=passed?{label:'检测通过',tone:'ok',button:'重新检测'}:
    retry(timeout?'检测超时':'检测未通过')
  return {...state, checks:checks.map(c=>({
    name:c.name,label:checkLabel(c.name),status:checkStatusLabel(c.status),
    hint:c.status==='FAIL'?failedCheckHint(c.detail):'',
    duration:c.status!=='SKIPPED' && Number.isSafeInteger(c.latencyMs) && c.latencyMs>=0?' · '+c.latencyMs+' ms':'',
  }))}
}
