<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import { getPlanningSettings, updatePlanningSettings } from '@/api/planningSettingsApi'
import { getApiErrorMessage } from '@/api/utils'

const settings = reactive({
    dayStartTime: '05:00',
    dayEndTime: '20:00',
    shortDistanceParkingMaxDistanceKm: 50,
})
const loading = ref(true)
const settingsLoaded = ref(false)
const saving = ref(false)
const error = ref('')
const success = ref('')

async function loadSettings() {
    loading.value = true
    error.value = ''
    try {
        Object.assign(settings, await getPlanningSettings())
        settingsLoaded.value = true
    } catch (reason) {
        settingsLoaded.value = false
        error.value = getApiErrorMessage(reason, 'Impossible de charger les paramètres de planification.')
    } finally {
        loading.value = false
    }
}

async function saveSettings() {
    saving.value = true
    error.value = ''
    success.value = ''
    try {
        Object.assign(settings, await updatePlanningSettings({ ...settings }))
        success.value = 'Les paramètres ont été enregistrés.'
    } catch (reason) {
        error.value = getApiErrorMessage(reason, 'Impossible d’enregistrer les paramètres.')
    } finally {
        saving.value = false
    }
}

onMounted(loadSettings)
</script>

<template>
    <div class="h-full overflow-y-auto p-6">
        <section class="mx-auto max-w-3xl space-y-6">
            <header>
                <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Paramètres de planification</h1>
                <p class="mt-2 text-sm text-slate-600">
                    Ces paramètres s’appliquent à l’ensemble de l’application.
                </p>
            </header>

            <form class="space-y-6 rounded-xl border border-slate-200 bg-white p-6 shadow-sm" @submit.prevent="saveSettings">
                <p v-if="error" role="alert" class="rounded-md bg-red-50 p-3 text-sm text-red-700">{{ error }}</p>
                <p v-if="success" role="status" class="rounded-md bg-green-50 p-3 text-sm text-green-700">{{ success }}</p>

                <fieldset :disabled="loading || saving || !settingsLoaded" class="space-y-5 disabled:opacity-60">
                    <legend class="text-lg font-medium text-slate-900">Horaires habituels de la journée</legend>
                    <div class="grid gap-5 sm:grid-cols-2">
                        <label class="block text-sm font-medium text-slate-700">
                            Heure de début
                            <input v-model="settings.dayStartTime" type="time" required
                                class="mt-1.5 block w-full rounded-md border border-slate-300 px-3 py-2 text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100" />
                        </label>
                        <label class="block text-sm font-medium text-slate-700">
                            Heure de fin
                            <input v-model="settings.dayEndTime" type="time" required
                                class="mt-1.5 block w-full rounded-md border border-slate-300 px-3 py-2 text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100" />
                        </label>
                    </div>
                    <p class="text-xs text-slate-500">
                        L’heure de début doit précéder l’heure de fin. Ces horaires servent aux coupures et aux alertes du planning.
                    </p>
                </fieldset>

                <div class="border-t border-slate-200 pt-5">
                    <label class="block text-sm font-medium text-slate-700">
                        Distance maximale du stationnement au tracé (grand régional)
                        <div class="mt-1.5 flex max-w-xs items-center gap-2">
                            <input v-model.number="settings.shortDistanceParkingMaxDistanceKm" type="number" min="0" step="1" required
                                class="block w-full rounded-md border border-slate-300 px-3 py-2 text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100" />
                            <span class="text-slate-600">km</span>
                        </div>
                    </label>
                    <p class="mt-2 text-xs text-slate-500">
                        Le stationnement n’est retenu que si sa distance à vol d’oiseau du tracé est inférieure à cette valeur,
                        puis si le trajet routier et les horaires sont compatibles.
                    </p>
                </div>

                <div class="flex justify-end border-t border-slate-200 pt-5">
                    <button type="submit" :disabled="loading || saving || !settingsLoaded || settings.dayStartTime >= settings.dayEndTime"
                        class="rounded-md bg-blue-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50">
                        {{ saving ? 'Enregistrement…' : 'Enregistrer' }}
                    </button>
                </div>
            </form>
        </section>
    </div>
</template>
