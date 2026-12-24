<script setup lang="ts">
import { ref } from 'vue'
import { Capacitor } from '@capacitor/core'
import { useRouter } from 'vue-router'
import logo from '@/assets/logo-optiroute.png'
import { useDriverAccessStore } from '@/stores/driverAccess'

const login = ref('')
const password = ref('')
const error = ref('')
const submitting = ref(false)
const router = useRouter()
const driverAccess = useDriverAccessStore()

async function submitLogin() {
  const value = login.value.trim()
  if (!value) {
    error.value = 'Veuillez saisir votre identifiant.'
    return
  }

  submitting.value = true
  error.value = ''
  const baseUrl = import.meta.env.VITE_API_BASE_URL ??
    (Capacitor.isNativePlatform() ? 'http://10.0.2.2:8080' : '')
  try {
    const response = await fetch(`${baseUrl.replace(/\/$/, '')}/api/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ login: value, password: password.value }),
    })
    if (response.status === 401) {
      error.value = 'Identifiant ou mot de passe incorrect.'
      return
    }
    if (!response.ok) {
      error.value = 'Le service de connexion est indisponible. Vérifiez la configuration du serveur.'
      return
    }

    const result: { token: string; role: string } = await response.json()
    if (result.role !== 'DRIVER') {
      password.value = ''
      error.value = 'Ce compte ne peut pas accéder à l’application chauffeur.'
      return
    }
    password.value = ''
    driverAccess.setToken(result.token)
    await router.push({ name: 'driver-home' })
  } catch {
    error.value = 'Impossible de joindre le serveur. Vérifiez votre connexion et son adresse.'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="login-page">
    <section class="login-card" aria-labelledby="login-title">
      <img :src="logo" alt="OptiRoute" class="logo" />

      <h1 id="login-title">Connexion</h1>
      <p class="subtitle">Connectez-vous à votre compte</p>

      <form class="login-form" @submit.prevent="submitLogin">
        <div class="field">
          <label for="login">Identifiant conducteur</label>
          <input
            id="login"
            v-model="login"
            type="text"
            name="login"
            placeholder="Votre identifiant"
            autocomplete="username"
            autocapitalize="none"
            maxlength="255"
            required
          />
        </div>

        <div class="field">
          <label for="password">Mot de passe</label>
          <input
            id="password"
            v-model="password"
            type="password"
            name="password"
            placeholder="Votre mot de passe"
            autocomplete="current-password"
            required
          />
        </div>

        <button type="submit" :disabled="submitting">{{ submitting ? 'Connexion…' : 'Se connecter' }}</button>
        <p v-if="error" class="notice" role="alert">{{ error }}</p>
      </form>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  min-height: 100dvh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: max(24px, env(safe-area-inset-top)) max(20px, env(safe-area-inset-right))
    max(24px, env(safe-area-inset-bottom)) max(20px, env(safe-area-inset-left));
  background: linear-gradient(to bottom right, #f3f4f6, #d1d5db);
}

.login-card {
  width: 100%;
  max-width: 448px;
  padding: 36px 24px;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 20px 25px -5px rgb(0 0 0 / 0.1), 0 8px 10px -6px rgb(0 0 0 / 0.1);
}

.logo {
  display: block;
  width: min(100%, 220px);
  height: auto;
  margin: 0 auto 30px;
}

h1 {
  margin: 0;
  text-align: center;
  font-size: 24px;
  line-height: 1.3;
}

.subtitle {
  margin: 8px 0 30px;
  color: #6b7280;
  text-align: center;
  line-height: 1.5;
}

.login-form {
  display: grid;
  gap: 20px;
}

.field {
  display: grid;
  gap: 8px;
}

label {
  font-size: 14px;
  font-weight: 600;
}

input {
  width: 100%;
  min-height: 50px;
  padding: 12px 16px;
  border: 1px solid #d1d5db;
  border-radius: 12px;
  color: #1f2937;
  background: #fff;
}

input::placeholder {
  color: #6b7280;
}

input:focus-visible,
button:focus-visible {
  outline: 2px solid #3b82f6;
  outline-offset: 2px;
}

button {
  min-height: 50px;
  margin-top: 4px;
  border: 0;
  border-radius: 12px;
  background: #2563eb;
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}

button:hover {
  background: #1d4ed8;
}

.notice {
  margin: 0;
  color: #4b5563;
  font-size: 14px;
  line-height: 1.5;
  text-align: center;
}

@media (min-width: 480px) {
  .login-card {
    padding: 40px;
  }
}
</style>
