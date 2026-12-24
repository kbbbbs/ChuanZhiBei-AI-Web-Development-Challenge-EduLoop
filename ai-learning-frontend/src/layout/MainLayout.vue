<template>
  <div class="app-shell">
    <a class="skip-link" href="#main-content" @click.prevent="focusMain">跳到主要内容</a>

    <header v-if="isPublicHome" class="public-header">
      <nav ref="homeNavRef" class="home-nav" aria-label="首页模块导航">
        <span class="home-nav-indicator" :style="homeNavIndicatorStyle" aria-hidden="true" />
        <button
          :ref="element => setHomeNavButtonRef(element, 'home-top')"
          class="home-nav-item home-entry"
          :class="{ active: activeHomeSection === 'home-top' }"
          type="button"
          aria-label="EduLoop 智教云环首页"
          :aria-current="activeHomeSection === 'home-top' ? 'page' : undefined"
          @click="scrollToHomeSection('home-top')"
        >
          <BrandMark class="home-brand" />
        </button>
        <button
          v-for="(item, index) in homeNavItems"
          :key="item.id"
          :ref="element => setHomeNavButtonRef(element, item.id)"
          type="button"
          class="home-nav-item"
          :class="{ active: activeHomeSection === item.id }"
          :style="{ '--nav-delay': `${index * 0.07}s` }"
          :aria-current="activeHomeSection === item.id ? 'page' : undefined"
          @click="scrollToHomeSection(item.id)"
        >
          <span>{{ item.label }}</span>
        </button>
      </nav>
      <HeaderActions public-home />
    </header>

    <div class="app-body">
      <div class="app-stage">
        <WorkspaceNav
          v-if="hasNavigation && !hideChrome && !isPublicHome && !inExam"
          :key="userStore.roleCode + ':' + userStore.userId"
          :groups="navigationGroups"
          :active-path="activePath"
          :breadcrumbs="breadcrumbs"
          :focused="isFocusedPage"
          @navigate="focusMain"
        />
        <main
          id="main-content"
          ref="layoutMainRef"
          class="layout-main"
          :class="{ 'public-main': hideChrome || isPublicHome, 'full-width-main': route.meta?.fullWidth }"
          tabindex="-1"
          @scroll.passive="handleMainScroll"
          @wheel.passive="cancelHomeScroll"
          @touchstart.passive="cancelHomeScroll"
        >
          <div v-if="showScopeNotice" class="scope-notice" role="status">
            <span>{{ teaching.error || '链接中的课程或教学班不可用，请重新选择。' }}</span>
            <router-link to="/console">重新选择教学范围</router-link>
          </div>
          <router-view :key="userStore.roleCode + ':' + userStore.userId" />
        </main>
      </div>
    </div>

    <AgentFloatingAssistant v-if="!inExam" :key="userStore.roleCode + ':' + userStore.userId" />
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUserStore } from '@/store/user'
import { layoutChildren } from '@/router'
import { buildNavigation, navigationTarget, navigationCrumbs, resolveActivePath } from '@/layout/navigation'
import { useTeachingContext, resetTeachingContext } from '@/composables/useTeachingContext'
import AgentFloatingAssistant from '@/components/agent/AgentFloatingAssistant.vue'
import BrandMark from '@/components/ui/BrandMark.vue'
import HeaderActions from '@/layout/HeaderActions.vue'
import WorkspaceNav from '@/layout/WorkspaceNav.vue'
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const hideChrome = computed(() => Boolean(route.meta?.hideChrome))
const isPublicHome = computed(() => Boolean(route.meta?.publicHome))
const isFocusedPage = computed(() => ['CourseLearn', 'ExamTaking'].includes(route.name) || Boolean(route.meta?.fullWidth))

const teaching = useTeachingContext()
const showScopeNotice = computed(() => userStore.isTeacher && (teaching.invalidLink || teaching.error) &&
  ['ExamList', 'HomeworkList', 'PaperList', 'HomeworkPaperList', 'QuestionList'].includes(route.name))
watch(
  () => [userStore.userId, userStore.roleCode, userStore.isLoggedIn, route.name,
    route.params.id, route.params.classId, route.query.courseId, route.query.classId],
  () => {
    if (!userStore.isLoggedIn || !userStore.isTeacher) return resetTeachingContext()
    if (hideChrome.value || isPublicHome.value) return
    const courseId = route.name === 'CourseDetail' ? route.params.id : route.query.courseId
    const classId = route.name === 'TeachingClassDetail' ? route.params.classId : route.query.classId
    // Do not load every course and class on unrelated pages in a fresh tab.
    if (courseId == null && classId == null && !teaching.ready && !teaching.loading &&
      !['Home', 'LessonPreparation', 'CourseLibraries'].includes(route.name) && !teaching.hasSavedSelection(userStore)) return
    void teaching.sync(userStore, { courseId, classId, courseOnly: route.name === 'Home' })
  }, { immediate: true },
)
const navigationGroups = computed(() => {
  if (!userStore.isLoggedIn) return []
  return buildNavigation(userStore.roleCode, layoutChildren).map(group => ({
    ...group, items: group.items.map(item => ({
      ...item, to: navigationTarget(item.path, userStore.roleCode, teaching, route),
    })),
  }))
})
const hasNavigation = computed(() => navigationGroups.value.length > 0)
const activePath = computed(() => resolveActivePath(route, userStore.roleCode))

