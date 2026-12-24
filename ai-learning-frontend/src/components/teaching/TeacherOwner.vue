<template>
  <span v-if="row.teacherId > 0" class="owner" :class="{ inline }">
    <span>{{ row.teacherName || '教师' }}</span><small>#{{ row.teacherId }}</small>
  </span>
  <span v-else class="unassigned">未关联教师</span>
</template>

<script setup>
defineProps({ row: {type:Object, required:true}, inline:Boolean })
</script>

<style scoped>
.owner { display:flex; align-items:baseline; flex-wrap:wrap; gap:0 6px; overflow-wrap:anywhere; }
.owner small, .unassigned, .owner.inline { color:var(--text-subtle); font-size:var(--text-xs); }
.owner small { font-variant-numeric:tabular-nums; }
.unassigned { display:block; }
.inline { max-width:140px; line-height:1.5; margin-top:4px; }
</style>
