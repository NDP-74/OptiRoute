import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

export const useDriverAccessStore = defineStore('driverAccess', () => {
  const token = ref<string | null>(null)
  const allowed = computed(() => token.value !== null)

  function setToken(value: string) {
    token.value = value
  }

  function logout() {
    token.value = null
  }

  return { token, allowed, setToken, logout }
})
