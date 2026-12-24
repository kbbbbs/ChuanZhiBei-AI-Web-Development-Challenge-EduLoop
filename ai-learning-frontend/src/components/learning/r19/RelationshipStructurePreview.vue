<template>
  <div class="relationship-preview">
    <p v-if="block.objective">{{ block.objective }}</p>
    <p v-if="block.instructions">{{ block.instructions }}</p>

    <div v-if="!structure" class="relationship-fallback" role="status" data-testid="r19-relationship-fallback">
      <p>{{ block.fallback || '该活动暂不可试用，可接着阅读本课时。' }}</p>
    </div>

    <template v-else>
      <div class="relationship-toolbar">
        <el-button size="small" data-testid="r19-relationship-reset" @click="reset">
          恢复初始状态
        </el-button>
      </div>

      <ul v-if="structure.layout === 'tree'" class="relationship-tree" aria-label="树的层级" data-testid="r19-relationship-tree">
        <li
          v-for="row in rows"
          :key="row.node.id"
          class="relationship-tree-row"
          :style="{ '--relationship-depth': Math.min(5, row.depth) }"
        >
          <button
            type="button"
            class="relationship-control relationship-node"
            :class="{ 'is-selected': selectedNode?.id === row.node.id }"
            :data-testid="'r19-relationship-node-' + row.node.id"
            :aria-expanded="canExpand(row.node.id) ? expanded.has(row.node.id) : undefined"
            :aria-pressed="canExpand(row.node.id) ? undefined : selectedNode?.id === row.node.id"
            @click="chooseTreeNode(row.node.id)"
          >
            <span v-if="canExpand(row.node.id)" class="relationship-disclosure" aria-hidden="true">
              {{ expanded.has(row.node.id) ? '−' : '+' }}
            </span>
            {{ row.node.label }}
          </button>

          <button
            v-if="row.edge"
            type="button"
            class="relationship-control relationship-edge"
            :aria-pressed="selectedEdge?.id === row.edge.id"
            :data-testid="'r19-relationship-edge-' + row.edge.id"
            @click="select('edge', row.edge.id)"
          >
            {{ row.edge.label }}
          </button>
        </li>
      </ul>

      <template v-else>
        <div
          class="relationship-graph"
          :style="chartLimits"
          aria-hidden="true"
          data-testid="r19-relationship-graph"
        >
          <span
            v-for="edge in graph.edges"
            :key="edge.id"
            class="relationship-line"
            :class="{ 'is-active': selectedEdge?.id === edge.id, 'is-loop': edge.loop }"
            :style="edgeStyle(edge)"
          />
          <span
            v-for="point in graph.nodes"
            :key="point.id"
            class="relationship-point"
            :class="{ 'is-active': highlightedNodes.has(point.id) }"
            :style="positionStyle(point)"
          >
            {{ point.order }}
          </span>
        </div>

        <div class="relationship-options" role="group" aria-label="选择节点">
          <button
            v-for="(node, index) in structure.nodes"
            :key="node.id"
            type="button"
            class="relationship-control relationship-node"
            :class="{ 'is-selected': selectedNode?.id === node.id }"
            :aria-pressed="selectedNode?.id === node.id"
            :data-testid="'r19-relationship-node-' + node.id"
            @click="select('node', node.id)"
          >
            {{ index + 1 }}. {{ node.label }}
          </button>
        </div>

        <div v-if="structure.edges.length" class="relationship-options" role="group" aria-label="选择连线">
          <button
            v-for="edge in structure.edges"
            :key="edge.id"
            type="button"
            class="relationship-control relationship-edge"
            :aria-pressed="selectedEdge?.id === edge.id"
            :data-testid="'r19-relationship-edge-' + edge.id"
            @click="select('edge', edge.id)"
          >
            {{ nodeLabel(edge.source) }} → {{ nodeLabel(edge.target) }}：{{ edge.label }}
          </button>
        </div>
      </template>

      <output class="relationship-result" data-testid="r19-relationship-result" aria-live="polite">
        <template v-if="selectedEdge">
          <strong>{{ selectedEdge.label }}</strong>
          <span>{{ nodeLabel(selectedEdge.source) }} → {{ nodeLabel(selectedEdge.target) }}</span>
        </template>
        <template v-else-if="selectedNode">
          <strong>{{ selectedNode.label }}</strong>
          <span v-if="selectedNode.description">{{ selectedNode.description }}</span>
        </template>
        <span v-else>选择节点或连线查看细节。</span>
      </output>
    </template>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import {
  prepareRelationshipStructure,
  relationshipGraphLayout,
  visibleRelationshipTree
} from './relationshipStructure'

const props = defineProps({
  block: { type: Object, required: true },
  limits: { type: Object, required: true }
})
const emit = defineEmits(['interaction', 'reset'])

const structure = computed(() => {
  try {
    if (props.block.componentId !== 'relationship-structure' || props.block.componentVersion !== 1) return null
    return prepareRelationshipStructure(props.block.config, props.limits)
  } catch {
    return null
  }
})
const expanded = ref(new Set())
const selection = ref(null)
const selectedNode = computed(() => selection.value?.kind === 'node'
  ? structure.value?.nodesById.get(selection.value.id) : undefined)
const selectedEdge = computed(() => selection.value?.kind === 'edge'
  ? structure.value?.edgesById.get(selection.value.id) : undefined)
