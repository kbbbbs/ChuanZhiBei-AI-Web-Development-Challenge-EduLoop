<template>
  <div class="auth-shell">
    <header class="auth-topline">
      <router-link to="/" aria-label="返回 EduLoop 入口"><BrandMark /></router-link>
      <ThemeToggle />
    </header>
    <main class="auth-main" :aria-labelledby="headingId">
      <div class="auth-panel">
        <h1 :id="headingId">{{ title }}</h1>
        <slot />
      </div>
    </main>
  </div>
</template>

<script setup>
import BrandMark from '@/components/ui/BrandMark.vue'
import ThemeToggle from '@/components/ui/ThemeToggle.vue'

defineProps({
  title: { type: String, required: true },
  headingId: { type: String, default: 'auth-heading' },
})
</script>

<style scoped>
.auth-shell {
  min-height: 100dvh;
  background: var(--surface-base);
  display: flex;
  flex-direction: column;
  border-top: 4px solid #14233b;
}
.auth-topline {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 64px;
  padding: 0 clamp(18px, 3vw, 54px);
  border-bottom: 1px solid var(--line-subtle);
}
.auth-topline a { text-decoration: none; }
.auth-main {
  display: grid;
  flex: 1;
  place-items: center;
  padding: clamp(24px, 5vh, 72px) 20px clamp(40px, 11vh, 128px);
}
.auth-panel { width: min(100%, 408px); min-width: 0; }
h1 { font-size: clamp(24px, 3vw, 30px); line-height: 1.35; margin: 0 0 30px; }
.auth-panel :deep(.el-form-item__label) { color: var(--text-strong); font-weight: 500; }
.auth-panel :deep(.el-input__wrapper) { min-height: 44px; }
.auth-panel :deep(.auth-submit) { width: 100%; min-height: 44px; }
.auth-panel :deep(.auth-switch) { border-top: 1px solid var(--line-subtle); padding-top: 20px; margin-top: 26px; }
@media (max-width: 600px) {
  .auth-main { align-items: start; }
  .auth-panel :deep(input) { font-size: 16px; }
}
</style>
