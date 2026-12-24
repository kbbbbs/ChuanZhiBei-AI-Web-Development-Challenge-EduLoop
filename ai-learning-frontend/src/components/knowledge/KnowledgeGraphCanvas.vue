<template>
  <div
    ref="stage"
    class="network-wrap"
    :class="{ 'is-presenting': presenting, 'is-entering': entering }"
    data-testid="graph-stage"
    :data-motion-state="motionState"
    :data-layout-state="layoutState"
    :data-presentation="String(presenting)"
    :role="presenting ? 'dialog' : undefined"
    :aria-modal="presenting ? true : undefined"
    :aria-label="presenting ? title : undefined"
    @keydown="onStageKey"
  >
    <header v-if="presenting" class="presentation-heading">
      <div>
        <h2>{{ title }}</h2>
        <p>{{ nodes.length }} 个知识点 · {{ edges.length }} 条关系</p>
      </div>
      <label
        >定位知识点<select
          aria-label="展示模式定位知识点"
          @change="locateInPresentation($event.target.value)"
        >
          <option value="">请选择知识点</option>
          <option v-for="node in nodes" :key="node.id" :value="node.id">
            {{ node.name }}
          </option>
        </select></label
      >
    </header>
    <div class="canvas-instruction">
      <span>{{ panMode ? '拖动任意位置平移 · 点击选择知识点' : '拖动空白处平移 · 拖动节点调整位置' }}</span>
      <span v-if="motionState === 'reduced'">已按系统偏好减少动态</span>
      <span v-else class="zoom-tip">滚轮缩放 · 方向键平移 · 0 复位</span>
    </div>
    <div class="graph-surface" @wheel.capture.stop="onWheel">
      <div
        ref="container"
        class="knowledge-network"
        data-testid="knowledge-network"
        role="group"
        tabindex="0"
        aria-label="知识关系画布，方向键平移，加减键缩放，数字 0 复位。知识点和关系也可在列表中选择"
        @keydown="onCanvasKey"
      ></div>
      <canvas
        ref="effects"
        class="motion-layer"
        data-testid="graph-motion-layer"
        aria-hidden="true"
      ></canvas>
      <div
        v-if="hoverInfo"
        class="hover-card"
        :style="hoverCardStyle"
        aria-hidden="true"
      >
        <i :style="{ background: hoverInfo.colour }"></i>
        <span>{{ hoverInfo.name }}<small>{{ hoverInfo.type }}</small></span>
      </div>
    </div>
    <div class="view-controls" role="group" aria-label="图谱视图控制">
      <div class="zoom-controls">
        <button type="button" aria-label="缩小图谱" title="缩小图谱（−）" @click="zoomBy(0.8)">
          <Minus aria-hidden="true" />
        </button>
        <span class="zoom-level" aria-label="当前缩放比例">{{ zoomPercent }}%</span>
        <button type="button" aria-label="放大图谱" title="放大图谱（+）" @click="zoomBy(1.25)">
          <Plus aria-hidden="true" />
        </button>
      </div>
      <button type="button" class="pan-control" :aria-pressed="panMode" title="开启后可从节点位置拖动画布" @click="togglePan">
        <Rank aria-hidden="true" />平移画布
      </button>
      <button type="button" title="复位至完整图谱（0）" @click="fit">
        <Aim aria-hidden="true" />适应视图
      </button>
      <button type="button" :disabled="layoutState === 'settling'" @click="layout()">
        <Refresh aria-hidden="true" />重新布局
      </button>
      <button type="button" :disabled="!selectedId && !pathIds.length" @click="clearFocus">
        <Connection aria-hidden="true" />查看全部关联
      </button>
      <button type="button" :aria-pressed="animationWanted" @click="toggleMotion">
        <VideoPause v-if="animationWanted" aria-hidden="true" />
        <VideoPlay v-else aria-hidden="true" />
        {{ animationWanted ? '暂停动态' : '播放动态' }}
      </button>
      <button
        type="button"
        ref="presentationButton"
        class="presentation-control"
        @click="togglePresentation"
      >
        <Close v-if="presenting" aria-hidden="true" />
        <FullScreen v-else aria-hidden="true" />
        {{ presenting ? '退出展示' : '全屏展示' }}
      </button>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import cytoscape from 'cytoscape'
import { Aim, Close, Connection, FullScreen, Minus, Plus, Rank, Refresh, VideoPause, VideoPlay } from '@element-plus/icons-vue'

const props = defineProps({
  title: { type: String, default: '知识图谱' },
  nodes: { type: Array, default: () => [] },
  edges: { type: Array, default: () => [] },
  selectedId: { type: String, default: '' },
  relationType: { type: String, default: '' },
  pathIds: { type: Array, default: () => [] },
})
const emit = defineEmits(['node-select', 'edge-select', 'clear-selection'])
const container = ref(null),
  effects = ref(null),
  stage = ref(null),
  presentationButton = ref(null)
