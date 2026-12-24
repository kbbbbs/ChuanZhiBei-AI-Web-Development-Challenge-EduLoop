import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
import { drafts, statusOf } from '@/api/assessmentDrafts'
import { classEntry, classLink, listPath, localKey, makeDraft, newId, pack, queueSaves, wizardPath } from './wizard'

export function useWizardDraft(kind, origin = null) {
  const user = useUserStore(), owner = user.userId, route = useRoute(), router = useRouter()
  const data = reactive(makeDraft()), step = ref(1), id = ref(null), revision = ref(0)
  const ready = ref(false), dirty = ref(false), saving = ref(false), local = ref(false)
  const error = ref(''), conflict = ref(null), savedAt = ref(null), receipt = ref(null)
  const pendingPublish = ref(null), publishing = ref(false)
  const current = () => user.isTeacher && user.userId === owner && !disposed
  const key = () => localKey(owner, kind, id.value || (origin && 'new:'+origin.courseId+':'+origin.classId))
  function checkScope(row) {
    if (!origin) return
    const {courseId, classId} = row.payload || {}
    if (courseId !== origin.courseId || (classId != null && classId !== origin.classId) ||
        (row.courseId != null && row.courseId !== origin.courseId) ||
        (row.classId != null && row.classId !== origin.classId)) {
      throw Error('草稿与当前教学班不匹配，请返回班级核对。')
    }
  }
  let clientDraftId = newId(), epoch=0, timer, disposed=false, loading=false, replacing=false
  const saveText = computed(()=>{
    if (saving.value) return '保存中…'
    if (conflict.value) return '版本冲突'
    if (dirty.value && error.value) return local.value ? '仅本机 · 暂未同步' : '未同步 · 请勿关闭'
    if (dirty.value) return '等待保存'
    if (!id.value) return '编辑后自动保存'
    return '已保存' + (savedAt.value ? ' · '+new Date(savedAt.value).toLocaleTimeString('zh-CN',{hour12:false}) : '')
  })
  const snapshot = () => ({step:step.value, payload:pack(data)})
  const forget = k => { try { sessionStorage.removeItem(k) } catch {} }
  function remember() {
    if (!current()) return
    try {
      sessionStorage.setItem(key(),JSON.stringify({owner,kind,clientDraftId,id:id.value,revision:revision.value,...snapshot()}))
      local.value=true
    } catch { local.value=false }
  }
  function put(snapshot) {
    loading=true
    Object.assign(data,makeDraft(),snapshot.payload)
    step.value=snapshot.step
    loading=false
  }
  function accept(row) {
    id.value=row.id
    revision.value=row.revision
    savedAt.value=row.savedAt || Date.now()
    clientDraftId=row.clientDraftId
  }
  function published(row) {
    clearTimeout(timer)
    dirty.value=false
    forget(key())
    receipt.value=row
    pendingPublish.value=null
    error.value=''
  }
  async function init(defaults) {
    const from=route.params.draftId
    id.value=from ? Number(from) : null
    if (from && (!Number.isSafeInteger(id.value) || id.value<=0)) throw Error('草稿编号无效')
    let cached
    try { cached=JSON.parse(sessionStorage.getItem(key())) } catch {}
    if (cached?.owner!==owner || cached.kind!==kind || cached.id!==id.value) cached=null
    let remote
    if (id.value) {
      remote=await drafts.get(id.value)
      if (!current()) return
      if (remote.kind!==kind || remote.id!==id.value) throw Error('这份草稿与当前入口不匹配')
      checkScope(remote)
      accept(remote)
      if (remote.status==='PUBLISHED') return published(remote)
      if (remote.status!=='EDITING') {
        forget(key())
        throw Error('草稿已放弃，无法继续编辑')
      }
      put(remote)
    } else put({step:1,payload:defaults})
    if (cached && (!remote || remote.clientDraftId===cached.clientDraftId)) {
      checkScope(cached)
      clientDraftId=cached.clientDraftId
      put(cached)
      dirty.value=local.value=true
      if (remote && remote.revision!==cached.revision) {
        // Editing the local copy again must not implicitly accept the remote revision.
        revision.value=cached.revision
        conflict.value=remote
        error.value='有新的线上版本，请先核对两份内容'
      } else error.value='已恢复本机未同步的输入，请重试保存'
    }
    ready.value=true
  }
  watch([data,step],()=>{
    if (loading||!ready.value||!current()||receipt.value) return
    epoch++
    dirty.value=true
    clearTimeout(timer)
    remember()
    if (conflict.value || pendingPublish.value) return
    if (!error.value) timer=setTimeout(retry,1500)
  },{deep:true,flush:'sync'})
  async function syncConflict() {
    conflict.value={status:'UNKNOWN'}
    try {
      const row=await drafts.get(id.value)
      checkScope(row)
      if(row.status==='PUBLISHED') return published(row)
      conflict.value=row
    } catch(e) { error.value=e.message || '无法读取线上版本，请稍后重试' }
  }
  const flush = queueSaves(()=>current() && dirty.value && !conflict.value, async()=>{
    const sent=epoch, body=snapshot(), before=key(), creating=!id.value
    checkScope(body)
    const row=creating ? await drafts.create({clientDraftId,kind,...body})
      : await drafts.update(id.value,{expectedRevision:revision.value,...body})
    if(!current())return
    if (row.status==='PUBLISHED') return published(row)
    if (row.status!=='EDITING') throw Error('这份草稿已经关闭')
    // A retried insert can find the same draft already changed in another window.
    // Move to its stable URL, keeping our old revision until the teacher chooses.
    const replayConflict=creating && row.revision>1
    if (replayConflict) {
      id.value=row.id
      conflict.value=row
    } else accept(row)
    dirty.value=replayConflict || sent!==epoch || !!(creating && row.payload && !sameBody(body,row))
    if (dirty.value) remember()
    else forget(key())
    if (before!==key()) forget(before)
    if (creating && !disposed && !replacing && !route.params.draftId) {
      replacing=true
      try { await router.replace(classEntry(wizardPath(kind,row.id),origin?.courseId,origin?.classId)) } finally { replacing=false }
    }
    if (replayConflict) throw Error('这份草稿已在其他窗口更新')
  })
  async function retry() {
    clearTimeout(timer)
    if (!current() || conflict.value) return false
    if (!dirty.value) return true
    saving.value=true
    error.value=''
    try {
      await flush()
      return !dirty.value && !conflict.value
    } catch(e) {
      if (!current()) return false
      error.value=e.message
      if (statusOf(e)===409 && id.value) await syncConflict()
      if (dirty.value) remember()
      return false
    } finally { saving.value=false }
  }
  function useRemote() {
    const row=conflict.value
    if (!row || row.status!=='EDITING' || !window.confirm('使用线上版本将清除本窗口未同步的修改，继续吗？')) return
    accept(row)
    put(row)
    conflict.value=null
    dirty.value=false
    error.value=''
    forget(key())
  }
  async function keepLocal() {
    const row=conflict.value
    if (row?.status!=='EDITING'||!window.confirm('确认以本窗口内容替换已核对的线上版本？'))return
    accept(row)
    conflict.value=null
    await retry()
  }
  const listTarget = () => origin ? classLink(kind,origin) :
    {path:listPath(kind),query:data.classId ? {courseId:data.courseId,classId:data.classId} : {}}
  async function exit() {
    if (await retry()) await router.push(listTarget())
  }
  async function discard() {
    if (!window.confirm('放弃后无法再从工作台恢复，确定放弃这份草稿吗？')) return
    clearTimeout(timer)
    if (saving.value) await retry()
    if (conflict.value) return
    try {
      if (id.value) await drafts.discard(id.value,revision.value)
      dirty.value=false
      forget(key())
      await router.push(listTarget())
    } catch(e) {
      error.value=e.message
      if(statusOf(e)===409)await syncConflict()
    }
  }
  const reconnect=()=>{ if (dirty.value && !conflict.value) retry() }
  function beforeClose(e) {
    if (dirty.value||publishing.value) { e.preventDefault(); e.returnValue='' }
  }
  window.addEventListener('beforeunload',beforeClose)
  window.addEventListener('online',reconnect)
  onBeforeUnmount(()=>{
    disposed=true
    clearTimeout(timer)
    window.removeEventListener('beforeunload',beforeClose)
    window.removeEventListener('online',reconnect)
  })
  onBeforeRouteLeave(async()=>{
    if (!current())return true
    if(publishing.value)return false
    if(!dirty.value)return true
    if (!error.value && !conflict.value) {
      // Leave navigation is already pending. Do not redirect it back into this draft.
      replacing=true
      try { if(await retry())return true } finally {replacing=false}
    }
    return window.confirm('当前输入尚未同步，离开后可能丢失。仍要离开吗？')
  })
  onBeforeRouteUpdate((to,from)=>replacing || (to.path===from.path &&
    ['courseId','classId','fromClass'].every(k=>to.query[k]===from.query[k])))
  return {data,step,id,revision,ready,dirty,saving,error,conflict,saveText,receipt,pendingPublish,publishing,
    init,retry,exit,discard,syncConflict,useRemote,keepLocal,published}
}

// Ignore JSON property order. Servers may normalize dates or omit null fields.
function sameBody(sent,row) {
  const stable=(value)=>Array.isArray(value) ? value.map(stable) : value && typeof value==='object'
    ? Object.fromEntries(Object.keys(value).sort().filter(k=>value[k]!=null).map(k=>[k,stable(value[k])])) : value
  return row.step===sent.step && JSON.stringify(stable(pack({...makeDraft(),...row.payload})))===JSON.stringify(stable(sent.payload))
}
