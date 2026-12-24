import { defineStore } from 'pinia'
import { pendingKeys } from '@/components/assessment/wizard'
import { clearUserSession, loadUserSession, saveUserSession } from '@/utils/userSession'

export const useUserStore = defineStore('user', {
  state: loadUserSession,

  actions: {
    setUser(data) {
      this.token = data.token
      this.userId = data.userId == null ? '' : String(data.userId)
      this.username = data.username
      this.nickname = data.nickname || data.username
      this.email = data.email || ''
      this.phone = data.phone || ''
      this.avatar = data.avatar || ''
      this.roleCode = (data.roleCode || '').toLowerCase()

      saveUserSession(this, true)
    },

    updateProfile(data) {
      this.nickname = data.nickname || this.username
      this.email = data.email || ''
      this.phone = data.phone || ''
      this.avatar = data.avatar || ''
      saveUserSession(this)
    },

    logout() {
      for (const key of pendingKeys(this.userId)) sessionStorage.removeItem(key)
      clearUserSession(this.token)
      this.$reset()
    }
  },

  getters: {
    isLoggedIn: (state) => !!state.token,
    isAdmin: (state) => state.roleCode === 'admin',
    isTeacher: (state) => state.roleCode === 'teacher',
    isStudent: (state) => state.roleCode === 'student',
  }
})