const presenting = ref(false),
  entering = ref(false),
  layoutState = ref('ready')
const panMode = ref(false)
const zoomPercent = ref(100)
const motionRequested = ref(true),
  reducedMotion = ref(false),
  explicitPlay = ref(false)
const documentHidden = ref(false),
  inView = ref(true),
  hoverInfo = ref(null)
const animationWanted = computed(
  () => motionRequested.value && (!reducedMotion.value || explicitPlay.value),
)
const motionState = computed(() => {
  if (documentHidden.value || !inView.value) return 'hidden'
  if (reducedMotion.value && !explicitPlay.value) return 'reduced'
  if (!motionRequested.value) return 'paused'
  return 'running'
})
const hoverCardStyle = computed(() =>
  hoverInfo.value
    ? { left: `${hoverInfo.value.x}px`, top: `${hoverInfo.value.y}px` }
    : {},
)
const typeNames = {
  CONCEPT: '概念',
  TASK: '学习任务',
  ALGORITHM: '算法',
  MODEL: '模型',
  METRIC: '评价指标',
}
// Keep category marks legible without depending on colour or an external font.
const nodeMarks = {
  CONCEPT: new Path2D('M-10 -7Q-5 -9 0 -6Q5 -9 10 -7V8Q5 6 0 9Q-5 6 -10 8ZM0 -6V9'),
  TASK: new Path2D('M-4 -8H-9V10H9V-8H4M-4 -10H4V-6H-4ZM-5 1L-1 5L5 -1'),
  ALGORITHM: new Path2D('M-6 -6L-11 0L-6 6M6 -6L11 0L6 6M3 -10L-3 10'),
  MODEL: new Path2D('M0 -11L10 -5V5L0 11L-10 5V-5ZM-10 -5L0 1L10 -5M0 1V11'),
  METRIC: new Path2D('M-8 6V1M0 6V-9M8 6V-4M-11 10H11'),
}
const nodeId = (id) => `node:${id}`
const edgeId = (id) => `edge:${id}`
const colour = (type) =>
  ({
    CONCEPT: '#72a7ff',
    TASK: '#49d7c5',
    ALGORITHM: '#b399ff',
    MODEL: '#ffc67d',
    METRIC: '#ff8fb5',
  })[type] || '#99b7d7'
let cy,
  labelFont,
  resizeObserver,
  intersectionObserver,
  motionQuery,
  currentLayout,
  layoutDestinations
let syncId = 0,
  frameId = 0,
  redrawId = 0,
  lastFrame = 0,
  elapsed = 0,
  layoutSequence = 0
let hoveredId = '',
  previousFocus = null,
  previousOverflow = '',
  unmounted = false

async function syncElements() {
  if (!cy) return
  const id = ++syncId
  const firstLoad = cy.nodes().empty()
  // Cytoscape measures labels once and caches their textures offscreen.
  if (props.nodes.length) {
    if (firstLoad) layoutState.value = 'loading'
    const names = props.nodes.map(node => node.name).join('')
    const relations = props.edges.map(edge => edge.label).join('')
    try {
      await document.fonts.load(`500 18px ${labelFont}`, names + relations)
    } catch {
      // A missing font subset must not prevent interaction with the graph.
    }
    if (unmounted || id !== syncId) return
  } else if (firstLoad) {
    layoutState.value = 'ready'
  }
  const existingIds = new Set(cy.nodes().map((node) => node.id()))
  const added = []
  let removed = 0
  const wanted = new Set([
    ...props.nodes.map((node) => nodeId(node.id)),
    ...props.edges.map((edge) => edgeId(edge.id)),
  ])
  cy.batch(() => {
    const obsolete = cy.elements().filter((element) => !wanted.has(element.id()))
    removed = obsolete.length
    obsolete.remove()
    props.nodes.forEach((node, index) => {
      const id = nodeId(node.id),
        current = cy.getElementById(id)
      const data = {
        ...node,
        id,
        originalId: node.id,
        colour: colour(node.type),
      }
      if (current.length) current.data(data)
      else {
        const angle = index * Math.PI * (3 - Math.sqrt(5))
        const link = props.edges.find(
          (edge) =>
            (edge.source === node.id && existingIds.has(nodeId(edge.target))) ||
            (edge.target === node.id && existingIds.has(nodeId(edge.source))),
        )
        const anchor = link
          ? cy
              .getElementById(
                nodeId(link.source === node.id ? link.target : link.source),
              )
              .position()
          : { x: 300, y: 300 }
        const position = {
          x: anchor.x + (firstLoad ? 240 : 140) * Math.cos(angle),
          y: anchor.y + (firstLoad ? 240 : 140) * Math.sin(angle),
        }
        added.push(cy.add({ group: 'nodes', data, position }))
      }
    })
    for (const edge of props.edges) {
      const id = edgeId(edge.id),
        current = cy.getElementById(id)
      const data = {
        ...edge,
        id,
        originalId: edge.id,
        source: nodeId(edge.source),
        target: nodeId(edge.target),
      }
      if (
        !cy.getElementById(data.source).length ||
        !cy.getElementById(data.target).length
      )
        continue
      if (
        current.length &&
        (current.data('source') !== data.source ||
          current.data('target') !== data.target)
      )
        current.remove()
      const existing = cy.getElementById(id)
      if (existing.length) existing.data(data)
      else added.push(cy.add({ group: 'edges', data }))
    }
  })
  if (panMode.value) cy.nodes().ungrabify().panify()
  syncStyles()
  if (props.nodes.length && (firstLoad || added.length || removed))
    layout(firstLoad)
  requestRedraw()
}

