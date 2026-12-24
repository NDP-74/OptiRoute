import { Capacitor } from '@capacitor/core'

export const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL ??
  (Capacitor.isNativePlatform() ? 'http://10.0.2.2:8080' : '')).replace(/\/$/, '')
