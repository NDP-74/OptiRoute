<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'

import { requestEmptyTripReconciliation } from '@/api/dashdocWebhookEventApi'
import { getPlanningSettings, updatePlanningSettings } from '@/api/planningSettingsApi'
import { getApiErrorMessage } from '@/api/utils'
import { createAbsenceType, deleteAbsenceType, getAbsenceTypes, updateAbsenceType, type AbsenceType } from '@/api/absenceApi'
import AppModal from '@/components/ui/AppModal.vue'

const settings = reactive({
    dayStartTime: '05:00',
    dayEndTime: '20:00',
    shortDistanceParkingMaxDistanceKm: 50,
    dashdocWebhookPaused: false,
})
const dashdocEnabled = computed({
    get: () => !settings.dashdocWebhookPaused,
    set: (enabled: boolean) => { settings.dashdocWebhookPaused = !enabled },
})
const loading = ref(true)
const settingsLoaded = ref(false)
const saving = ref(false)
const reconciling = ref(false)
const error = ref('')
const success = ref('')
const types = ref<AbsenceType[]>([])
const typesLoading = ref(true)
const typesLoaded = ref(false)
const typesBusy = ref(false)
const typesError = ref('')
const typesSuccess = ref('')
const typeName = ref('')
const typePaid = ref(true)
const editingType = ref<AbsenceType | null>(null)

function editType(type: AbsenceType) {
    if (typesBusy.value) return
    typesError.value = ''
    typesSuccess.value = ''
    editingType.value = { ...type }
}

async function saveType() {
    if (typesBusy.value || !editingType.value) return
    if (!editingType.value.name.trim()) {
        typesError.value = 'Le libellé est obligatoire.'
        return
    }
    typesBusy.value = true
    typesError.value = ''
    typesSuccess.value = ''
    try {
        const updated = await updateAbsenceType(editingType.value.id, editingType.value.name.trim(), editingType.value.paid)
        types.value = types.value.map(item => item.id === updated.id ? updated : item)
            .sort((a, b) => a.name.localeCompare(b.name, 'fr'))
        editingType.value = null
        typesSuccess.value = 'Type de congés modifié.'
    } catch (reason) {
        typesError.value = getApiErrorMessage(reason, 'Impossible de modifier ce type.')
    } finally {
        typesBusy.value = false
    }
}

async function loadTypes() {
    typesLoading.value = true
    typesError.value = ''
    try {
        types.value = await getAbsenceTypes()
        typesLoaded.value = true
    } catch (reason) {
        typesLoaded.value = false
        typesError.value = getApiErrorMessage(reason, 'Impossible de charger les types de congés.')
    } finally {
        typesLoading.value = false
    }
}

async function addType() {
    if (typesBusy.value || !typesLoaded.value || !typeName.value.trim()) return
    typesBusy.value = true
    typesError.value = ''
    typesSuccess.value = ''
    try {
        const created = await createAbsenceType(typeName.value.trim(), typePaid.value)
        types.value = [...types.value, created].sort((a, b) => a.name.localeCompare(b.name, 'fr'))
        typeName.value = ''
        typePaid.value = true
        typesSuccess.value = 'Type de congés créé.'
    } catch (reason) {
        typesError.value = getApiErrorMessage(reason, 'Impossible de créer ce type.')
    } finally {
        typesBusy.value = false
    }
}

async function removeType(type: AbsenceType) {
    if (typesBusy.value) return
    typesBusy.value = true
    typesError.value = ''
    typesSuccess.value = ''
    try {
        await deleteAbsenceType(type.id)
        types.value = types.value.filter(item => item.id !== type.id)
        typesSuccess.value = 'Type de congés supprimé.'
    } catch (reason) {
        typesError.value = getApiErrorMessage(reason, 'Impossible de supprimer ce type.')
    } finally {
        typesBusy.value = false
    }
}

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

async function reconcileEmptyTrips() {
    reconciling.value = true
    error.value = ''
    success.value = ''
    try {
        await requestEmptyTripReconciliation()
        success.value = 'La réconciliation a été demandée. Elle sera traitée lorsque la synchronisation sera active.'
    } catch (reason) {
        error.value = getApiErrorMessage(reason, 'Impossible de demander la réconciliation des trajets à vide.')
    } finally {
        reconciling.value = false
    }
}

onMounted(loadSettings)
onMounted(loadTypes)
</script>