function syncStyles() {
  if (!cy) return
  cy.batch(() => {
    cy.elements().removeClass('chosen related dimmed path filtered hovered')
    cy.edges().forEach((edge) =>
      edge.toggleClass(
        'filtered',
        Boolean(props.relationType && edge.data('type') !== props.relationType),
      ),
    )
    const selectedNode = cy.getElementById(nodeId(props.selectedId))
    const selected = selectedNode.length
      ? selectedNode
      : cy.getElementById(edgeId(props.selectedId))
    if (selected.length) {
      selected.addClass('chosen')
      if (selected.isEdge()) selected.connectedNodes().addClass('related')
    }
    const hovered = cy.getElementById(hoveredId)
    if (hovered.length) hovered.addClass('hovered')
    const focus = hovered.length ? hovered : selected
    if (focus.length) {
      const neighborhood = focus.isNode()
        ? focus.closedNeighborhood()
        : focus.union(focus.connectedNodes())
      cy.elements().difference(neighborhood).addClass('dimmed')
      neighborhood.nodes().difference(focus).addClass('related')
    }
    const path = new Set(props.pathIds)
    cy.elements().forEach((element) =>
      element.toggleClass('path', path.has(element.data('originalId'))),
    )
  })
  requestRedraw()
}

function layout(entrance = false) {
  if (!cy || !cy.nodes().length) return
  interruptLayout()
  const sequence = ++layoutSequence
  const originals = new Map(
    cy.nodes().map((node) => [node.id(), { ...node.position() }]),
  )
  let destinations
  // Calculate targets in one batch, then transition from the current view.
  cy.batch(() => {
    cy.nodes().forEach((node, index) => {
      const angle = index * Math.PI * (3 - Math.sqrt(5))
      const radius = 100 * Math.sqrt(index + 1)
      node.position({
        x: 300 + radius * Math.cos(angle),
        y: 300 + radius * Math.sin(angle),
      })
    })
    cy.layout({
      name: 'cose',
      animate: false,
      fit: false,
      nodeDimensionsIncludeLabels: true,
      nodeRepulsion: () => 45000,
      nodeOverlap: 30,
      idealEdgeLength: () => 120,
      edgeElasticity: () => 100,
      gravity: 0.3,
      componentSpacing: 160,
      randomize: false,
    }).run()
    orientToViewport()
    destinations = Object.fromEntries(
      cy.nodes().map((node) => [node.id(), { ...node.position() }]),
    )
    cy.nodes().forEach((node) => node.position(originals.get(node.id())))
  })
  layoutDestinations = destinations
  const animate = motionState.value === 'running'
  entering.value = entrance && animate
  layoutState.value = animate ? 'settling' : 'ready'
  currentLayout = cy.layout({
    name: 'preset',
    positions: destinations,
    fit: true,
    padding: 40,
    animate,
    animationDuration: 700,
    animationEasing: 'ease-out-cubic',
    stop: () => {
      if (unmounted || sequence !== layoutSequence) return
      layoutState.value = 'ready'
      entering.value = false
      currentLayout = null
      requestRedraw()
    },
  })
  currentLayout.run()
}

