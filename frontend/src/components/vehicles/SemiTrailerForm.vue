<script setup lang="ts">
import { computed, ref } from "vue"
import { Pencil } from "lucide-vue-next"

import type { TrailerTypeOption } from "@/api/vehicle/semiTrailerApi"
import type { SemiTrailerFormData } from "@/models/vehicle/SemiTrailer"

import CreateSelect from "@/components/ui/CreateSelect.vue"
import VehicleRegistrationInput from "@/components/vehicles/VehicleRegistrationInput.vue"
import TrailerTypeModal from "@/components/vehicles/TrailerTypeModal.vue"

const form = defineModel<SemiTrailerFormData>({
    required: true,
})

const trailerTypes = defineModel<TrailerTypeOption[]>("trailerTypes", { default: () => [] })

defineProps<{ disabled?: boolean }>()

const selectedType = computed(() => trailerTypes.value.find(type => type.label === form.value.trailerType))
const typeOptions = computed(() => trailerTypes.value.map(type => ({ value: type.label, label: type.label })))
const showTypeModal = ref(false)
const editingType = ref<TrailerTypeOption | null>(null)

function openTypeModal(type: TrailerTypeOption | null) {
    editingType.value = type
    showTypeModal.value = true
}

function onTypeSaved(type: TrailerTypeOption) {
    trailerTypes.value = [...trailerTypes.value.filter(item => item.id !== type.id), type]
        .sort((a, b) => a.label.localeCompare(b.label))
    form.value.trailerType = type.label
    showTypeModal.value = false
}
</script>

<template>
    <div class="space-y-8">
        <section class="space-y-4">
            <div>
                <h3 class="text-sm font-semibold uppercase tracking-wide text-slate-500">
                    Identification
                </h3>
                <p class="mt-1 text-sm text-slate-500">
                    Informations générales de la semi-remorque.
                </p>
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700">
                    Immatriculation
                </label>

                <VehicleRegistrationInput v-model="form.registration" :disabled="disabled" />
            </div>
        </section>

        <section class="space-y-4 border-t border-slate-200 pt-6">
            <div>
                <h3 class="text-sm font-semibold uppercase tracking-wide text-slate-500">
                    Caractéristiques
                </h3>
                <p class="mt-1 text-sm text-slate-500">
                    Éléments techniques de la semi-remorque.
                </p>
            </div>
            <div>
                <div>
                    <label class="mb-1 block text-sm font-medium text-slate-700">
                        Type de semi-remorque
                    </label>

                    <div class="flex items-center gap-2">
                        <CreateSelect v-model="form.trailerType" :options="typeOptions" :disabled="disabled"
                            class="min-w-0 flex-1" label="Type de semi-remorque" placeholder="Sélectionner un type"
                            clear-label="Aucun type" create-label="Ajouter un type" @create="openTypeModal(null)" />
                        <button type="button" :disabled="disabled || !selectedType"
                            aria-label="Modifier le type de semi-remorque" title="Modifier le type de semi-remorque"
                            class="rounded-xl border border-slate-300 p-3 text-slate-600 hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50"
                            @click="selectedType && openTypeModal(selectedType)">
                            <Pencil :size="18" aria-hidden="true" />
                        </button>
                    </div>
                </div>
                <div v-if="selectedType" class="mt-4 space-y-3">
                    <div class="grid gap-4 sm:grid-cols-2">
                        <label class="block text-sm font-medium text-slate-700">
                            Chargement (minutes)
                            <input :value="selectedType.loadingDuration" type="number" readonly
                                class="mt-1 block w-full rounded-xl border border-slate-300 bg-slate-100 px-4 py-3" />
                        </label>
                        <label class="block text-sm font-medium text-slate-700">
                            Déchargement (minutes)
                            <input :value="selectedType.unloadingDuration" type="number" readonly
                                class="mt-1 block w-full rounded-xl border border-slate-300 bg-slate-100 px-4 py-3" />
                        </label>
                    </div>
                </div>
            </div>
        </section>

        <section class="space-y-4 border-t border-slate-200 pt-6">
            <div>
                <h3 class="text-sm font-semibold uppercase tracking-wide text-slate-500">
                    Achat et amortissement
                </h3>
                <p class="mt-1 text-sm text-slate-500">
                    Données utilisées pour calculer les coûts fixes.
                </p>
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700">
                    Coût d’achat
                </label>

                <input v-model.number="form.purchaseCost" type="number" min="0" step="0.01" placeholder="52000"
                    :disabled="disabled"
                    class="w-full rounded-xl border border-slate-300 px-4 py-3 outline-none transition focus:border-blue-500 disabled:cursor-not-allowed disabled:bg-slate-100" />

                <p class="mt-1 text-xs text-slate-500">
                    Euros
                </p>
            </div>

            <div class="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                    <label class="mb-1 block text-sm font-medium text-slate-700">
                        Début d’amortissement
                    </label>

                    <input v-model="form.depreciationStartDate" type="date" :disabled="disabled"
                        class="w-full rounded-xl border border-slate-300 px-4 py-3 outline-none transition focus:border-blue-500 disabled:cursor-not-allowed disabled:bg-slate-100" />
                </div>

                <div>
                    <label class="mb-1 block text-sm font-medium text-slate-700">
                        Fin d’amortissement
                    </label>

                    <input v-model="form.depreciationEndDate" type="date" :min="form.depreciationStartDate || undefined"
                        :disabled="disabled"
                        class="w-full rounded-xl border border-slate-300 px-4 py-3 outline-none transition focus:border-blue-500 disabled:cursor-not-allowed disabled:bg-slate-100" />
                </div>
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700">
                    Entretien
                </label>

                <input v-model.number="form.maintenanceCostPerKm" type="number" min="0" step="0.0001" placeholder="0.05"
                    :disabled="disabled"
                    class="w-full rounded-xl border border-slate-300 px-4 py-3 outline-none transition focus:border-blue-500 disabled:cursor-not-allowed disabled:bg-slate-100" />

                <p class="mt-1 text-xs text-slate-500">
                    Coût kilométrique d’entretien (€/km)
                </p>
            </div>
        </section>

        <TrailerTypeModal :show="showTypeModal" :types="trailerTypes" :trailer-type="editingType"
            @close="showTypeModal = false" @saved="onTypeSaved" />
    </div>
</template>