<template>
    <div class="h-full overflow-y-auto p-6">
        <section class="w-full max-w-3xl space-y-6">
            <header>
                <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Paramètres</h1>
                <p class="mt-2 text-sm text-slate-600">
                    Ces paramètres s’appliquent à l’ensemble de l’application.
                </p>
            </header>

            <section aria-labelledby="planning-title" class="space-y-4">
                <h2 id="planning-title" class="text-xl font-semibold text-slate-900">Planning</h2>
                <form class="space-y-6 rounded-xl border border-slate-200 bg-white p-6 shadow-sm"
                    @submit.prevent="saveSettings">
                    <p v-if="error" role="alert" class="rounded-md bg-red-50 p-3 text-sm text-red-700">{{ error }}</p>
                    <p v-if="success" role="status" class="rounded-md bg-green-50 p-3 text-sm text-green-700">{{ success
                    }}</p>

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
                            L’heure de début doit précéder l’heure de fin. Ces horaires servent aux coupures et aux
                            alertes du planning.
                        </p>
                    </fieldset>

                    <div class="border-t border-slate-200 pt-5">
                        <label class="block text-sm font-medium text-slate-700">
                            Distance maximale du stationnement au tracé (grand régional)
                            <div class="mt-1.5 flex max-w-xs items-center gap-2">
                                <input v-model.number="settings.shortDistanceParkingMaxDistanceKm" type="number" min="0"
                                    step="1" required
                                    class="block w-full rounded-md border border-slate-300 px-3 py-2 text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-100" />
                                <span class="text-slate-600">km</span>
                            </div>
                        </label>
                        <p class="mt-2 text-xs text-slate-500">
                            Le stationnement n’est retenu que si sa distance à vol d’oiseau du tracé est inférieure à
                            cette valeur,
                            puis si le trajet routier et les horaires sont compatibles.
                        </p>
                    </div>

                    <fieldset :disabled="loading || saving || !settingsLoaded"
                        class="border-t border-slate-200 pt-5 disabled:opacity-60">
                        <legend class="text-lg font-medium text-slate-900">Synchronisation Dashdoc</legend>
                        <label class="flex items-center gap-3 text-sm font-medium text-slate-700">
                            <input v-model="dashdocEnabled" type="checkbox"
                                class="h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500" />
                            Activer le traitement de la synchronisation Dashdoc
                        </label>
                        <p class="mt-2 text-xs text-slate-500">
                            En pause, les webhooks restent reçus et enregistrés. Leur traitement et la génération des
                            trajets à vide
                            reprennent automatiquement à la réactivation. Une opération déjà en cours se termine.
                        </p>
                        <p class="mt-2 text-xs text-slate-500">Le changement s’applique après enregistrement.</p>
                        <div class="mt-5">
                            <button type="button" :disabled="reconciling || saving"
                                class="rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-sm hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50"
                                @click="reconcileEmptyTrips">
                                {{ reconciling ? 'Demande en cours…' : 'Actualiser les trajets à vide' }}
                            </button>
                            <p class="mt-2 text-xs text-slate-500">
                                Réexamine toutes les liaisons à vide en arrière-plan, sans enregistrer les paramètres
                                modifiés.
                                En pause, la demande attend la réactivation de la synchronisation.
                            </p>
                        </div>
                    </fieldset>

                    <div class="flex justify-end border-t border-slate-200 pt-5">
                        <button type="submit"
                            :disabled="loading || saving || reconciling || !settingsLoaded || settings.dayStartTime >= settings.dayEndTime"
                            class="rounded-md bg-blue-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50">
                            {{ saving ? 'Enregistrement…' : 'Enregistrer' }}
                        </button>
                    </div>
                </form>
            </section>

            <section id="conges" aria-labelledby="conges-title" class="space-y-4">
                <h2 id="conges-title" class="text-xl font-semibold text-slate-900">Congés</h2>
                <p v-if="typesLoading" role="status" class="text-sm text-slate-500">Chargement des types de congés…</p>
                <p v-if="typesError" role="alert" class="rounded-md bg-red-50 p-3 text-sm text-red-700">
                    {{ typesError }}
                    <button v-if="!typesLoaded && !typesLoading" type="button" class="ml-2 font-semibold underline"
                        @click="loadTypes">Réessayer</button>
                </p>
                <p v-if="typesSuccess" role="status" class="rounded-md bg-green-50 p-3 text-sm text-green-700">{{
                    typesSuccess }}</p>
                <template v-if="typesLoaded">
                    <div class="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
                        <h3 class="text-lg font-medium text-slate-900">Types de congés</h3>
                        <form class="mt-4 flex flex-wrap items-end gap-3" @submit.prevent="addType">
                            <label class="label">Libellé<input v-model="typeName" class="field" type="text"
                                    maxlength="100" required :disabled="typesBusy" /></label>
                            <label class="flex items-center gap-2 text-sm text-slate-700"><input v-model="typePaid"
                                    type="checkbox" :disabled="typesBusy" /> Congés rémunéré</label>
                            <button class="primary" type="submit"
                                :disabled="typesBusy || !typeName.trim()">Créer</button>
                        </form>
                    </div>
                    <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                        <table class="w-full text-left text-sm">
                            <thead class="bg-slate-50 text-slate-600">
                                <tr>
                                    <th>Libellé</th>
                                    <th>Congés rémunéré</th>
                                    <th><span class="sr-only">Action</span></th>
                                </tr>
                            </thead>
                            <tbody>
                                <tr v-for="type in types" :key="type.id" class="border-t border-slate-100">
                                    <td>{{ type.name }}</td>
                                    <td>{{ type.paid ? 'Oui' : 'Non' }}</td>
                                    <td>
                                        <div class="flex gap-2">
                                            <button class="primary" type="button" :disabled="typesBusy"
                                                :aria-label="`Modifier ${type.name}`"
                                                @click="editType(type)">Modifier</button>
                                            <button class="primary danger" type="button" :disabled="typesBusy"
                                                :aria-label="`Supprimer ${type.name}`"
                                                @click="removeType(type)">Supprimer</button>
                                        </div>
                                    </td>
                                </tr>
                            </tbody>
                        </table>
                        <p v-if="!types.length" class="p-5 text-sm text-slate-500">Aucun type de congés créé.</p>
                    </div>
                </template>
            </section>

            <section aria-labelledby="future-title" class="rounded-xl border border-dashed border-slate-300 p-6">
                <h2 id="future-title" class="text-xl font-semibold text-slate-900">À venir</h2>
                <p class="mt-2 text-sm text-slate-500">Les futures sections de paramètres seront ajoutées ici.</p>
            </section>
        </section>
        <AppModal :show="editingType !== null" panel-class="max-w-lg" @close="!typesBusy && (editingType = null)">
            <form v-if="editingType" class="space-y-4" @submit.prevent="saveType">
                <h2 class="text-lg font-semibold text-slate-900">Modifier le type de congés</h2>
                <label class="label">Libellé
                    <input v-model="editingType.name" class="field" type="text" maxlength="100" required
                        :disabled="typesBusy" />
                </label>
                <label class="flex items-center gap-2 text-sm text-slate-700">
                    <input v-model="editingType.paid" type="checkbox" :disabled="typesBusy" /> Congés rémunéré
                </label>
                <p v-if="typesError" role="alert" class="rounded-md bg-red-50 p-3 text-sm text-red-700">{{ typesError }}
                </p>
                <div class="flex justify-end gap-2">
                    <button class="secondary" type="button" :disabled="typesBusy"
                        @click="editingType = null">Annuler</button>
                    <button class="primary" type="submit" :disabled="typesBusy || !editingType.name.trim()">{{ typesBusy
                        ?
                        'Enregistrement…' : 'Enregistrer' }}</button>
                </div>
            </form>
        </AppModal>
    </div>
</template>

<style scoped>
.label {
    display: flex;
    flex-direction: column;
    gap: .25rem;
    font-size: .875rem;
    font-weight: 500;
    color: #334155;
}

.field {
    border: 1px solid #cbd5e1;
    border-radius: .5rem;
    background: white;
    padding: .5rem .75rem;
    font-size: .875rem;
    color: #0f172a;
}

.primary {
    border-radius: .5rem;
    background: #2563eb;
    padding: .5rem .75rem;
    font-size: .875rem;
    font-weight: 600;
    color: white;
}

.primary:hover {
    background: #1d4ed8;
}

.danger {
    background: #dc2626;
}

.danger:hover {
    background: #b91c1c;
}

.secondary {
    border: 1px solid #cbd5e1;
    border-radius: .5rem;
    padding: .4rem .65rem;
    font-size: .875rem;
    color: #334155;
}

button:disabled {
    cursor: not-allowed;
    opacity: .5;
}

th,
td {
    padding: .75rem 1rem;
    vertical-align: middle;
}
</style>