function orientToViewport() {
  const elements = cy.elements(':visible')
  const normalPositions = new Map(
    cy.nodes().map((node) => [node.id(), { ...node.position() }]),
  )
  const bounds = elements.boundingBox({ useCache: false })
  const normalFit = cy.getFitViewport(bounds, 40)
  if (!normalFit) return
  const center = {
    x: (bounds.x1 + bounds.x2) / 2,
    y: (bounds.y1 + bounds.y2) / 2,
  }
  // A relationship network has no fixed reading axis. Compare both orientations
  // with upright labels so the whole chapter fits the available canvas clearly.
  cy.nodes().positions((node) => {
    const point = normalPositions.get(node.id())
    return {
      x: center.x - (point.y - center.y),
      y: center.y + (point.x - center.x),
    }
  })
  const rotatedFit = cy.getFitViewport(
    elements.boundingBox({ useCache: false }),
    40,
  )
  if (!rotatedFit || rotatedFit.zoom < normalFit.zoom * 1.08) {
    cy.nodes().positions((node) => normalPositions.get(node.id()))
  }
}

function interruptLayout(complete = false) {
  const destinations = complete && currentLayout ? layoutDestinations : null
  ++layoutSequence
  currentLayout?.stop()
  currentLayout = null
  cy?.stop(true, false)
  cy?.elements().stop(true, false).removeStyle('opacity')
  if (destinations && cy) {
    cy.nodes().positions((node) => destinations[node.id()] || node.position())
    cy.fit(cy.elements(':visible'), 40)
  }
  layoutState.value = 'ready'
  entering.value = false
}

function fit() {
  if (!cy) return
  interruptLayout()
  if (motionState.value === 'running')
    cy.animate(
      { fit: { eles: cy.elements(':visible'), padding: 40 } },
      { duration: 300 },
    )
  else cy.fit(cy.elements(':visible'), 40)
}
function togglePan() {
  panMode.value = !panMode.value
  if (panMode.value) cy.nodes().ungrabify().panify()
  else cy.nodes().unpanify().grabify()
  clearHover()
}
function stopViewportAnimation() {
  // A user's gesture takes precedence over a pending auto-fit or focus.
  if (currentLayout || cy?.animated()) interruptLayout()
}
function zoomBy(factor, renderedPosition) {
  if (!cy) return
  stopViewportAnimation()
  cy.zoom({
    level: Math.max(cy.minZoom(), Math.min(cy.maxZoom(), cy.zoom() * factor)),
    renderedPosition: renderedPosition || { x: cy.width() / 2, y: cy.height() / 2 },
  })
}
function onWheel(event) {
  if (!cy || !event.deltaY) return
  event.preventDefault()
  // A mouse notch and small, continuous trackpad deltas share one scale.
  const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? cy.height() : 1
  const delta = Math.max(-160, Math.min(160, event.deltaY * unit))
  const rect = container.value.getBoundingClientRect()
  zoomBy(Math.exp(-delta / 550), {
    x: event.clientX - rect.left,
    y: event.clientY - rect.top,
  })
}
function onCanvasKey(event) {
  if (!cy || event.ctrlKey || event.metaKey || event.altKey) return
  const direction = {
    ArrowLeft: { x: -44, y: 0 },
    ArrowRight: { x: 44, y: 0 },
    ArrowUp: { x: 0, y: -44 },
    ArrowDown: { x: 0, y: 44 },
  }[event.key]
  if (direction) {
    stopViewportAnimation()
    cy.panBy(direction)
  } else if (event.key === '+' || event.key === '=') zoomBy(1.25)
  else if (event.key === '-') zoomBy(0.8)
  else if (event.key === '0') fit()
  else return
  event.preventDefault()
}
function focusElements(elements) {
  if (!cy || !elements?.length) return
  interruptLayout()
  // Preserve nearby context when a short relationship list already fits.
  const box = elements.renderedBoundingBox()
  if (
    cy.zoom() >= 0.45 && box.x1 >= 12 && box.y1 >= 12 &&
    box.x2 <= cy.width() - 12 && box.y2 <= cy.height() - 12
  ) return
  const zoom = Math.max(cy.zoom(), 0.9)
  if (motionState.value === 'running')
    cy.animate(
      { center: { eles: elements }, zoom },
      { duration: 280, easing: 'ease-out-cubic' },
    )
  else {
    cy.zoom(zoom)
    cy.center(elements)
  }
}
function focus(id) {
  focusElements(cy?.getElementById(nodeId(id)))
}
function focusRelation(id) {
  focusElements(cy?.getElementById(edgeId(id)).connectedNodes())
}
function locateInPresentation(id) {
  if (id) {
    focus(id)
    emit('node-select', id)
  }
}
defineExpose({ focus, focusRelation })

