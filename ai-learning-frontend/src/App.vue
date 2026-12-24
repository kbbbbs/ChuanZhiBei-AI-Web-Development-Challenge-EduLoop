<template>
  <router-view />
</template>

<script setup>
import { watch } from 'vue'
import { useUserStore } from '@/store/user'
import { resetTeachingContext } from '@/composables/useTeachingContext'
import { resetAssistantWorkspaces } from '@/composables/useAssistant'

// Also reset on logout from a screen outside MainLayout.
const user = useUserStore()
watch([() => user.userId, () => user.roleCode, () => user.isLoggedIn], () => {
  resetTeachingContext()
  resetAssistantWorkspaces()
}, { flush: 'sync' })
</script>
