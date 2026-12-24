<template>
  <div class="app-empty">
    <el-empty :description="description" :image-size="120">
      <template #image>
        <svg viewBox="0 0 144 96" fill="none" aria-hidden="true">
          <ellipse cx="72" cy="49" rx="62" ry="25" transform="rotate(-14 72 49)" stroke="var(--line-accent)" stroke-dasharray="4 4" />
          <rect x="46" y="18" width="53" height="62" rx="8" transform="rotate(-13 72 49)" fill="var(--surface-accent-strong)" stroke="var(--line-accent)" />
          <g transform="rotate(9 72 49)">
            <rect x="52" y="16" width="50" height="62" rx="7" fill="var(--surface-base)" stroke="var(--accent)" stroke-width="1.5" />
            <path d="M63 30h13" stroke="var(--accent)" stroke-width="4" stroke-linecap="round" />
            <path d="M63 41h27m-27 9h21m-21 9h14" stroke="var(--line-accent)" stroke-width="3" stroke-linecap="round" />
          </g>
          <path d="m107 47 3 9 9 3-9 3-3 9-3-9-9-3 9-3z" fill="var(--positive)" />
          <circle cx="29" cy="42" r="4" fill="var(--accent)" />
        </svg>
      </template>
      <template #default>
        <slot />
      </template>
    </el-empty>
  </div>
</template>

<script setup>
defineProps({
  description: {
    type: String,
    default: '暂无数据',
  },
})
</script>

<style scoped>
.app-empty {
  padding: 16px 0;
}
.app-empty :deep(.el-empty) {
  padding: 22px 0;
}
.app-empty :deep(.el-empty__description) {
  margin-top: 10px;
}
.app-empty :deep(.el-empty__description p) {
  color: var(--text-subtle);
  line-height: 1.7;
}
</style>