function toggleMotion() {
  if (animationWanted.value) motionRequested.value = false
  else {
    explicitPlay.value = true
    motionRequested.value = true
  }
}
async function togglePresentation() {
  presenting.value = !presenting.value
  if (presenting.value) {
    previousFocus = document.activeElement
    previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
  } else document.body.style.overflow = previousOverflow
  await nextTick()
  cy?.resize()
  fit()
  if (presenting.value) presentationButton.value?.focus()
  else if (previousFocus?.isConnected) previousFocus.focus()
}
function onStageKey(event) {
  if (!presenting.value) return
  if (event.key === 'Escape') {
    event.preventDefault()
    togglePresentation()
  }
  if (event.key !== 'Tab') return
  const controls = [
    ...stage.value.querySelectorAll('button:not(:disabled),select,[tabindex="0"]'),
  ].filter((control) => control.offsetParent !== null)
  const first = controls[0],
    last = controls[controls.length - 1]
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last?.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first?.focus()
  }
}

function updateHover(event) {
  hoveredId = event.target.id()
  syncStyles()
  updateHoverCard()
}
function updateHoverCard() {
  const item = cy?.getElementById(hoveredId)
  if (!item?.length || !item.isNode()) {
    hoverInfo.value = null
    return
  }
  const position = item.renderedPosition()
  hoverInfo.value = {
    name: item.data('name'),
    type: typeNames[item.data('type')] || item.data('type'),
    colour: item.data('colour'),
    x: Math.max(12, Math.min(cy.width() - 190, position.x + 25)),
    y: Math.max(8, Math.min(cy.height() - 70, position.y - 32)),
  }
}
function clearHover() {
  hoveredId = ''
  hoverInfo.value = null
  syncStyles()
}
async function clearFocus() {
  const hadStageFocus = stage.value?.contains(document.activeElement)
  clearHover()
  emit('clear-selection')
  await nextTick()
  if (
    presenting.value &&
    hadStageFocus &&
    !stage.value?.contains(document.activeElement)
  ) {
    presentationButton.value?.focus()
  }
}

function resizeEffects() {
  if (!effects.value || !container.value) return
  const ratio = Math.min(window.devicePixelRatio || 1, 2)
  effects.value.width = Math.round(container.value.clientWidth * ratio)
  effects.value.height = Math.round(container.value.clientHeight * ratio)
  effects.value.getContext('2d')?.setTransform(ratio, 0, 0, ratio, 0, 0)
  requestRedraw()
}
const midpoint = (a, b) => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 })
function edgeGeometry(edge) {
  const source = edge.sourceEndpoint(),
    target = edge.targetEndpoint()
  if (
    !source ||
    !target ||
    !Number.isFinite(source.x + source.y + target.x + target.y)
  )
    return null
  const pan = cy.pan(),
    zoom = cy.zoom()
  const rendered = (point) => ({
    x: point.x * zoom + pan.x,
    y: point.y * zoom + pan.y,
  })
  const start = rendered(source),
    end = rendered(target)
  // A middle bundled edge is straight and has no control points in Cytoscape.
  const controls = (edge.controlPoints() || []).map(rendered)
  return { start, end, controls }
}
function pointOnEdge(geometry, progress) {
  const { start, end, controls } = geometry
  if (!controls.length)
    return {
      x: start.x + (end.x - start.x) * progress,
      y: start.y + (end.y - start.y) * progress,
    }
  const index = Math.min(
    controls.length - 1,
    Math.floor(progress * controls.length),
  )
  const local = progress * controls.length - index,
    inverse = 1 - local
  const a = index === 0 ? start : midpoint(controls[index - 1], controls[index])
  const b =
    index === controls.length - 1
      ? end
      : midpoint(controls[index], controls[index + 1])
  const control = controls[index]
  return {
    x:
      inverse * inverse * a.x +
      2 * inverse * local * control.x +
      local * local * b.x,
    y:
      inverse * inverse * a.y +
      2 * inverse * local * control.y +
      local * local * b.y,
  }
}

