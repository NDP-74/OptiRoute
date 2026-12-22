<script setup lang="ts">
import { computed } from "vue";

import type { PlanningTransport } from "@/models/planning/planning";
import { AlertTriangle, ChevronLeft, ChevronRight, Container, Info, Truck } from 'lucide-vue-next'
import { formatParisShortDay, formatParisTime } from "@/utils/formatters";
import { formatVehicleRegistration } from "@/utils/vehicleUtils";

const currencyFormatter = new Intl.NumberFormat("fr-FR", {
    style: "currency",
    currency: "EUR",
});

const props = defineProps<{
    transport: PlanningTransport;
    multiDay?: boolean;
    continuesBefore?: boolean;
    continuesAfter?: boolean;
}>();

const emit = defineEmits<{
    select: [selection: { serviceId: number; routeId: number }];
}>();

const tripLabel = computed(() => {
    return props.transport.emptyTrip ? "Trajet à vide" : "Trajet en charge";
});

function formatMoment(value: string | null): string {
    const time = formatParisTime(value ?? '');
    return props.multiDay && value ? `${formatParisShortDay(value)} ${time}` : time;
}

const startTime = computed(() => formatMoment(props.transport.departureStart));

const endTime = computed(() => formatMoment(props.transport.arrivalStart));

const result = computed(() => props.transport.revenue - props.transport.totalCost);

const formattedResult = computed(() => currencyFormatter.format(result.value));
</script>

<template>
    <button type="button" :class="[
        'w-full cursor-pointer rounded-lg border p-2 text-left shadow-sm transition hover:shadow-md',
        transport.emptyTrip
            ? 'border-red-200 bg-red-50 transition-colors hover:border-red-300 hover:bg-red-100'
            : 'border-emerald-200 bg-emerald-50 transition-colors hover:border-emerald-300 hover:bg-emerald-100'
    ]" @click="emit('select', { serviceId: transport.id, routeId: transport.routeId })">
        <div class="flex items-center justify-between gap-2">
            <div class="min-w-0 truncate text-sm font-semibold text-slate-800"> {{ transport.name }} </div>

            <div class="flex shrink-0 items-center gap-1.5">
                <span v-if="transport.scheduleAdjusted" class="inline-flex text-blue-700"
                    title="Les horaires de ce trajet ont été modifiés pour s'adapter au planning."
                    aria-label="Les horaires de ce trajet ont été modifiés pour s'adapter au planning.">
                    <Info :size="16" />
                </span>
                <span v-if="transport.warnings?.length" class="inline-flex items-center gap-1 text-red-700"
                    :title="transport.warnings.join(' ')" :aria-label="transport.warnings.join(' ')">
                    <AlertTriangle :size="16" />
                </span>
                <span v-if="transport.routeCount > 1"
                    class="rounded-full border border-blue-200 bg-blue-50 px-2 py-0.5 text-[10px] font-semibold text-blue-700">
                    {{ transport.routeNumber }} / {{ transport.routeCount }}
                </span>
                <span :class="[
                    'inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold',
                    transport.emptyTrip
                        ? 'border-red-200 bg-red-100 text-red-700'
                        : 'border-emerald-200 bg-emerald-100 text-emerald-700'
                ]">
                    {{ tripLabel }}
                </span>
            </div>
        </div>

        <div class="mt-3 space-y-1 text-xs text-slate-600">
            <p class="flex items-center gap-1 truncate">
                <ChevronLeft v-if="continuesBefore" :size="12" class="shrink-0 text-slate-400"
                    aria-label="Commence avant la période affichée" />
                <span class="truncate">↑ {{ startTime }} — {{ transport.originName }}</span>
            </p>

            <p class="flex items-center gap-1 truncate" :class="transport.warnings?.length ? 'font-semibold text-red-700' : ''">
                <span class="truncate">↓ {{ endTime }} — {{ transport.destinationName }}</span>
                <ChevronRight v-if="continuesAfter" :size="12" class="shrink-0 text-slate-400"
                    aria-label="Se termine après la période affichée" />
            </p>
        </div>

        <div v-if="transport.tractorRegistration || transport.semiTrailerRegistration"
            class="mt-3 flex items-center gap-3 text-xs text-slate-600">
            <span v-if="transport.tractorRegistration" class="flex min-w-0 items-center gap-1.5">
                <Truck :size="14" class="shrink-0 text-slate-400" />
                <span class="truncate">{{ formatVehicleRegistration(transport.tractorRegistration) }}</span>
            </span>

            <span v-if="transport.semiTrailerRegistration" class="flex min-w-0 items-center gap-1.5">
                <Container :size="14" class="shrink-0 text-slate-400" />
                <span class="truncate">{{ formatVehicleRegistration(transport.semiTrailerRegistration) }}</span>
            </span>

        </div>


        <div class="mt-2 flex items-center justify-end border-t pt-2"
            :class="props.transport.emptyTrip ? 'border-red-200' : 'border-emerald-200'">
            <span class="text-xs font-semibold" :class="result >= 0 ? 'text-emerald-700' : 'text-red-600'">
                {{ formattedResult }}
            </span>
        </div>
    </button>
</template>