// The shared answer route is also used for homework, which keeps its menu.
const inExam = computed(() => route.name === 'ExamTaking' && route.query.assessmentType !== 'HOMEWORK')

const breadcrumbs = computed(() => navigationCrumbs(navigationGroups.value, route, userStore.roleCode))

const activeHomeSection = ref('home-top')
const homeNavItems = [
  { id: 'home-learning-recommendation', label: '学习推荐' },
  { id: 'home-research-discovery', label: '科研发现' },
  { id: 'home-interactive-lab', label: '互动实验' },
  { id: 'home-smart-prep', label: '智能备课' },
]
const homeNavRef = ref(null)
const layoutMainRef = ref(null)
const homeNavIndicatorStyle = ref({ width: '0px', transform: 'translateX(0)', opacity: 0 })
const homeNavButtonRefs = new Map()
let scrollFrame = null
let homeScrollFrame = null
let programmaticHomeTarget = ''

function focusMain() {
  layoutMainRef.value?.focus()
}

function setHomeNavButtonRef(element, id) {
  if (element) homeNavButtonRefs.set(id, element)
  else homeNavButtonRefs.delete(id)
}

function updateHomeNavIndicator() {
  const nav = homeNavRef.value
  const button = homeNavButtonRefs.get(activeHomeSection.value)
  if (!nav || !button) {
    homeNavIndicatorStyle.value = { ...homeNavIndicatorStyle.value, opacity: 0 }
    return
  }
  homeNavIndicatorStyle.value = {
    width: `${button.offsetWidth}px`,
    transform: `translateX(${button.offsetLeft}px)`,
    opacity: 1,
  }
}

async function scrollToHomeSection(id) {
  activeHomeSection.value = id
  const hash = `#${id}`
  if (!isPublicHome.value) {
    await router.push({ path: '/home', hash })
    return
  }
  if (route.hash !== hash) {
    void router.replace({ path: '/home', hash })
  }
  await nextTick()
  animateHomeScroll(id)
}

function animateHomeScroll(id) {
  const scroller = layoutMainRef.value
  const target = document.getElementById(id)
  if (!scroller || !target) return

  if (homeScrollFrame !== null) window.cancelAnimationFrame(homeScrollFrame)
  const startTop = scroller.scrollTop
  const scrollerTop = scroller.getBoundingClientRect().top
  const destination = id === 'home-top'
    ? 0
    : Math.max(0, startTop + target.getBoundingClientRect().top - scrollerTop)
  const distance = destination - startTop
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const duration = reduceMotion ? 0 : Math.min(420, Math.max(240, Math.abs(distance) * .16))
  const startedAt = performance.now()
  programmaticHomeTarget = id

  const finish = () => {
    scroller.scrollTop = destination
    programmaticHomeTarget = ''
    homeScrollFrame = null
    activeHomeSection.value = id
  }

  if (!duration || Math.abs(distance) < 2) {
    finish()
    return
  }

  const tick = now => {
    const progress = Math.min(1, (now - startedAt) / duration)
    const eased = 1 - Math.pow(1 - progress, 3)
    scroller.scrollTop = startTop + distance * eased
    if (progress < 1) homeScrollFrame = window.requestAnimationFrame(tick)
    else finish()
  }
  homeScrollFrame = window.requestAnimationFrame(tick)
}

function cancelHomeScroll() {
  if (homeScrollFrame === null) return
  window.cancelAnimationFrame(homeScrollFrame)
  homeScrollFrame = null
  programmaticHomeTarget = ''
  updateActiveHomeSection()
}

function updateActiveHomeSection() {
  scrollFrame = null
  if (!isPublicHome.value) return
  if (programmaticHomeTarget) return

  const scrollerTop = layoutMainRef.value?.getBoundingClientRect().top || 64
  let current = 'home-top'
  for (const item of homeNavItems) {
    const section = document.getElementById(item.id)
    if (section && section.getBoundingClientRect().top <= scrollerTop + 120) {
      current = item.id
    }
  }
  activeHomeSection.value = current
}

function handleMainScroll() {
  if (!isPublicHome.value || scrollFrame !== null) return
  scrollFrame = window.requestAnimationFrame(updateActiveHomeSection)
}