function drawEffects() {
  if (!cy || !effects.value) return
  const context = effects.value.getContext('2d')
  if (!context) return
  context.clearRect(0, 0, cy.width(), cy.height())
  // Decorative motion is limited to visible graph elements and never creates graph facts.
  const visibleEdges = cy
    .edges(':visible')
    .toArray()
    .sort(
      (a, b) =>
        Number(b.hasClass('chosen') || b.hasClass('path')) -
        Number(a.hasClass('chosen') || a.hasClass('path')),
    )
    .slice(0, 100)
  visibleEdges.forEach((edge, index) => {
    const geometry = edgeGeometry(edge)
    if (!geometry) return
    const colour = edge.hasClass('path')
      ? '#ffd997'
      : edge.hasClass('chosen') || edge.hasClass('hovered')
        ? '#ffffff'
        : '#8fe7ff'
    const opacity = edge.hasClass('dimmed') ? 0.15 : 0.9
    for (let particle = 0; particle < 2; particle++) {
      const progress = (elapsed / 4300 + index * 0.173 + particle * 0.5) % 1
      const point = pointOnEdge(geometry, progress)
      if (!point) continue
      context.strokeStyle = colour
      for (let tail = 4; tail > 0; tail--) {
        const a = pointOnEdge(geometry, Math.max(0, progress - tail * 0.012))
        const b = pointOnEdge(
          geometry,
          Math.max(0, progress - (tail - 1) * 0.012),
        )
        if (!a || !b) continue
        context.globalAlpha = opacity * (1 - tail / 5) * 0.7
        context.lineWidth = 1.6
        context.beginPath()
        context.moveTo(a.x, a.y)
        context.lineTo(b.x, b.y)
        context.stroke()
      }
      context.globalAlpha = opacity
      context.shadowColor = colour
      context.shadowBlur = 9
      context.fillStyle = colour
      context.beginPath()
      context.arc(point.x, point.y, 2.2, 0, Math.PI * 2)
      context.fill()
      context.shadowBlur = 0
    }
  })
  cy.nodes(':visible')
    .slice(0, 120)
    .forEach((node, index) => {
      const position = node.renderedPosition(),
        radius = node.renderedWidth() / 2
      if (
        position.x < -radius ||
        position.y < -radius ||
        position.x > cy.width() + radius ||
        position.y > cy.height() + radius
      )
        return
      const pulse = (Math.sin(elapsed / 1100 + index * 0.8) + 1) / 2
      const selected =
        node.hasClass('chosen') ||
        node.hasClass('hovered') ||
        node.hasClass('path')
      if (radius >= 9) {
        context.save()
        context.translate(position.x, position.y)
        const scale = radius / 22
        context.scale(scale, scale)
        context.globalAlpha = node.hasClass('dimmed') ? 0.2 : 0.9
        context.strokeStyle = '#0c1e37'
        context.lineWidth = 2.1
        context.lineCap = context.lineJoin = 'round'
        context.stroke(nodeMarks[node.data('type')] || nodeMarks.CONCEPT)
        context.restore()
      }
      context.globalAlpha = node.hasClass('dimmed')
        ? 0.08
        : selected
          ? 0.65
          : 0.17 + pulse * 0.13
      context.strokeStyle = node.data('colour')
      context.lineWidth = selected ? 1.8 : 1
      context.beginPath()
      context.arc(
        position.x,
        position.y,
        radius + 5 + pulse * 3,
        0,
        Math.PI * 2,
      )
      context.stroke()
      if (selected) {
        context.globalAlpha *= 0.5
        context.setLineDash([3, 7])
        context.lineDashOffset = -elapsed / 55
        context.beginPath()
        context.arc(position.x, position.y, radius + 13, 0, Math.PI * 2)
        context.stroke()
        context.setLineDash([])
      }
    })
  context.globalAlpha = 1
}
function requestRedraw() {
  if (redrawId || unmounted || motionState.value === 'hidden') return
  redrawId = requestAnimationFrame(() => {
    redrawId = 0
    drawEffects()
    updateHoverCard()
  })
}
function animateFrame(time) {
  frameId = 0
  if (unmounted || motionState.value !== 'running') return
  if (!lastFrame) lastFrame = time
  const difference = time - lastFrame
  if (difference >= 1000 / 30) {
    elapsed += Math.min(difference, 100)
    lastFrame = time
    drawEffects()
  }
  frameId = requestAnimationFrame(animateFrame)
}
function updateAnimation() {
  cancelAnimationFrame(frameId)
  frameId = 0
  lastFrame = 0
  cancelAnimationFrame(redrawId)
  redrawId = 0
  if (cy)
    cy.style()
      .selector('edge')
      .style(
        'transition-duration',
        motionState.value === 'running' ? '160ms' : '0ms',
      )
      .update()
  if (motionState.value === 'running')
    frameId = requestAnimationFrame(animateFrame)
  else interruptLayout(true)
  if (motionState.value !== 'hidden') requestRedraw()
}
function onVisibility() {
  documentHidden.value = document.hidden
}
function onMotionPreference(event) {
  reducedMotion.value = event.matches
  explicitPlay.value = false
}

