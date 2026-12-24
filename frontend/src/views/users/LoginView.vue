<script setup lang="ts">
import { ref } from 'vue'
import { login as loginWithPassword } from '@/api/authApi'
import { useAuthStore } from '@/stores/authStore'
import { useRouter } from 'vue-router'

const login = ref('')
const password = ref('')

const authStore = useAuthStore()
const router = useRouter()

const loading = ref(false)

const handleLogin = async () => {
    try {
        loading.value = true

        const response = await loginWithPassword(login.value, password.value)
        if (response.role !== 'OPERATOR') {
            password.value = ''
            alert('Ce compte ne peut pas accéder à l’application web.')
            return
        }
        password.value = ''
        authStore.setToken(response.token, response.firstName, response.lastName)
        router.push('/homepage')
    } catch (e) {
        alert('Invalid credentials')
    } finally {
        loading.value = false
    }
}
</script>

<template>
    <div class="min-h-screen flex items-center justify-center bg-gradient-to-br from-gray-100 to-gray-300">

        <div class="w-full max-w-md bg-white rounded-2xl shadow-xl p-8">

            <!-- LOGO -->
            <div class="h-16 flex items-center justify-center px-4 bg-white">

                <img src="@/assets/images/logo.png" alt="OptiRoute logo" class="h-8 w-auto object-contain" />

            </div>

            <p class="text-center text-gray-500 mb-8">Connectez-vous à votre compte</p>

            <div class="space-y-4">

                <input v-model="login" type="text" placeholder="Identifiant"
                    autocomplete="username"
                    class="w-full px-4 py-3 border rounded-xl focus:outline-none focus:ring-2 focus:ring-blue-500" />

                <input v-model="password" type="password" placeholder="Mot de passe"
                    class="w-full px-4 py-3 border rounded-xl focus:outline-none focus:ring-2 focus:ring-blue-500" />

                <button @click="handleLogin" :disabled="loading"
                    class="w-full bg-blue-600 hover:bg-blue-700 text-white py-3 rounded-xl font-semibold transition-all duration-200 hover:scale-[1.02]">
                    {{ loading ? 'Connexion en cours' : 'Se connecter' }}
                </button>

            </div>

        </div>

    </div>
</template>