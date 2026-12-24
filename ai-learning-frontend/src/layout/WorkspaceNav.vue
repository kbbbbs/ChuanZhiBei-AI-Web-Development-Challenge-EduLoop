<template>
  <header class="app-topbar" :class="{ compact, focused, 'is-open': open }">
    <div class="bar-line">
      <button v-if="compact" ref="menuButton" type="button" class="utility menu-button"
        aria-label="打开导航菜单" aria-controls="workspace-panel" aria-keyshortcuts="Alt+M"
        :aria-expanded="!!open" @click="toggle('mobile', $event)">
        <svg width="21" height="20" viewBox="0 0 21 20" aria-hidden="true"><path d="M1 4h19M1 10h19M1 16h19" fill="none" stroke="currentColor" stroke-width="1.7"/></svg>
      </button>
      <router-link to="/console" class="brand-link" aria-label="EduLoop 智教云环，返回控制台"
        @click="linkClicked">
        <BrandMark :size="compact ? 27 : 30" />
      </router-link>

      <nav v-if="!compact" class="desktop-nav" aria-label="页面导航">
        <template v-for="group in groups" :key="group.id">
          <template v-if="direct(group)">
            <router-link v-for="item in group.items" :key="item.path"
              class="bar-item" :class="{ current: item.path === activePath }" :to="item.to"
              :aria-label="item.title" :aria-current="item.path === activePath ? 'page' : undefined"
              @click="linkClicked">
              {{ group.id === 'overview' ? '工作台' : item.title }}
            </router-link>
          </template>
          <button v-else class="bar-item group-trigger" type="button"
            :class="{ current: inGroup(group) }" :aria-expanded="open === group.id"
            aria-controls="workspace-panel" @click="toggle(group.id, $event)">
            {{ group.title }}<el-icon :size="11" aria-hidden="true"><ArrowDown /></el-icon>
          </button>
        </template>
      </nav>

      <nav v-if="breadcrumbs.length" aria-label="当前位置" class="breadcrumbs">
        <ol>
          <li v-for="(crumb,i) in breadcrumbs" :key="i">
            <router-link v-if="compact && crumb.path && i < breadcrumbs.length-1" :to="crumb.path">{{ crumb.title }}</router-link>
            <span v-else :aria-current="i===breadcrumbs.length-1 ? 'page' : undefined">{{ crumb.title }}</span>
          </li>
        </ol>
      </nav>

      <div class="utilities">
        <button v-if="!compact" ref="searchButton" type="button" class="utility"
          aria-label="搜索页面" title="搜索页面 (Alt + M)" aria-controls="workspace-panel"
          :aria-expanded="open === 'search'" aria-keyshortcuts="Alt+M" @click="toggle('search', $event)">
          <el-icon :size="19"><Search /></el-icon>
        </button>
        <HeaderActions />
      </div>
    </div>
    <Transition name="menu-fade">
      <div v-if="open" class="menu-layer" @click.self="dismiss()" @wheel.self.prevent @touchmove.self.prevent>
        <div ref="panel" id="workspace-panel" class="menu-panel"
          :role="compact ? 'dialog' : 'navigation'" :aria-modal="compact || undefined"
          aria-label="导航菜单" @keydown.tab="cycleFocus">
          <div class="panel-inner" :class="{ 'for-search': showSearch }">
            <button type="button" class="utility close-control" ref="closeButton" aria-label="关闭导航菜单" @click="dismiss()">
              <el-icon :size="20"><Close /></el-icon>
            </button>
            <label v-if="showSearch" class="nav-search">
              <el-icon :size="18"><Search /></el-icon>
              <input ref="input" v-model="keyword" placeholder="搜索页面" aria-label="搜索页面" autocomplete="off"
                @keydown.enter.prevent="openFirst" />
            </label>
            <p v-if="!visibleGroups.length" role="status" class="no-match">没有匹配的页面</p>
            <div v-else class="menu-groups" :class="{ 'all-groups': showSearch }">
              <section v-for="group in visibleGroups" :key="group.id" class="menu-group">
                <button v-if="foldable(group)" type="button" class="group-name"
                  :aria-controls="'nav-group-'+group.id" :aria-expanded="expanded === group.id"
                  @click="expanded = expanded === group.id ? '' : group.id">
                  {{ group.title }}
                  <el-icon aria-hidden="true"><Minus v-if="expanded===group.id"/><Plus v-else/></el-icon>
                </button>
                <h2 v-else-if="showSearch && !compact">{{ group.title || '工作台' }}</h2>
                <div v-show="!foldable(group) || expanded === group.id"
                  class="menu-list" :id="'nav-group-'+group.id">
                  <router-link v-for="item in group.items" :key="item.path"
                    class="nav-item" :class="{ 'is-active':item.path===activePath }"
                    :to="item.to" :aria-current="item.path===activePath ? 'page' : undefined" @click="linkClicked">
                    <span>{{ item.title }}</span>
                    <el-icon v-if="!compact && !showSearch" aria-hidden="true"><Right /></el-icon>
                  </router-link>
                </div>
              </section>
            </div>
          </div>
        </div>
      </div>
    </Transition>
  </header>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Close, Minus, Plus, Right, Search } from '@element-plus/icons-vue'