onMounted(() => {
  motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
  reducedMotion.value = motionQuery.matches
  documentHidden.value = document.hidden
  motionQuery.addEventListener('change', onMotionPreference)
  document.addEventListener('visibilitychange', onVisibility)
  labelFont = getComputedStyle(container.value).fontFamily
  cy = cytoscape({
    container: container.value,
    elements: [],
    minZoom: 0.15,
    maxZoom: 3,
    boxSelectionEnabled: false,
    style: [
      {
        selector: 'node',
        style: {
          shape: 'ellipse',
          width: 56,
          height: 56,
          'background-color': 'data(colour)',
          'background-opacity': 0.94,
          label: 'data(name)',
          color: '#e9f2ff',
          'font-size': 18,
          'font-family': labelFont,
          'font-weight': 500,
          'text-valign': 'bottom',
          'text-margin-y': 10,
          'text-wrap': 'wrap',
          'text-max-width': 130,
          'text-outline-color': '#0c172d',
          'text-outline-width': 2,
          'border-width': 2.5,
          'border-color': 'data(colour)',
          'border-opacity': 0.65,
          'overlay-opacity': 0,
        },
      },
      {
        selector: 'edge',
        style: {
          width: 2,
          'curve-style': 'bezier',
          'line-color': '#6089b5',
          'target-arrow-color': '#90bad8',
          'target-arrow-shape': 'triangle',
          'arrow-scale': 1.05,
          label: 'data(label)',
          color: '#a6c2d9',
          'font-size': 14,
          'font-family': labelFont,
          'text-background-color': '#101d34',
          'text-background-opacity': 0.9,
          'text-background-padding': 4,
          'text-rotation': 'autorotate',
          'transition-property': 'line-color, width',
          'transition-duration': '160ms',
        },
      },
      {
        selector: 'edge[type = "PREREQUISITE_FOR"]',
        style: {
          'line-style': 'dashed',
          'line-color': '#a48cdb',
          'target-arrow-color': '#bea4f7',
        },
      },
      {
        selector: 'node.chosen, node.hovered',
        style: {
          'border-color': '#ffffff',
          'border-width': 4,
          'border-opacity': 1,
        },
      },
      {
        selector: 'node.related',
        style: { 'border-width': 3, 'border-opacity': 1 },
      },
      {
        selector: 'edge.chosen, edge.hovered',
        style: {
          'line-color': '#a5eaff',
          'target-arrow-color': '#d7f7ff',
          width: 3,
          color: '#effcff',
        },
      },
      { selector: '.dimmed', style: { opacity: 0.18 } },
      {
        selector: '.path',
        style: {
          'border-color': '#ffd997',
          'line-color': '#f5c778',
          'target-arrow-color': '#ffe2a6',
          'border-width': 4,
          opacity: 1,
        },
      },
      { selector: '.filtered', style: { display: 'none' } },
    ],
  })
  cy.on('tap', 'node', (event) =>
    emit('node-select', event.target.data('originalId')),
  )
  cy.on('tap', 'edge', (event) =>
    emit('edge-select', event.target.data('originalId')),
  )
  cy.on('tap', (event) => {
    if (event.target === cy) clearFocus()
  })
  cy.on('mouseover', 'node,edge', updateHover)
  cy.on('mouseout', 'node,edge', clearHover)
  cy.on('tapstart', stopViewportAnimation)
  cy.on('zoom', () => { zoomPercent.value = Math.round(cy.zoom() * 100) })
  cy.on('position pan zoom render', requestRedraw)
  resizeObserver = new ResizeObserver(() => {
    cy?.resize()
    resizeEffects()
  })
  resizeObserver.observe(container.value)
  intersectionObserver = new IntersectionObserver(
    (entries) => {
      inView.value = entries[0]?.isIntersecting ?? true
    },
    { threshold: 0.02 },
  )
  intersectionObserver.observe(container.value)
  syncElements()
  resizeEffects()
  updateAnimation()
})
watch(() => [props.nodes, props.edges], syncElements, { deep: true })
watch(() => [props.selectedId, props.relationType, props.pathIds], syncStyles, {
  deep: true,
})
watch(motionState, updateAnimation)
onBeforeUnmount(() => {
  unmounted = true
  cancelAnimationFrame(frameId)
  cancelAnimationFrame(redrawId)
  interruptLayout()
  resizeObserver?.disconnect()
  intersectionObserver?.disconnect()
  motionQuery?.removeEventListener('change', onMotionPreference)
  document.removeEventListener('visibilitychange', onVisibility)
  if (presenting.value) document.body.style.overflow = previousOverflow
  cy?.destroy()
  cy = null
})
</script>

