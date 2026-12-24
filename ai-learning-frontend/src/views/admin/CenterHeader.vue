<template>
  <header class="center-head">
    <h1>{{ title }}</h1>
    <div class="head-actions"><slot /></div>
  </header>
</template>

<script setup>
defineProps({ title: { type: String, required: true } })
</script>

<style scoped>
.center-head, .head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.center-head { justify-content: space-between; }
h1 { font-size: var(--list-title); line-height: 1.4; margin: 0; color: var(--text-strong); }
.head-actions :deep(:is(a,button)) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 1px solid var(--line-default);
  border-radius: var(--radius-sm);
  color: var(--text-body);
  background: var(--surface-base);
  font: inherit;
  font-size: 14px;
  min-height: 34px;
  text-decoration: none;
  padding: 5px 12px;
  cursor: pointer;
}
.head-actions :deep(:is(a,button):hover) { color: var(--accent); background: var(--surface-hover); }
@media(max-width:720px) { .head-actions :deep(:is(a,button)) { min-height:44px; } }
</style>