import BrandMark from '@/components/ui/BrandMark.vue'
import HeaderActions from './HeaderActions.vue'
import { filterNavigation } from './navigation'

const props = defineProps({
  groups: { type:Array, required:true },
  activePath: { type:String, required:true },
  breadcrumbs: { type:Array, required:true },
  focused: Boolean,
})
const emit = defineEmits(['navigate'])
const route = useRoute()
const router = useRouter()
const menuButton = ref(null), searchButton = ref(null)
const panel = ref(null), input = ref(null), closeButton = ref(null)
const breakpoint = window.matchMedia('(max-width: 1023px)')
const narrow = ref(breakpoint.matches)
const compact = computed(() => narrow.value || props.focused)
const open = ref('')
const expanded = ref('')
const keyword = ref('')
const showSearch = computed(() => open.value === 'search' || compact.value)
const visibleGroups = computed(() => showSearch.value
  ? filterNavigation(props.groups, keyword.value)
  : props.groups.filter(group => group.id === open.value))
const direct = group => group.flat || group.id === 'overview' || (!compact.value && group.items.length === 1)
const inGroup = group => group.items.some(item => item.path === props.activePath)
const foldable = group => compact.value && !direct(group) && !keyword.value.trim()
let opener

async function dismiss(restore = true) {
  if (!open.value) return
  open.value = ''
  keyword.value = ''
  if (restore) {
    await nextTick()
    const fallback = compact.value ? menuButton.value : searchButton.value
    const target = opener?.isConnected ? opener : fallback
    target?.focus({ preventScroll:true })
  }
}
async function toggle(id, event, keyboardSearch = false) {
  if (open.value === id) return dismiss()
  opener = keyboardSearch ? (compact.value ? menuButton.value : searchButton.value) : event.currentTarget
  keyword.value = ''
  expanded.value = props.groups.find(inGroup)?.id || ''
  open.value = id
  await nextTick()
  const target = id === 'search' || keyboardSearch ? input.value
    : compact.value ? closeButton.value : event.detail === 0 && panel.value?.querySelector('a')
  if (target) target.focus({ preventScroll:true })
}
function linkClicked(event) {
  if (event.ctrlKey || event.altKey || event.metaKey || event.shiftKey || event.button > 0) return
  dismiss(false)
  emit('navigate')
}
function openFirst(event) {
  if (event.isComposing) return
  const item = visibleGroups.value[0]?.items[0]
  if (!item || !keyword.value.trim()) return
  dismiss(false)
  router.push(item.to)
  emit('navigate')
}
function cycleFocus(event) {
  const items = [...panel.value.querySelectorAll('a,button,input')].filter(el => el.getClientRects().length)
  const first = items[0], last = items.at(-1)
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first.focus()
  }
}
function shortcut(event) {
  if (event.defaultPrevented || event.repeat || event.isComposing) return
  if (event.key === 'Escape' && open.value) return dismiss()
  if (!event.altKey || event.ctrlKey || event.metaKey || event.shiftKey || event.code !== 'KeyM') return
  if (open.value && panel.value?.contains(event.target)) {
    event.preventDefault()
    return dismiss()
  }
  if (event.target?.closest?.('input,textarea,select,[contenteditable="true"]') ||
      [...document.querySelectorAll('[aria-modal="true"]')].some(d => d.getClientRects().length)) return
  event.preventDefault()
  toggle(compact.value ? 'mobile' : 'search', event, true)
}
function outside(event) {
  if (!open.value || panel.value?.contains(event.target) ||
      event.target.closest?.('.bar-item, .menu-button, [aria-keyshortcuts], .menu-layer')) return
  dismiss(false)
}
function resized(event) { narrow.value = event.matches }
watch(compact, () => { if (open.value) dismiss() })
watch(() => route.fullPath, () => dismiss(false))
onMounted(() => {
  breakpoint.addEventListener('change', resized)
  window.addEventListener('keydown',shortcut)
  document.addEventListener('pointerdown',outside)
  document.addEventListener('focusin',outside)
})
onBeforeUnmount(() => {
  breakpoint.removeEventListener('change',resized)
  window.removeEventListener('keydown',shortcut)
  document.removeEventListener('pointerdown',outside)
  document.removeEventListener('focusin',outside)
})
</script>

