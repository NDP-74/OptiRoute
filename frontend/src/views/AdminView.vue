<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Search, Users, X } from 'lucide-vue-next'

import { getUsers } from '@/api/userApi'
import { getDashdocWebhookEvents } from '@/api/dashdocWebhookEventApi'
import { getApiErrorMessage } from '@/api/utils'

import type { User } from '@/models/User'
import type { DashdocWebhookEvent } from '@/api/dashdocWebhookEventApi'

import UserModal from '@/components/users/UserModal.vue'
import DeleteUserModal from '@/components/users/DeleteUserModal.vue'
import AppDropdown from '@/components/ui/AppDropdown.vue'
import { formatDateTime } from '@/utils/formatters'

const users = ref<User[]>([])
const searchQuery = ref('')

const showCreateModal = ref(false)
const usersError = ref('')
const webhookEvents = ref<DashdocWebhookEvent[]>([])
const webhookPage = ref(0)
const webhookHasNext = ref(false)
const webhookLoading = ref(false)
const webhookError = ref('')
const expandedWebhookId = ref<string | null>(null)

const filteredUsers = computed(() => {
    const query = searchQuery.value.trim().toLocaleLowerCase()
    if (!query) {
        return users.value
    }

    return users.value.filter(user =>
        `${user.firstName} ${user.lastName} ${user.email}`.toLocaleLowerCase().includes(query),
    )
})

const loadUsers = async () => {
    usersError.value = ''
    try {
        users.value = await getUsers()
    } catch (error) {
        usersError.value = getApiErrorMessage(error, 'Impossible de charger les utilisateurs.')
    }
}

const loadWebhookEvents = async (page: number) => {
    webhookLoading.value = true
    webhookError.value = ''
    try {
        const result = await getDashdocWebhookEvents(page)
        webhookEvents.value = result.events
        webhookHasNext.value = result.hasNext
        webhookPage.value = page
        expandedWebhookId.value = null
    } catch (error) {
        webhookError.value = getApiErrorMessage(error, 'Impossible de charger les événements Dashdoc.')
    } finally {
        webhookLoading.value = false
    }
}

onMounted(() => {
    void loadUsers()
    void loadWebhookEvents(0)
})

type UserAction = 'edit' | 'delete' | null

const activeAction = ref<UserAction>(null)
const selectedUser = ref<User | null>(null)
const openDropdownId = ref<number | null>(null)

const openEditUserModal = (user: User) => {
    selectedUser.value = user
    activeAction.value = 'edit'
}

const askDeleteUser = (user: User) => {
    selectedUser.value = user
    activeAction.value = 'delete'
}

const closeUserAction = () => {
    selectedUser.value = null
    activeAction.value = null
}

</script>

