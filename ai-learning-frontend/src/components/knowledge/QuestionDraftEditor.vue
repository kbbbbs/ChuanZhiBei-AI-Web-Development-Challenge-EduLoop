<template>
  <el-dialog :model-value="true" title="编辑题目" width="min(660px, calc(100% - 24px))"
    top="6vh" :close-on-click-modal="false" @close="$emit('cancel')">
    <el-form label-position="top">
      <el-form-item label="题干">
        <el-input v-model="draft.content" type="textarea" :rows="3" maxlength="500" show-word-limit />
      </el-form-item>
      <el-form-item :label="types[draft.type]+' · 难度'">
        <el-radio-group v-model="draft.difficulty">
          <el-radio-button value="EASY">简单</el-radio-button>
          <el-radio-button value="MEDIUM">中等</el-radio-button>
          <el-radio-button value="HARD">困难</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <template v-if="choice">
        <p>选项与答案 · {{ multi?'勾选正确选项':'选择一个正确选项' }}</p>
        <div v-for="(option,i) in options" :key="option.key" class="option">
          <el-checkbox v-if="multi" v-model="keys" :value="option.key">{{ letter(i) }}</el-checkbox>
          <el-radio v-else v-model="single" :value="option.key">{{ letter(i) }}</el-radio>
          <el-input v-model="option.text" :aria-label="'选项 '+letter(i)" maxlength="300" />
          <el-button v-if="!binary" link :disabled="options.length<=2" @click="remove(i)">移除</el-button>
        </div>
        <el-button v-if="!binary" link type="primary" :disabled="options.length>=26" @click="add">添加选项</el-button>
      </template>
      <el-form-item v-else label="参考答案">
        <el-input v-for="(a,i) in draft.answers" :key="i" v-model="a.answerContent" type="textarea" :rows="2" maxlength="500" :aria-label="'参考答案 '+(i+1)" />
      </el-form-item>
      <el-form-item label="解析">
        <el-input v-model="draft.analysis" type="textarea" :rows="2" maxlength="1000" show-word-limit />
      </el-form-item>
      <el-form-item label="知识点">
        <el-input v-model="draft.knowledgePoint" maxlength="200" />
      </el-form-item>
      <p v-if="error" role="alert">{{ error }}</p>
    </el-form>
    <template #footer>
      <el-button @click="$emit('cancel')">取消</el-button>
      <el-button type="primary" @click="confirm">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { types } from '@/components/assessment/wizard'

const props=defineProps({item:{type:Object,required:true}})
const emit=defineEmits(['confirm','cancel'])
const draft=reactive(JSON.parse(JSON.stringify(props.item)))
const binary=draft.type==='TRUE_FALSE'
const multi=draft.type==='MULTIPLE_CHOICE'
const choice=binary || multi || draft.type==='SINGLE_CHOICE'
const error=ref('')
const letter=i=>String.fromCharCode(65+i)
if (!draft.answers?.length) draft.answers=[{answerContent:'',sortOrder:1}]
const keys=ref(draft.answers.map(a=>a.answerContent))
const single=ref(keys.value[0])
const options=ref((draft.options || []).map((o,i)=>({key:o.optionKey || letter(i),text:o.optionContent || ''})))
let nextKey=0
function add() {
  options.value.push({key:'new-'+(++nextKey),text:''})
}
if (choice) {
  if (binary && options.value.length!==2) options.value=[{key:'A',text:'正确'},{key:'B',text:'错误'}]
  while (options.value.length<2) add()
}
function remove(index) {
  const [removed]=options.value.splice(index,1)
  if (single.value===removed.key) single.value=null
  keys.value=keys.value.filter(key=>key!==removed.key)
}
function confirm() {
  if (!draft.content?.trim()) {error.value='请填写题干';return}
  if (choice) {
    if (options.value.some(o=>!o.text.trim())) {error.value='请补全选项或移除空选项';return}
    draft.options=options.value.map((o,i)=>({optionKey:letter(i),optionContent:o.text,sortOrder:i+1}))
    const selected=multi?keys.value:[single.value]
    draft.answers=draft.options.filter((_,i)=>selected.includes(options.value[i].key))
      .map((o,i)=>({answerContent:o.optionKey,sortOrder:i+1}))
  }
  if (!draft.answers.length || draft.answers.some(a=>!a.answerContent?.trim())) {
    error.value=choice?'请选择正确答案':'请填写参考答案'
    return
  }
  delete draft.saveError
  emit('confirm',draft)
}
</script>

<style scoped>
.option { display:flex; align-items:center; gap:10px; margin-bottom:10px; }
.option :deep(.el-input) { min-width:0; flex:1; }
.option :is(.el-radio,.el-checkbox) { margin:0; }
[role="alert"] { color:var(--critical); }
</style>
