<script setup lang="ts">
import { ref, watch } from "vue"

import { createTrailerType, updateTrailerType } from "@/api/vehicle/semiTrailerApi"
import type { TrailerTypeOption } from "@/api/vehicle/semiTrailerApi"
import { getApiErrorMessage } from "@/api/utils"
import AppModal from "@/components/ui/AppModal.vue"

const props = defineProps<{ show: boolean; types: TrailerTypeOption[]; trailerType?: TrailerTypeOption | null }>()
const emit = defineEmits<{ close: []; saved: [type: TrailerTypeOption] }>()

const label = ref("")
const loadingDuration = ref<number | "">(30)
const unloadingDuration = ref<number | "">(30)
const loading = ref(false)
const error = ref("")

watch(() => props.show, show => {
    if (show) {
        label.value = props.trailerType?.label ?? ""
        loadingDuration.value = props.trailerType?.loadingDuration ?? 30
        unloadingDuration.value = props.trailerType?.unloadingDuration ?? 30
        error.value = ""
    }
})

const close = () => {
    if (!loading.value) emit("close")
}

const submit = async () => {
    if (loading.value) return

    const trimmedLabel = label.value.trim()
    if (!trimmedLabel) {
        error.value = "Le nom du type est obligatoire."
        return
    }
    if (props.types.some(type => type.id !== props.trailerType?.id
        && type.label.toLowerCase() === trimmedLabel.toLowerCase())) {
        error.value = "Ce type existe déjà."
        return
    }
    if (typeof loadingDuration.value !== "number" || typeof unloadingDuration.value !== "number"
        || !Number.isInteger(loadingDuration.value) || !Number.isInteger(unloadingDuration.value)
        || loadingDuration.value < 0 || unloadingDuration.value < 0
        || loadingDuration.value > 2147483647 || unloadingDuration.value > 2147483647) {
        error.value = "Les durées doivent être des nombres entiers positifs ou nuls."
        return
    }

    loading.value = true
    error.value = ""
    try {
        const payload = {
            label: trimmedLabel,
            loadingDuration: loadingDuration.value,
            unloadingDuration: unloadingDuration.value,
        }
        const type = props.trailerType
            ? await updateTrailerType(props.trailerType.id, payload)
            : await createTrailerType(payload)
        emit("saved", type)
    } catch (err: unknown) {
        error.value = getApiErrorMessage(err, props.trailerType
            ? "Le type de semi-remorque n’a pas pu être modifié."
            : "Le type de semi-remorque n’a pas pu être créé.")
    } finally {
        loading.value = false
    }
}
</script>

<template>
    <AppModal :show="show" panel-class="max-w-lg" @close="close">
        <form @submit.prevent="submit">
            <h2 class="mb-4 text-2xl font-bold text-slate-900">
                {{ trailerType ? "Modifier le type de semi-remorque" : "Ajouter un type de semi-remorque" }}
            </h2>
            <p class="mb-5 text-sm text-slate-500">
                Les temps de chargement et de déchargement sont utilisés pour le calcul du planning.
                <template v-if="trailerType">Les modifications s’appliquent à toutes les semi-remorques de ce type.</template>
            </p>
            <div class="space-y-4">
                <label class="block text-sm font-medium text-slate-700">
                    Nom du type
                    <input v-model="label" type="text" required maxlength="100" :disabled="loading"
                        class="mt-1 block w-full rounded-xl border border-slate-300 px-4 py-3 outline-none focus:border-blue-500 disabled:bg-slate-100" />
                </label>
                <div class="grid gap-4 sm:grid-cols-2">
                    <label class="block text-sm font-medium text-slate-700">
                        Chargement (minutes)
                        <input v-model.number="loadingDuration" type="number" required min="0" max="2147483647" step="1"
                            :disabled="loading"
                            class="mt-1 block w-full rounded-xl border border-slate-300 px-4 py-3 outline-none focus:border-blue-500 disabled:bg-slate-100" />
                    </label>
                    <label class="block text-sm font-medium text-slate-700">
                        Déchargement (minutes)
                        <input v-model.number="unloadingDuration" type="number" required min="0" max="2147483647"
                            step="1" :disabled="loading"
                            class="mt-1 block w-full rounded-xl border border-slate-300 px-4 py-3 outline-none focus:border-blue-500 disabled:bg-slate-100" />
                    </label>
                </div>
                <p v-if="error" role="alert" class="text-sm text-red-600">{{ error }}</p>
            </div>
            <div class="mt-6 flex justify-end gap-3">
                <button type="button" :disabled="loading"
                    class="rounded-xl border border-slate-300 px-4 py-2 text-slate-700 hover:bg-slate-50 disabled:opacity-50"
                    @click="close">Annuler</button>
                <button type="submit" :disabled="loading"
                    class="rounded-xl bg-blue-600 px-4 py-2 text-white hover:bg-blue-700 disabled:opacity-50">
                    {{ loading ? "Enregistrement…" : "Enregistrer" }}
                </button>
            </div>
        </form>
    </AppModal>
</template>
