<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import AppModal from '@/components/ui/AppModal.vue'
import CreateSelect from '@/components/ui/CreateSelect.vue'
import CostParameterModal from '@/components/cost/CostParameterModal.vue'

import { getCostParameters } from '@/api/cost/costParameterApi'
import { getPointsOfInterest } from '@/api/pointOfInterestApi'
import { createEvent, updateEvent } from '@/api/eventApi'
import { getApiErrorMessage } from '@/api/utils'
import { useNotification } from '@/composables/useNotification'

import type { CostParameter, CostParameterLight } from '@/models/cost/CostParameter'
import type { EventResponse } from '@/models/Event'
import type { PointOfInterest } from '@/models/PointOfInterest'
import type { TransportDetail } from '@/models/transport/TransportDetail'
import { formatVehicleRegistration } from '@/utils/vehicleUtils'

const props = defineProps<{
    show: boolean
    transport: Pick<TransportDetail, 'id' | 'routeId' | 'tractorId' | 'semiTrailerId' | 'tractorRegistration' | 'semiTrailerRegistration'> | null
    event?: EventResponse | null
    draft?: boolean
}>()

const emit = defineEmits<{
    close: []
    saved: []
    'draft-saved': [event: Omit<EventResponse, 'id' | 'routeId' | 'eventDate'>]
}>()

const notification = useNotification()

const costParameters = ref<CostParameterLight[]>([])
const pointsOfInterest = ref<PointOfInterest[]>([])

const costParameterId = ref<number | null>(null)
const pointOfInterestId = ref<number | null>(null)
const durationMinutes = ref<number | ''>(0)
const target = ref<'tractor' | 'semiTrailer'>('tractor')

const loading = ref(false)
const saving = ref(false)
const showCreateCostParameter = ref(false)

const hasTractor = computed(() => props.transport?.tractorId != null)
const hasSemiTrailer = computed(() => props.transport?.semiTrailerId != null)
const costParameterOptions = computed(() =>
    costParameters.value.map(parameter => ({ value: parameter.id, label: parameter.label }))
)

const canSubmit = computed(() =>
    costParameterId.value !== null
    && ((target.value === 'tractor' && hasTractor.value) || (target.value === 'semiTrailer' && hasSemiTrailer.value))
)

watch(() => [props.show, props.event] as const, async ([visible, event]) => {
    if (!visible) {
        showCreateCostParameter.value = false
        return
    }

    costParameterId.value = event?.costParameterId ?? null
    pointOfInterestId.value = event?.pointOfInterestId ?? null
    durationMinutes.value = event?.durationMinutes ?? 0
    target.value = event?.tractorId != null
        ? 'tractor'
        : event?.semiTrailerId != null || (!hasTractor.value && hasSemiTrailer.value)
            ? 'semiTrailer'
            : 'tractor'

    loading.value = true

    try {
        const [parameters, points] = await Promise.all([getCostParameters(), getPointsOfInterest()])

        costParameters.value = parameters.filter(parameter =>
            parameter.assignmentType === 'MANUAL' && (parameter.active || parameter.id === event?.costParameterId)
        )
        pointsOfInterest.value = points
    } catch (error) {
        notification.error('Chargement impossible', getApiErrorMessage(error, 'Les données nécessaires n’ont pas pu être chargées.'))
    } finally {
        loading.value = false
    }
}, { immediate: true })

const onCostParameterCreated = (parameter: CostParameter) => {
    showCreateCostParameter.value = false
    if (parameter.assignmentType !== 'MANUAL' || !parameter.active) {
        notification.warning(
            'Coût non sélectionné',
            'Seuls les coûts actifs rattachés à un événement peuvent être sélectionnés.'
        )
        return
    }
    costParameters.value.push(parameter)
    costParameterId.value = parameter.id
}

