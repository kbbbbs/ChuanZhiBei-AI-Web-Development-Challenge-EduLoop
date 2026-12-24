<template>
  <div v-if="items.length" class="sort-match">
    <ol v-if="config.mode === 'order'" aria-label="待排序对象">
      <li v-for="(id, index) in order" :key="id" :draggable="!locked" @dragstart="drag(id, $event)" @dragend="finishDrag"
        @dragover.prevent @drop.prevent="dropOrder(index)">
        <span>{{ itemLabel(id) }}</span>
        <div class="move-buttons">
          <button type="button" :disabled="locked || index === 0" :aria-label="'上移 ' + itemLabel(id)" @click="move(id, index - 1)">上移</button>
          <button type="button" :disabled="locked || index === order.length - 1" :aria-label="'下移 ' + itemLabel(id)" @click="move(id, index + 1)">下移</button>
        </div>
      </li>
    </ol>
    <template v-else>
      <ul class="matching-items" aria-label="选择每个对象的目标">
        <li v-for="item in items" :key="item.id" :draggable="!locked" @dragstart="drag(item.id, $event)" @dragend="finishDrag">
          <label>
            <span>{{ item.label }}</span>
            <select :value="pairs[item.id] || ''" :disabled="locked" @change="assign(item.id, $event.target.value)">
              <option value="">请选择目标</option>
              <option v-for="target in config.targets" :key="target.id" :value="target.id">{{ target.label }}</option>
            </select>
          </label>
        </li>
      </ul>
      <div class="targets" aria-label="拖放目标">
        <div v-for="target in config.targets" :key="target.id" @dragover.prevent @drop.prevent="dropPair(target.id)">
          <strong>{{ target.label }}</strong>
          <span>{{ items.filter(item => pairs[item.id] === target.id).map(item => item.label).join('、') }}</span>
        </div>
      </div>
    </template>
    <p v-if="matchedTwice" role="status">一对一匹配中，每个目标只能使用一次。</p>
    <p v-if="lastChange" class="sr-status" aria-live="polite">{{ lastChange }}</p>
    <el-button type="primary" size="small" :disabled="locked || !ready" @click="submit">提交作答</el-button>
    <el-button size="small" :disabled="locked" @click="reset">重置排列</el-button>
  </div>
  <p v-else role="status">此活动暂不可用。{{ fallback }}</p>
</template>

<script setup>
import { computed, ref } from 'vue'

const props = defineProps({ config: Object, fallback: String, locked: Boolean })
const emit = defineEmits(['interaction', 'reset', 'submit'])
const items = computed(() => props.config?.items || [])
const order = ref(items.value.map(item => item.id))
const pairs = ref(Object.create(null))
const lastChange = ref('')
let dragged
const itemLabel = id => items.value.find(item => item.id === id)?.label || id
const assigned = computed(() => items.value.map(item => pairs.value[item.id]).filter(Boolean))
const matchedTwice = computed(() => props.config.mode === 'match' && new Set(assigned.value).size !== assigned.value.length)
const ready = computed(() => props.config.mode === 'order'
  || assigned.value.length === items.value.length && !matchedTwice.value)

function move(id, position) {
  if (props.locked) return
  const current = order.value.indexOf(id)
  if (current < 0 || current === position || position < 0 || position >= order.value.length) return
  order.value.splice(current, 1)
  order.value.splice(position, 0, id)
  lastChange.value = itemLabel(id) + '已移到第 ' + (position + 1) + ' 位'
  emit('interaction', id)
}

function assign(id, target) {
  if (props.locked || (pairs.value[id] || '') === target) return
  pairs.value[id] = target
  if (target) emit('interaction', id)
}

function drag(id, event) {
  if (props.locked) return
  dragged = id
  event.dataTransfer.setData('text/plain', id)
  event.dataTransfer.effectAllowed = 'move'
}

function finishDrag() { dragged = null }

function dropOrder(index) {
  if (dragged) move(dragged, index)
  dragged = null
}

function dropPair(target) {
  if (dragged) assign(dragged, target)
  dragged = null
}

function submit() {
  if (!ready.value || props.locked) return
  emit('submit', props.config.mode === 'order'
    ? { order: [...order.value] }
    : { pairs: items.value.map(item => ({ itemId: item.id, targetId: pairs.value[item.id] })) })
}

function reset() {
  order.value = items.value.map(item => item.id)
  pairs.value = Object.create(null)
  lastChange.value = ''
  emit('reset')
}
</script>

<style scoped>
ol { padding-inline-start: 26px; }
li { margin-block: 6px; }
.matching-items { padding: 0; list-style: none; }
.matching-items label, .move-buttons, .targets { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.move-buttons { display: inline-flex; margin-inline-start: 8px; }
button, select { font: inherit; color: inherit; background: var(--el-bg-color); border: 1px solid var(--el-border-color); border-radius: 4px; padding: 4px 8px; }
select { max-width: 100%; }
button:disabled { opacity: .55; }
.targets { margin-block: 10px; }
.targets > div { display: flex; flex-direction: column; padding: 8px 12px; min-width: 76px; border: 1px dashed var(--el-border-color); border-radius: 6px; overflow-wrap: anywhere; }
.sr-status { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
</style>
