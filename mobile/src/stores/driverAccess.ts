import { ref } from 'vue'
import { defineStore } from 'pinia'

export const useDriverAccessStore = defineStore('driverAccess', () => {
  const allowed = ref(false)
  return { allowed }
})