<style scoped>
.network-wrap {
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  height: 640px;
  container-type: inline-size;
  isolation: isolate;
  color: #dcecff;
  background: #0b162b;
}
.graph-surface {
  position: relative;
  flex: 1;
  min-height: 0;
  background:
    radial-gradient(ellipse at 14% 15%, #17447175, transparent 62%),
    radial-gradient(ellipse at 82% 82%, #34326670, transparent 54%),
    radial-gradient(circle at 1px 1px, #7ba3d028 1px, transparent 0) 0 0 / 24px 24px;
}
.knowledge-network {
  height: 100%;
  width: 100%;
  min-width: 0;
  cursor: grab;
  touch-action: none;
}
.knowledge-network:active {
  cursor: grabbing;
}
.knowledge-network:focus-visible {
  outline: 2px solid #88dbee;
  outline-offset: -3px;
}
.is-entering .knowledge-network {
  animation: network-enter 700ms ease-out both;
}
.motion-layer {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  z-index: 2;
}
.view-controls,
.zoom-controls,
button {
  display: flex;
  align-items: center;
  justify-content: center;
}
.view-controls {
  flex-wrap: wrap;
  gap: 4px;
  padding: 10px;
  border-top: 1px solid #7899c433;
  border-bottom-left-radius: inherit;
  border-bottom-right-radius: inherit;
  background: #102038;
}
.zoom-controls {
  border-radius: 8px;
  background: #203856;
}
.zoom-level {
  min-width: 44px;
  font-variant-numeric: tabular-nums;
  text-align: center;
  color: #ebf6ff;
  font-size: 13px;
}
button {
  border: 0;
  background: transparent;
  gap: 5px;
  padding: 0 9px;
  border-radius: 7px;
  min-width: 36px;
  min-height: 38px;
  color: #c8dbf2;
  cursor: pointer;
  font-size: 13px;
  white-space: nowrap;
  font-family: inherit;
}
button svg {
  flex: none;
  height: 16px;
  width: 16px;
  color: #99d6fd;
}
button:hover:not(:disabled) {
  color: white;
  background: #5178ac66;
}
button:focus-visible,
select:focus-visible {
  outline: 2px solid #8be5ef;
  outline-offset: 2px;
}
button:disabled {
  opacity: 0.48;
  cursor: default;
}
.presentation-control {
  background: #355b9c77;
}
.pan-control[aria-pressed="true"] {
  color: #baf3ed;
  background: #276461;
}
.canvas-instruction {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px;
  padding: 12px 18px 0;
  color: #a3bcdc;
  font-size: 12px;
  line-height: 1.5;
}
@container (max-width: 755px) {
  .view-controls {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
  .view-controls > button {
    min-height: 40px;
    font-size: 12px;
    padding: 0 4px;
  }
  .zoom-controls {
    grid-column: span 2;
    justify-content: space-between;
  }
  .zoom-controls button {
    flex: 1;
  }
  .zoom-tip {
    display: none;
  }
}
@container (max-width: 510px) {
  .view-controls {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    padding: 8px;
  }
  .zoom-controls {
    grid-column: 1 / -1;
  }
  .view-controls > button {
    white-space: normal;
  }
  .canvas-instruction {
    padding: 10px 10px 0;
  }
}
@container (max-width: 375px) {
  .view-controls {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
.hover-card {
  position: absolute;
  display: flex;
  gap: 9px;
  align-items: center;
  z-index: 4;
  border: 1px solid #789cc943;
  border-radius: 8px;
  padding: 10px 13px;
  background: #15233cf2;
  box-shadow: 0 8px 24px #0003;
  pointer-events: none;
  font-size: 13px;
  max-width: 180px;
}
.hover-card i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex: none;
}
.hover-card small {
  display: block;
  font-size: 10px;
  color: #8fa9c8;
  margin-top: 4px;
}
.is-presenting {
  position: fixed;
  inset: 0;
  height: 100%;
  z-index: 4000;
}
.presentation-heading {
  height: 86px;
  flex: none;
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 30px;
  border-bottom: 1px solid #8aafd31c;
  box-sizing: border-box;
}
.presentation-heading h2 {
  margin: 0;
  font-size: 22px;
  font-weight: 550;
}
.presentation-heading p {
  margin: 7px 0 0;
  color: #829dbd;
  font-size: 12px;
}
.presentation-heading label {
  font-size: 11px;
  color: #95adc8;
  display: flex;
  gap: 10px;
  align-items: center;
}
.presentation-heading select {
  max-width: 210px;
  background: #14253f;
  color: #dcecff;
  border: 1px solid #688fbe55;
  border-radius: 6px;
  padding: 8px;
}
@keyframes network-enter {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}
.presentation-heading > div {
  min-width: 0;
}
.presentation-heading h2 {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
@media (max-width: 700px) {
  .network-wrap:not(.is-presenting) {
    height: 600px;
  }
  .presentation-heading {
    height: 70px;
    padding: 0 16px;
    gap: 12px;
  }
  .presentation-heading h2 {
    font-size: 16px;
  }
  .presentation-heading label {
    display: none;
  }
}
@media (max-height: 480px) {
  .is-presenting .canvas-instruction,
  .is-presenting .presentation-heading {
    display: none;
  }
}
@media (prefers-reduced-motion: reduce) {
  .is-entering .knowledge-network {
    animation: none;
  }
}
</style>