const submit = async () => {
    if (!props.transport || !canSubmit.value || costParameterId.value === null) return

    try {
        saving.value = true

        const request = {
            serviceId: props.transport.id,
            routeId: props.transport.routeId,
            costParameterId: costParameterId.value,
            pointOfInterestId: pointOfInterestId.value,
            tractorId: target.value === 'tractor' ? props.transport.tractorId : null,
            semiTrailerId: target.value === 'semiTrailer' ? props.transport.semiTrailerId : null,
            durationMinutes: durationMinutes.value === '' ? 0 : durationMinutes.value
        }

        if (props.draft) {
            const parameter = costParameters.value.find(item => item.id === costParameterId.value)
            const point = pointsOfInterest.value.find(item => item.id === pointOfInterestId.value)
            if (!parameter || (pointOfInterestId.value != null && !point)) {
                throw new Error('Le paramètre de coût ou le point d’intérêt sélectionné est introuvable.')
            }
            emit('draft-saved', {
                ...request,
                costParameterLabel: parameter.label,
                pointOfInterestLabel: point?.label ?? null,
                pointOfInterestLatitude: point?.latitude ?? null,
                pointOfInterestLongitude: point?.longitude ?? null,
            })
        } else if (props.event) {
            await updateEvent(props.event.id, request)
            notification.success('Événement modifié', 'L’événement a bien été modifié.')
        } else {
            await createEvent(request)
            notification.success('Événement créé', 'L’événement a bien été assigné.')
        }

        if (!props.draft) emit('saved')
        emit('close')
    } catch (error) {
        notification.error(
            props.event ? 'Modification impossible' : 'Création impossible',
            getApiErrorMessage(error, props.event ? 'L’événement n’a pas pu être modifié.' : 'L’événement n’a pas pu être créé.')
        )
    } finally {
        saving.value = false
    }
}

const selectClass = 'w-full rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-sm shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/20 disabled:bg-slate-100'
</script>

<template>
    <AppModal :show="show" panel-class="max-w-lg" @close="!saving && emit('close')">
        <h2 class="mb-4 text-xl font-semibold text-slate-900">
            {{ event ? 'Modifier l’événement' : 'Assigner un événement' }}
        </h2>

        <form class="space-y-4" @submit.prevent="submit">
            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700">Paramètre de coût</label>
                <CreateSelect v-model="costParameterId" :options="costParameterOptions" :disabled="loading || saving"
                    label="Paramètre de coût" placeholder="Sélectionner un paramètre" create-label="Nouveau coût"
                    @create="showCreateCostParameter = true" />
                <p v-if="!loading && costParameters.length === 0" class="mt-1 text-xs text-slate-500">
                    Aucun paramètre d’assignation manuelle disponible.
                </p>
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700">Point d’intérêt</label>
                <select v-model="pointOfInterestId" :disabled="loading || saving" :class="selectClass">
                    <option :value="null">Aucun</option>
                    <option v-for="point in pointsOfInterest" :key="point.id" :value="point.id">
                        {{ point.label }}
                    </option>
                </select>
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700">Durée de l’événement (min)</label>
                <input v-model.number="durationMinutes" type="number" min="0" step="1" required
                    :disabled="loading || saving" :class="selectClass" />
            </div>

            <fieldset>
                <legend class="mb-1 text-sm font-medium text-slate-700">Véhicule concerné</legend>

                <div class="space-y-2">
                    <label class="flex items-center gap-3 rounded-xl border border-slate-200 p-3 text-sm"
                        :class="hasTractor ? 'cursor-pointer' : 'cursor-not-allowed opacity-50'">
                        <input v-model="target" type="radio" value="tractor" :disabled="!hasTractor || saving" />
                        <span>
                            <span class="font-medium">Tracteur</span>
                            <span class="block text-xs text-slate-500">
                                {{ transport?.tractorRegistration ? formatVehicleRegistration(transport.tractorRegistration) : 'Aucun tracteur' }}
                            </span>
                        </span>
                    </label>

                    <label class="flex items-center gap-3 rounded-xl border border-slate-200 p-3 text-sm"
                        :class="hasSemiTrailer ? 'cursor-pointer' : 'cursor-not-allowed opacity-50'">
                        <input v-model="target" type="radio" value="semiTrailer"
                            :disabled="!hasSemiTrailer || saving" />
                        <span>
                            <span class="font-medium">Semi-remorque</span>
                            <span class="block text-xs text-slate-500">
                                {{ transport?.semiTrailerRegistration ? formatVehicleRegistration(transport.semiTrailerRegistration) : 'Aucune semi-remorque' }}
                            </span>
                        </span>
                    </label>
                </div>
            </fieldset>

            <div class="flex justify-end gap-3 pt-2">
                <button type="button" :disabled="saving"
                    class="rounded-xl border border-slate-300 px-4 py-2 text-slate-700 transition hover:bg-slate-50 disabled:opacity-50"
                    @click="emit('close')">
                    Annuler
                </button>

                <button type="submit" :disabled="!canSubmit || saving"
                    class="rounded-xl bg-blue-600 px-4 py-2 text-white transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50">
                    {{ saving ? 'Enregistrement...' : event ? 'Enregistrer' : 'Créer' }}
                </button>
            </div>
        </form>
    </AppModal>
    <CostParameterModal :show="showCreateCostParameter" initial-assignment-type="MANUAL"
        @close="showCreateCostParameter = false" @created="onCostParameterCreated" />
</template>