<style scoped>
.app-topbar {
  position: relative;
  flex: none;
  z-index: 1200;
  background: var(--surface-base);
  border-top: 4px solid #14233b;
  border-bottom: 1px solid var(--line-subtle);
  color: var(--text-strong);
  --gutter: clamp(20px, 2.5vw, 52px);
}
/* Cover floating tools while the menu is open, without raising the resting header above dialogs. */
.app-topbar.is-open { z-index: 2300; }
.bar-line, .desktop-nav, .utilities, .brand-link, .bar-item, .utility, .group-name, .nav-item, .nav-search {
  display: flex;
  align-items: center;
}
.bar-line {
  height: calc(var(--topbar-height) + 3px);
  padding: 0 var(--gutter);
  max-width: 1760px;
  margin: auto;
  gap: clamp(16px, 2vw, 38px);
}
.brand-link { flex: none; text-decoration: none; }
.brand-link :deep(.brand-mark) { gap: 9px; }
.brand-link :deep(.brand-words) { gap: 7px; }
.brand-link :deep(.brand-words strong) { font-size: 19px; letter-spacing: -.5px; }
.brand-link :deep(.brand-words span) { font-size: 13px; letter-spacing: .035em; }
.desktop-nav { height: 100%; }
.app-topbar button { border: none; background: none; cursor: pointer; font: inherit; color: inherit; }
.desktop-nav .bar-item {
  height: 100%;
  position: relative;
  padding: 0 clamp(9px, .88vw, 18px);
  gap: 6px;
  color: var(--text-body);
  font-size: 14px;
  font-weight: 550;
  letter-spacing: .02em;
  text-decoration: none;
  white-space: nowrap;
  transition: background-color .14s, color .14s;
}
.desktop-nav .current, .nav-item.is-active { color: var(--accent); font-weight: 650; }
.desktop-nav .current::after {
  position:absolute;
  inset: auto 11px -1px;
  height: 3px;
  background: var(--accent);
  content: '';
}
.bar-item:hover, .bar-item[aria-expanded=true], .utility:hover, .utility[aria-expanded=true] {
  color: var(--text-strong);
  background: var(--surface-sunken);
}
.bar-item[aria-expanded=true] i { transform: rotate(180deg); }
.utilities { flex: none; gap: 3px; margin-left: auto; }
.app-topbar .utility {
  width: 38px;
  height: 38px;
  padding: 0;
  justify-content: center;
  flex: none;
  border-radius: 5px;
  color: var(--text-body);
}
.utilities :deep(.action-label) { display:none; }
.utilities :deep(.action-button) { width: 36px; padding: 0; justify-content: center; }
.utilities :deep(.account-trigger) { max-width: 132px; }
.utilities :deep(.account-name) { font-size: 14px; }
.breadcrumbs { position:absolute; clip-path: inset(50%); width:1px; height:1px; overflow:hidden; }
.breadcrumbs ol { display:flex; margin:0; padding:0; list-style:none; white-space:nowrap; }
.breadcrumbs li { min-width:0; }
.breadcrumbs li:last-child span { display:block; text-overflow:ellipsis; overflow:hidden; }
.menu-layer {
  position:absolute;
  inset:100% 0 auto;
  height: calc(100dvh - var(--topbar-height) - 7px);
  background: rgb(13 25 48 / .12);
  border-top:1px solid var(--line-subtle);
}
.menu-panel {
  background: var(--surface-base);
  max-height:100%;
  overflow:auto;
  overscroll-behavior:contain;
  box-shadow:0 12px 24px rgb(19 36 68 / .07);
}
.panel-inner { position:relative; margin:auto; width:min(calc(100% - 2 * var(--gutter)),1320px); padding:34px 52px 42px 0; }
.close-control { position:absolute; top:24px; right:0; }
.menu-list, .all-groups { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:14px clamp(24px, 6vw,110px); }
.menu-group h2 { margin:0 0 9px; font-size:17px; font-weight:650; line-height:1.6; }
.menu-list .nav-item {
  min-height:58px;
  padding:2px 0;
  justify-content:space-between;
  color:var(--text-strong);
  font-size:18px;
  font-weight:600;
  text-decoration:none;
  border-bottom:1px solid var(--line-subtle);
}
.nav-item .el-icon { color:var(--text-subtle); }
.nav-item.is-active span { text-decoration: underline; text-underline-offset:6px; text-decoration-thickness:2px; }
.menu-list .nav-item:hover, .menu-list .nav-item.is-active { color:var(--accent); }
.menu-list .nav-item:hover { border-color:currentColor; }
.all-groups { row-gap:25px; }
.all-groups .menu-list { display:block; }
.all-groups .nav-item { color:var(--text-body); font-weight:450; font-size:15px; min-height:36px; border:0; }
.all-groups .nav-item:hover { text-decoration:underline; text-underline-offset:4px; }
.nav-search {
  gap:10px;
  width:min(520px,100%);
  padding:8px 0;
  margin-bottom:25px;
  border-bottom:1px solid var(--line-strong);
  color:var(--text-subtle);
}
.nav-search:focus-within { border-color:var(--accent); }
.nav-search input {
  min-width:0;
  flex:1;
  font:inherit;
  font-size:16px;
  color:var(--text-strong);
  border:none;
  background:transparent;
  outline:none;
}
.no-match { color:var(--text-subtle); padding:12px 0; }
.compact .bar-line { gap:10px; height:var(--topbar-height); }
.focused .breadcrumbs { position:static; clip-path:none; flex:1; min-width:0; width:auto; height:auto; font-size:14px; font-weight:600; }
.compact .breadcrumbs li:not(:last-child) { display:none; }
.compact .panel-inner { padding:14px 0 28px; max-width:720px; }
.compact .close-control { top:13px; right:0; }
.compact .nav-search { width:calc(100% - 58px); margin-bottom:12px; }
.compact .menu-groups { display:block; }
.compact .menu-group { border-bottom:1px solid var(--line-subtle); }
.compact .group-name, .compact .nav-item { width:100%; min-height:48px; padding:0 4px; font-size:16px; font-weight:550; justify-content:space-between; }
.group-name[aria-expanded=true] + .menu-list { padding:0 0 8px 18px; }
.group-name[aria-expanded=true] + .menu-list .nav-item { font-size:15px; font-weight:450; min-height:44px; }
.compact .menu-layer { height:calc(100dvh - var(--topbar-height) - 4px); }
@media(max-width:1300px) {
  .brand-link :deep(.brand-words span), .utilities :deep(.account-name) { display:none; }
  .bar-line { gap:14px; }
  .desktop-nav .bar-item { padding:0 9px; }
}
@media(min-width:1024px) and (max-width:1150px) {
  .app-topbar { --gutter:16px; }
  .brand-link :deep(.brand-words) { display:none; }
  .desktop-nav .bar-item { padding:0 8px; gap:4px; }
}
@media(max-width:760px) {
  .app-topbar { --gutter:12px; }
  .compact .bar-line { gap:6px; }
  .focused .brand-link :deep(.brand-words) { display:none; }
  .compact .brand-link :deep(.brand-mark) { gap:6px; }
  .compact .brand-link :deep(.brand-words strong) { font-size:16px; }
  .utilities, .utilities :deep(.header-actions) { gap:0; }
  .utilities :deep(.account-trigger) { margin:0; padding:0; }
  .compact .panel-inner { padding-inline:6px; }
  .compact .close-control { right:4px; }
}
@media(max-width:480px) {
  .app-topbar { --gutter:8px; }
  .focused .brand-link { display:none; }
  .app-topbar .utility { width:44px; height:44px; }
  .utilities :deep(:is(.action-button,.theme-trigger,.account-trigger)) { min-width:40px; height:44px; justify-content:center; }
}
@media(max-width:369px) {
  .compact .brand-link :deep(.brand-words) { display:none; }
}
.menu-fade-enter-active { transition: opacity 160ms ease-out; }
.menu-fade-leave-active { transition: opacity 120ms ease-in; pointer-events:none; }
.menu-fade-enter-from,.menu-fade-leave-to { opacity:0; }
@media(prefers-reduced-motion:reduce) {
  .menu-layer, .desktop-nav .bar-item { transition:none !important; }
}
</style>
