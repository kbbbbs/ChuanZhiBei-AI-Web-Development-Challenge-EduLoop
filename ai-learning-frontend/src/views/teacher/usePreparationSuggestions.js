import { onBeforeUnmount, ref } from 'vue'
import { suggestPreparationSettings } from '@/api/preparation'
import { requireSuccess } from '@/utils/apiHelpers'

const fields = { audience: '目标对象', totalHours: '总学时', chapterCount: '章节数', lessonsPerChapter: '每章课时数',
  teachingGoals: '教学目标', extraInstructions: '补充要求', countPerChapter: '每章题数' }

export function usePreparationSuggestions(config) {
  const pending = ref(false)
  const note = ref(null)
  let run
  function cancel() {
    run?.abort()
    run = null
    pending.value = false
    note.value = null
  }
  function skip() {
    cancel()
    note.value = { message: '已使用默认设置，可直接修改。' }
  }
  onBeforeUnmount(cancel)
  async function suggest(courseId) {
    cancel()
    // Prepare defaults before the request. Skipping can reveal the form immediately.
    config.audience = '初次学习本课程的学生'
    config.teachingGoals = `理解《${config.title}》的核心概念，能结合实例说明并运用所学方法。`
    config.extraInstructions = '结合实例讲解，安排课堂练习，在课时末总结关键知识点。'
    const controller = new AbortController()
    run = controller
    pending.value = true
    try {
      const {data} = requireSuccess(await suggestPreparationSettings(courseId, controller.signal))
      if (run !== controller) return
      const values = data?.settings || {}
      for (const key of ['audience','teachingGoals','extraInstructions']) {
        if (typeof values[key] === 'string' && values[key].trim()) config[key] = values[key].trim()
      }
      for (const [key,max] of Object.entries({ totalHours:1000, chapterCount:20, lessonsPerChapter:10, countPerChapter:20 })) {
        const target = key === 'countPerChapter' ? config.questionConfig : config
        const input = key === 'countPerChapter' ? values.questionConfig : values
        if (Number.isInteger(input?.[key]) && input[key] > 0 && input[key] <= max) target[key] = input[key]
      }
      const names = Object.keys(fields).filter(key => data?.origins?.[key] === 'MATERIAL').map(key => fields[key])
      note.value = { message:data?.message || '已带入备课建议，可按本次课时修改。', sources:data?.sources?.join('、'), names:names.join('、') }
    } catch {
      if (run === controller) note.value = { message:'未能读取备课建议，已填入默认值，可继续编辑。' }
    } finally {
      if (run === controller) { run = null; pending.value = false }
    }
  }
  return { pending, note, suggest, skip, cancel }
}
