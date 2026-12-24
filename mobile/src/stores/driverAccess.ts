import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

export const useDriverAccessStore = defineStore('driverAccess', () => {
  const token = ref<string | null>(null)
  const firstName = ref('')
  const lastName = ref('')
  const allowed = computed(() => token.value !== null)

  function setToken(value: string, givenName: string, familyName: string) {
    token.value = value
    firstName.value = givenName
    lastName.value = familyName
  }

  function logout() {
    token.value = null
    firstName.value = ''
    lastName.value = ''
  }

  return { token, firstName, lastName, allowed, setToken, logout }
})
