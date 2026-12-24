const stages = { pending: 'QUEUED', queued: 'QUEUED', parsing: 'PARSING', success: 'COMPLETED', ready: 'COMPLETED' }
export const documentIdOf = document => document?.documentId || document?.id || document?.document_id
export const jobIdOf = document => document?.jobId || document?.latest_job_id || document?.job_id
export function processingVersionOf(document, job) {
  const versions = [document?.processing_version, document?.processingVersion, job?.targetVersion,
    job?.documentVersion, job?.document_version, document?.document_version, document?.documentVersion]
  return versions.map(Number).find(version => Number.isInteger(version) && version > 0) || 1
}
export const isPagedDocument = document => /\.(pdf|pptx)$/i.test(document?.file_name || document?.filename || '') ||
  ['application/pdf', 'application/vnd.openxmlformats-officedocument.presentationml.presentation'].includes(document?.mime_type || document?.mimeType)
export function processingStage(document, job) {
  const value = String(job?.stage || job?.status || document?.processing_state || document?.parse_status || document?.parseStatus || 'QUEUED')
  return stages[value.toLowerCase()] || value.toUpperCase()
}
export function processingDocumentState(document, job) {
  const state = String(job?.documentState || document?.document_state || '').toUpperCase()
  if (state) return state
  const phase = processingStage(document, job)
  if (phase === 'PARTIAL') return 'PARTIAL'
  if (phase === 'COMPLETED') return 'READY'
  return phase
}
export function isProcessingActive(document, job) {
  return ['QUEUED', 'PARSING', 'OCR', 'CHUNKING', 'EMBEDDING'].includes(processingStage(document, job))
}
export function pageNumbers(values) {
  return Array.isArray(values) ? [...new Set(values.map(Number).filter(value => Number.isInteger(value) && value > 0))] : []
}
export function processingError(code, { editable = false } = {}) {
  if (!code) return ''
  if (String(code) === 'FORMULA_STRUCTURE_MISSING') return '这里疑似有公式，但没有识别出公式结构。正文仍可检索，必要时可修改本页文字。'
  if (String(code).startsWith('FORMULA_')) return '公式结构缺失、不完整或超过处理上限。已保留识别原文，本页正文仍可检索。'
  switch (String(code)) {
    case 'MODEL_HTTP_401': case 'MODEL_HTTP_402': case 'MODEL_HTTP_403':
      return '识别请求未获通过，请联系管理员核对识别服务。' +
        (editable ? '可先对照原页修改文字，保存后更新检索内容。' : '')
    case 'MODEL_HTTP_429': return '识别请求受限，请稍后重试。如果仍未恢复，请联系管理员核对识别服务。'
    case 'MODEL_HTTP_500': case 'MODEL_HTTP_502': case 'MODEL_HTTP_503': case 'MODEL_HTTP_504':
      return '识别服务暂时不可用，请稍后重试。'
    case 'VISUAL_IMAGE_UNAVAILABLE': return '原页图片未能保存，该位置未纳入检索。请对照原件重新解析。'
    case 'OCR_OUTPUT_TRUNCATED': return '识别结果被截断，该页未纳入本次检索索引。请核对原页后重试。'
    case 'OCR_CONTENT_FILTERED': return '识别服务过滤了该页内容，该页未纳入本次检索索引。请核对原页后重试。'
    case 'OCR_OUTPUT_INCOMPLETE': return '识别服务未完整返回结果，该页未纳入本次检索索引。请核对原页后重试。'
    case 'OCR_EMPTY_RESULT': return '识别结果为空，该页未纳入本次检索索引。请核对原页后重试。'
  }
  if (String(code).includes('NOT_CONFIGURED') || String(code).includes('CONFIGURATION')) return '识别服务未配置，请联系管理员核对设置后重试。'
  if (String(code).includes('TIMEOUT')) return '处理超时，请稍后重试。'
  if (String(code).includes('ACCESS') || String(code).includes('FORBIDDEN') || String(code).includes('ACTOR')) return '资料访问权限已改变，请重新确认授权。'
  if (String(code).includes('LIMIT') || String(code).includes('TOO_LARGE')) return '资料超过处理限制，请检查文件大小和页数。'
  return '处理未完成，请核对原页并重试。'
}
