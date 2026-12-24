<template>
  <div class="review-entry">
    <el-button type="primary" plain :icon="Notebook" :loading="checking" @click="review">实验复习卡</el-button>
    <span>先回想，再对照两次结果</span>
  </div>
  <el-dialog v-model="open" title="实验复习卡" append-to-body align-center
    width="min(540px, calc(100% - 24px))" :close-on-click-modal="false">
    <section class="review-body">
      <h3>改变参数后，哪些结果发生了变化？</h3>
      <ul>
        <li v-for="control in controls" :key="control.id">
          {{ control.label }}
          <strong>{{ parameter(control) }}</strong>
        </li>
      </ul>
      <el-button v-if="!revealed" type="primary" plain @click="revealed = true">查看对照</el-button>
      <template v-else>
        <div class="comparisons" role="status">
          <div v-for="(row, index) in rows" :key="index">
            <strong>{{ row.label }}</strong>
            <span>初始</span><span>{{ row.initial }}</span>
            <span>本次</span><b>{{ row.current }}</b>
          </div>
        </div>
        <label>我的结论
          <textarea v-model="note" rows="2" maxlength="280" placeholder="用自己的话写下观察到的规律…" />
        </label>
        <small>仅下载到本机。请勿填写姓名、学号等个人信息。</small>
      </template>
    </section>
    <template v-if="revealed" #footer>
      <el-button type="primary" :icon="Download" :loading="checking" @click="download">下载复习卡</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { Download, Notebook } from '@element-plus/icons-vue'

const props = defineProps({
  controls: Array, values: Object, initialOutputs: Array, outputs: Array, format: Function, verify: Function,
})
const open = ref(false)
const revealed = ref(false)
const checking = ref(false)
const note = ref('')
let active = true
onBeforeUnmount(() => { active = false })

function parameter(item) {
  const value = props.values[item.id]
  return value === item.initial ? props.format(value) + '（未改）' : props.format(item.initial) + ' → ' + props.format(value)
}
const series = output => output.values.map(props.format).join(' → ')
const rows = computed(() => props.outputs.map((output, index) => ({
  label: output.label, initial: series(props.initialOutputs[index]), current: series(output),
})))

async function verify() {
  checking.value = true
  try {
    return await props.verify() && active
  } finally { checking.value = false }
}

async function review() {
  if (!await verify()) return
  revealed.value = false
  open.value = true
}

async function download() {
  if (!await verify() || !open.value) {
    open.value = false
    return
  }
  // Deliberately omit lesson metadata, account data, sources and all answer history.
  const lines = [
    '实验复习卡', '改变参数后，哪些结果发生了变化？', '',
    ...props.controls.map(item => item.label + '  ' + parameter(item)),
    ...rows.value.map(row => '\n' + row.label + '\n初始  ' + row.initial + '\n本次  ' + row.current),
    '', '我的结论', note.value.trim(),
  ]
  const url = URL.createObjectURL(new Blob(['\ufeff', lines.join('\n')], { type: 'text/plain;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = '实验复习卡.txt'
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
</script>

<style scoped>
.review-entry, ul { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; }
.review-entry span, small { color: var(--text-subtle); font-size: var(--text-xs); }
.review-body { color: var(--text-body); line-height: 1.6; max-height: 65dvh; overflow: auto; overflow-wrap: anywhere; padding: 2px; }
h3 { margin: 0; font-size: var(--text-lg); color: var(--text-strong); }
ul { padding: 0; margin: 12px 0 16px; list-style: none; }
li { padding: 6px 10px; background: var(--surface-accent); border-radius: var(--radius-sm); }
li strong, b { color: var(--accent); font-variant-numeric: tabular-nums; }
.comparisons { padding: 4px 14px; background: var(--surface-canvas); border-radius: var(--radius-md); }
.comparisons div { display: grid; grid-template-columns: 3em minmax(0, 1fr); gap: 2px 8px; padding: 10px 0; }
.comparisons div + div { border-top: 1px solid var(--line-default); }
.comparisons strong { grid-column: 1 / -1; margin-bottom: 2px; }
.comparisons span { color: var(--text-subtle); }
label { display: grid; gap: 6px; margin: 14px 0 4px; font-weight: 600; }
textarea { width: 100%; box-sizing: border-box; resize: vertical; font: inherit; font-weight: 400;
  padding: 8px 10px; border: 1px solid var(--line-default); border-radius: var(--radius-md);
  background: var(--surface-base); color: var(--text-body); outline-color: var(--accent); }
</style>