const highlightedNodes = computed(() => {
  if (selectedEdge.value) return new Set([selectedEdge.value.source, selectedEdge.value.target])
  return selectedNode.value ? new Set([selectedNode.value.id]) : new Set()
})
const rows = computed(() => structure.value?.layout === 'tree'
  ? visibleRelationshipTree(structure.value, expanded.value) : [])
const graph = computed(() => structure.value?.layout === 'graph'
  ? relationshipGraphLayout(structure.value.nodes, structure.value.edges) : null)
const chartLimits = computed(() => ({
  '--relationship-graph-desktop': chartSize(props.limits.layout?.desktopChartHeightPx, 280) + 'px',
  '--relationship-graph-mobile': chartSize(props.limits.layout?.mobileChartHeightPx, 248) + 'px'
}))

function chartSize(configured, cap) {
  return Number.isFinite(configured) && configured > 0 ? Math.min(cap, configured) : cap
}

function nodeLabel(id) {
  return structure.value?.nodesById.get(id)?.label || ''
}

function select(kind, id) {
  if (selection.value?.kind === kind && selection.value.id === id) return
  selection.value = { kind, id }
  emit('interaction', id)
}

function canExpand(id) {
  return !!structure.value?.children.get(id)?.length
}

function chooseTreeNode(id) {
  select('node', id)
  if (canExpand(id)) {
    const updated = new Set(expanded.value)
    if (updated.has(id)) updated.delete(id)
    else updated.add(id)
    expanded.value = updated
  }
}

function reset() {
  expanded.value = new Set(structure.value?.initialExpanded || [])
  selection.value = null
  emit('reset')
}

function positionStyle(item) {
  return { left: item.x + '%', top: item.y + '%' }
}

function edgeStyle(edge) {
  return edge.loop
    ? positionStyle(edge)
    : { ...positionStyle(edge), width: edge.width + '%', transform: 'rotate(' + edge.angle + 'deg)' }
}

watch(structure, reset, { immediate: true })
</script>

<style scoped>
.relationship-preview {
  display: grid;
  gap: var(--space-3, 12px);
  min-width: 0;
  overflow-wrap: anywhere;
}
.relationship-preview p { margin: 0; }
.relationship-tree {
  display: grid;
  gap: var(--space-2, 8px);
  margin: 0;
  padding: 0;
  list-style: none;
}
.relationship-tree-row, .relationship-options {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  min-width: 0;
  gap: var(--space-2, 8px);
}
.relationship-tree-row {
  padding-inline-start: calc(var(--relationship-depth) * 10px);
}
.relationship-control {
  display: inline-flex;
  align-items: center;
  min-height: 36px;
  max-width: 100%;
  padding: 4px 9px;
  gap: 6px;
  font: inherit;
  text-align: start;
  overflow-wrap: anywhere;
  background: var(--el-fill-color-blank);
  color: var(--el-text-color-primary);
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  cursor: pointer;
}
.relationship-control:hover, .relationship-control.is-selected, .relationship-control[aria-pressed='true'] {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary-dark-2);
}
.relationship-control:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}
.relationship-disclosure {
  min-width: 1ch;
  font-weight: 700;
  color: var(--el-color-primary-dark-2);
}
.relationship-result, .relationship-fallback {
  display: grid;
  gap: 4px;
  padding: var(--space-2, 8px) var(--space-3, 12px);
  background: var(--el-fill-color-light);
  border-radius: var(--el-border-radius-base);
}
.relationship-fallback { border-inline-start: 3px solid var(--el-color-warning); }
.relationship-graph {
  position: relative;
  isolation: isolate;
  justify-self: center;
  width: min(100%, var(--relationship-graph-desktop));
  aspect-ratio: 1;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  overflow: hidden;
}
.relationship-line {
  position: absolute;
  height: 1px;
  transform-origin: left center;
  color: var(--el-text-color-secondary);
  background: currentColor;
}
.relationship-line:not(.is-loop)::after {
  position: absolute;
  inset: 0 16px auto auto;
  width: 0;
  height: 0;
  border-top: 4px solid transparent;
  border-bottom: 4px solid transparent;
  border-left: 6px solid currentColor;
  transform: translateY(-50%);
  content: '';
}
.relationship-line.is-loop {
  background: none;
  border: 1px solid currentColor;
  width: 21px;
  height: 20px;
  border-radius: 50%;
  transform: translate(-50%, -90%);
}
.relationship-line.is-active {
  z-index: 1;
  color: var(--el-color-primary);
  height: 3px;
}
.relationship-line.is-loop.is-active { height: 20px; border-width: 2px; }
.relationship-point {
  position: absolute;
  z-index: 2;
  display: grid;
  place-items: center;
  width: clamp(13px, 8%, 20px);
  aspect-ratio: 1;
  transform: translate(-50%, -50%);
  color: var(--el-text-color-primary);
  font-size: 10px;
  line-height: 1;
  border: 1px solid var(--el-border-color);
  border-radius: 50%;
  background: var(--el-fill-color-blank);
}
.relationship-point.is-active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary-dark-2);
}
@media (max-width: 600px) {
  .relationship-graph { width: min(100%, var(--relationship-graph-mobile)); }
  .relationship-tree-row { padding-inline-start: calc(var(--relationship-depth) * 6px); }
}
</style>
