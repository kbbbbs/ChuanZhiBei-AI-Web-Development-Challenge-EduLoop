<template>
  <form v-if="config?.options?.length" @submit.prevent="submit">
    <fieldset :disabled="locked">
      <legend>{{ config.prompt }}</legend>
      <div class="choices" :class="{ paired: config.options.length >= 4 }">
        <label v-for="option in config.options" :key="option.id" :class="{ selected: choice === option.id }">
          <input :name="name" type="radio" :value="option.id" :checked="choice === option.id" @change="choose(option.id)">
          <span>{{ option.label }}</span>
        </label>
      </div>
      <el-button v-if="!locked" native-type="submit" type="primary" :disabled="!choice">提交预测</el-button>
    </fieldset>
  </form>
  <p v-else role="status">此活动暂不可用。{{ fallback }}</p>
</template>

<script setup>
import { ref, useId } from 'vue'

const props = defineProps({ config: Object, fallback: String, locked: Boolean })
const emit = defineEmits(['interaction', 'submit'])
const choice = ref('')
const name = useId()

function choose(id) {
  if (choice.value === id) return
  choice.value = id
  emit('interaction', id)
}

function submit() {
  if (!props.locked && choice.value) emit('submit', { optionId: choice.value })
}
</script>

<style scoped>
fieldset { margin: 0; padding: 0; border: 0; min-inline-size: 0; }
legend { padding: 0; font-weight: 600; overflow-wrap: anywhere; color: var(--text-strong); font-size: var(--text-lg); line-height: 1.7; }
.choices { display: grid; gap: 8px; margin-block: 14px 16px; }
.choices.paired { grid-template-columns: repeat(auto-fit, minmax(min(100%, max(44%, 196px)), 1fr)); }
fieldset:disabled .choices { margin-bottom: 0; }
label { display: flex; gap: 10px; align-items: center; min-height: 46px; padding: 9px 12px; overflow-wrap: anywhere;
  border: 1px solid var(--line-default); border-radius: 6px; background: var(--surface-base);
  color: var(--text-body); cursor: pointer; font-size: 1rem; line-height: 1.6; }
input { flex-shrink: 0; width: 16px; height: 16px; margin: 0; accent-color: var(--accent); }
fieldset:disabled label { cursor: default; }
fieldset:not(:disabled) label:hover { border-color: var(--accent); }
label.selected { color: var(--accent); border-color: var(--accent); background: var(--surface-accent); font-weight: 600; }
label:focus-within { outline: 2px solid var(--focus-ring); outline-offset: 2px; }
</style>