watch(
  () => route.fullPath,
  async () => {
    if (!isPublicHome.value) {
      activeHomeSection.value = 'home-top'
      return
    }

    await nextTick()
    const targetId = route.hash.replace(/^#/, '')
    if (targetId) {
      activeHomeSection.value = targetId
      if (programmaticHomeTarget !== targetId) animateHomeScroll(targetId)
    } else {
      updateActiveHomeSection()
    }
  },
  { immediate: true }
)

watch(activeHomeSection, async () => {
  await nextTick()
  updateHomeNavIndicator()
})

onMounted(async () => {
  window.addEventListener('resize', updateHomeNavIndicator)
  await nextTick()
  updateHomeNavIndicator()
})

onBeforeUnmount(() => {
  if (scrollFrame !== null) window.cancelAnimationFrame(scrollFrame)
  if (homeScrollFrame !== null) window.cancelAnimationFrame(homeScrollFrame)
  window.removeEventListener('resize', updateHomeNavIndicator)
})
</script>

<style scoped>
.app-shell {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100dvh;
  background: var(--surface-canvas);
}

.skip-link {
  position: absolute;
  top: var(--space-2);
  left: var(--space-2);
  z-index: 3000;
  padding: var(--space-2) var(--space-3);
  color: var(--accent-contrast);
  background: var(--accent);
  border-radius: var(--radius-md);
  font-weight: 600;
  transform: translateY(-200%);
}

.skip-link:focus {
  transform: translateY(0);
}

.app-body {
  flex: 1 1 auto;
  display: flex;
  min-height: 0;
}

.app-stage {
  flex: 1 1 auto;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.layout-main {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 0;
  padding: var(--space-6) var(--space-8);
  overflow: hidden auto;
  background: var(--surface-canvas);
}

.scope-notice {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-4);
  border-radius: var(--radius-md);
  background: var(--surface-accent);
}
.scope-notice a { color: var(--accent); }

.layout-main:focus {
  outline: none;
}

.public-main {
  padding: 0;
  background: var(--surface-base);
}

.full-width-main {
  padding: var(--space-6);
}

/* Public home keeps its section tabs; only its treatment follows the shared tokens. */
.public-header {
  flex: 0 0 64px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  min-width: 0;
  padding: 0 var(--space-6);
  background: var(--surface-base);
  border-bottom: 1px solid var(--line-subtle);
}

.home-nav {
  position: relative;
  align-self: center;
  height: 52px;
  display: flex;
  align-items: stretch;
  flex: 1;
  min-width: 0;
  margin: 0 var(--space-4) 0 0;
  overflow-x: auto;
  scrollbar-width: none;
}

.home-nav::-webkit-scrollbar {
  display: none;
}

.home-nav-indicator {
  position: absolute;
  z-index: 2;
  bottom: 0;
  left: 0;
  height: 2px;
  background: var(--accent);
  border-radius: 2px 2px 0 0;
  pointer-events: none;
  will-change: transform, width;
  transition: transform .2s var(--ease-standard), width .2s var(--ease-standard), opacity .12s ease;
}

.home-nav-item {
  position: relative;
  z-index: 1;
  flex: 1 1 0;
  min-width: 96px;
  padding: 0 var(--space-3);
  color: var(--text-subtle);
  background: transparent;
  border: 0;
  border-radius: var(--radius-sm);
  font-size: var(--text-md);
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition: color .15s var(--ease-standard), background-color .15s var(--ease-standard);
  animation: header-nav-in .4s var(--ease-standard) both;
  animation-delay: calc(.06s + var(--nav-delay, 0s));
}

.home-nav-item:hover,
.home-nav-item.active {
  color: var(--accent);
}

.home-nav-item:hover {
  background: var(--surface-hover);
}

.home-nav-item.home-entry {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  min-width: 196px;
  padding-right: var(--space-5);
}

@keyframes header-nav-in {
  from { opacity: 0; transform: translateY(-6px); }
  to { opacity: 1; transform: translateY(0); }
}

@media (max-width: 1023px) {
  .public-header {
    padding: 0 var(--space-4);
  }

  .layout-main {
    padding: var(--space-5) var(--space-5);
  }

  .home-nav-item {
    min-width: 76px;
    padding: 0 var(--space-2);
    font-size: var(--text-sm);
  }
}

@media (max-width: 760px) {
  .public-header {
    padding: 0 var(--space-3);
  }

  .layout-main,
  .full-width-main {
    padding: var(--space-4);
  }

  .layout-main.public-main {
    padding: 0;
  }

  .home-nav {
    margin: 0;
    overflow: visible;
  }

  .home-nav .home-nav-item:not(.home-entry),
  .home-nav-indicator {
    display: none;
  }

  .home-nav-item.home-entry {
    min-width: 0;
    padding: 0;
  }
}

@media (max-width: 480px) {
  .home-brand :deep(.brand-words span) {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .home-nav-item {
    animation: none;
  }

  .home-nav-indicator {
    transition: none;
  }
}
</style>