<template>
    <div class="w-full space-y-6">
        <header class="flex w-full max-w-5xl flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
            <div>
                <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Utilisateurs</h1>
            </div>

            <button type="button" @click="showCreateModal = true"
                class="inline-flex items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-medium text-white shadow-sm transition hover:bg-blue-700 focus:outline-none focus:ring-4 focus:ring-blue-100">
                <Users class="h-4 w-4" />
                Ajouter un utilisateur
            </button>
        </header>

        <section class="w-full max-w-5xl overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
            <div
                class="flex flex-col gap-3 border-b border-slate-100 px-4 py-4 sm:flex-row sm:items-center sm:justify-between sm:px-5">
                <div class="flex items-center gap-2 text-sm text-slate-500">
                    <span class="font-semibold text-slate-900">{{ users.length }}</span>
                    <span>{{ users.length === 1 ? 'utilisateur' : 'utilisateurs' }}</span>
                    <span v-if="searchQuery.trim()" class="text-slate-400">· {{ filteredUsers.length }}
                        résultat(s)</span>
                </div>

                <div class="relative w-full sm:max-w-xs">
                    <Search
                        class="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                    <input v-model="searchQuery" type="search" placeholder="Rechercher un nom ou un email"
                        aria-label="Rechercher un utilisateur"
                        class="w-full rounded-xl border border-slate-200 bg-slate-50 py-2.5 pl-9 pr-9 text-sm text-slate-700 outline-none transition placeholder:text-slate-400 focus:border-blue-400 focus:bg-white focus:ring-4 focus:ring-blue-50" />
                    <button v-if="searchQuery" type="button" aria-label="Effacer la recherche" @click="searchQuery = ''"
                        class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1 text-slate-400 transition hover:bg-slate-200 hover:text-slate-700">
                        <X class="h-4 w-4" />
                    </button>
                </div>
            </div>

            <p v-if="usersError" role="alert" class="px-4 py-3 text-sm text-red-600">{{ usersError }}</p>
            <div class="max-h-[calc(100vh-21rem)] overflow-auto">
                <table class="min-w-full divide-y divide-gray-200">
                    <thead class="sticky top-0 z-10 bg-gray-50">
                        <tr>
                            <th scope="col" class="whitespace-nowrap px-4 py-3 text-left text-sm font-semibold text-gray-700">Utilisateur</th>
                            <th scope="col" class="whitespace-nowrap px-4 py-3 text-left text-sm font-semibold text-gray-700">Email</th>
                            <th scope="col" class="whitespace-nowrap px-4 py-3 text-right text-sm font-semibold text-gray-700">Actions</th>
                        </tr>
                    </thead>

                    <tbody class="divide-y divide-gray-100">
                        <tr v-for="user in filteredUsers" :key="user.id" class="transition-colors hover:bg-gray-50">
                            <td class="whitespace-nowrap px-4 py-3 text-sm font-medium text-gray-900">
                                <div class="flex items-center gap-3">
                                    <span
                                        class="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-blue-50 text-xs font-semibold text-blue-700">
                                        {{ `${user.firstName.charAt(0)}${user.lastName.charAt(0)}`.toLocaleUpperCase()
                                        }}
                                    </span>
                                    <span class="font-medium text-slate-800">{{ user.firstName }} {{ user.lastName
                                        }}</span>
                                </div>
                            </td>
                            <td class="whitespace-nowrap px-4 py-3 text-sm text-gray-600">{{ user.email }}</td>
                            <td class="whitespace-nowrap px-4 py-3 text-right">
                                <AppDropdown :open="openDropdownId === user.id" @update:open="value => {
                                    openDropdownId = value ? user.id : null
                                }" v-slot="{ close }">
                                    <button type="button"
                                        class="flex w-full items-center px-4 py-2 text-sm text-slate-700 hover:bg-slate-50"
                                        @click="close(); openEditUserModal(user)">
                                        Modifier
                                    </button>
                                    <button type="button"
                                        class="flex w-full items-center px-4 py-2 text-sm text-red-600 hover:bg-red-50"
                                        @click="close(); askDeleteUser(user)">
                                        Supprimer
                                    </button>
                                </AppDropdown>
                            </td>
                        </tr>

                        <tr v-if="filteredUsers.length === 0 && !usersError">
                            <td colspan="3" class="px-4 py-10 text-center text-sm text-gray-500">
                                {{ users.length === 0 ? 'Aucun utilisateur pour le moment.' : 'Aucun résultat.' }}
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </section>

        <section class="space-y-4">
            <div class="flex flex-wrap items-center justify-between gap-3">
                <h2 class="text-xl font-semibold text-slate-900">Événements webhook Dashdoc</h2>
                <button type="button" :disabled="webhookLoading" @click="loadWebhookEvents(0)"
                    class="rounded-md border border-gray-300 bg-white px-3 py-2 text-sm text-gray-700 shadow-sm hover:bg-gray-50 disabled:opacity-50">
                    Actualiser
                </button>
            </div>
            <p v-if="webhookError" role="alert" class="text-sm text-red-600">{{ webhookError }}</p>
            <div class="max-h-[calc(100vh-21rem)] w-full overflow-auto rounded-xl border border-gray-200 bg-white shadow-sm">
                <table class="w-full table-fixed divide-y divide-gray-200">
                    <thead class="sticky top-0 z-10 bg-gray-50">
                        <tr>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">ID</th>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">Transport</th>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">Date de l'événement</th>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">Statut</th>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">Tentatives</th>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">Prochaine tentative</th>
                            <th scope="col" class="break-words px-2 py-3 text-left text-sm font-semibold text-gray-700 sm:px-4">Détails</th>
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-gray-100">
                        <template v-for="event in webhookEvents" :key="event.id">
                            <tr class="transition-colors hover:bg-gray-50">
                                <td class="break-all px-2 py-3 text-sm font-medium text-gray-900 sm:px-4">{{ event.id }}</td>
                                <td class="break-all px-2 py-3 text-sm text-gray-600 sm:px-4">{{ event.transportUid }}</td>
                                <td class="break-words px-2 py-3 text-sm text-gray-600 sm:px-4">{{ formatDateTime(event.eventCreated) }}</td>
                                <td class="break-words px-2 py-3 text-sm text-gray-600 sm:px-4">{{ event.status }}</td>
                                <td class="px-2 py-3 text-sm text-gray-600 sm:px-4">{{ event.attempts }}</td>
                                <td class="break-words px-2 py-3 text-sm text-gray-600 sm:px-4">{{ formatDateTime(event.nextAttempt) }}</td>
                                <td class="break-words px-2 py-3 text-sm sm:px-4">
                                    <button type="button" class="w-full break-words text-left text-indigo-600 hover:text-indigo-800"
                                        :aria-expanded="expandedWebhookId === event.id"
                                        @click="expandedWebhookId = expandedWebhookId === event.id ? null : event.id">
                                        {{ expandedWebhookId === event.id ? 'Masquer' : 'Consulter' }}
                                    </button>
                                </td>
                            </tr>
                            <tr v-if="expandedWebhookId === event.id">
                                <td colspan="7" class="px-2 py-3 text-sm text-gray-600 sm:px-4">
                                    <div class="space-y-2">
                                        <div class="break-words"><span class="font-semibold">Dernière erreur :</span> {{ event.lastError || 'Aucune' }}</div>
                                        <div class="font-semibold">Payload :</div>
                                        <pre class="max-h-60 overflow-y-auto whitespace-pre-wrap break-all rounded bg-gray-100 p-2 text-xs">{{ event.payload }}</pre>
                                    </div>
                                </td>
                            </tr>
                        </template>
                        <tr v-if="webhookEvents.length === 0 && !webhookLoading && !webhookError">
                            <td colspan="7" class="px-4 py-10 text-center text-sm text-gray-500">Aucun événement webhook Dashdoc.</td>
                        </tr>
                        <tr v-if="webhookLoading && webhookEvents.length === 0">
                            <td colspan="7" class="px-4 py-10 text-center text-sm text-gray-500">Chargement des événements...</td>
                        </tr>
                    </tbody>
                </table>
            </div>
            <div class="flex items-center justify-end gap-3 text-sm text-gray-600">
                <button type="button" :disabled="webhookLoading || webhookPage === 0" @click="loadWebhookEvents(webhookPage - 1)"
                    class="rounded-md border border-gray-300 bg-white px-3 py-2 hover:bg-gray-50 disabled:opacity-50">Précédent</button>
                <span>Page {{ webhookPage + 1 }}</span>
                <button type="button" :disabled="webhookLoading || !webhookHasNext" @click="loadWebhookEvents(webhookPage + 1)"
                    class="rounded-md border border-gray-300 bg-white px-3 py-2 hover:bg-gray-50 disabled:opacity-50">Suivant</button>
            </div>
        </section>

        <UserModal :show="showCreateModal" @close="showCreateModal = false" @created="loadUsers" />

        <DeleteUserModal :show="activeAction === 'delete'" :user="selectedUser" @close="closeUserAction"
            @deleted="loadUsers" />

        <UserModal :show="activeAction === 'edit'" :user="selectedUser" @close="closeUserAction"
            @updated="loadUsers" />
    </div>
</template>