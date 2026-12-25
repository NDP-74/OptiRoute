<template>
    <div class="grid min-w-0 border-t-2 border-slate-300 bg-slate-50" :style="gridStyle">
        <div class="sticky left-0 z-20 flex min-h-[56px] items-center border-r border-slate-300 bg-slate-50 p-4">
            <p class="text-sm font-semibold text-slate-800">
                Total
            </p>
        </div>

        <div
            class="sticky left-[240px] z-20 flex min-h-[56px] items-center justify-center border-r border-slate-300 bg-slate-50 px-3 py-4">
            <p class="text-sm font-semibold" :class="totalResult >= 0 ? 'text-emerald-700' : 'text-red-600'">
                {{ formattedTotalResult }}
            </p>
        </div>
        <div v-for="(day, index) in days" :key="day.key"
            class="flex min-h-[56px] items-center justify-center border-r border-slate-300 px-3 py-4">
            <p v-if="dailyResults && dailyResults[index] !== undefined" class="text-sm font-semibold"
                :class="dailyResults[index] >= 0 ? 'text-emerald-700' : 'text-red-600'">
                {{ currencyFormatter.format(dailyResults[index]) }}
            </p>
            <button v-else type="button" class="text-sm text-red-600 underline" @click="emit('retry')">
                Résultat indisponible — Réessayer
            </button>
        </div>
    </div>
</template>

<script setup lang="ts">
import { computed } from "vue";

import { createPlanningGridStyle } from "@/utils/planningUtils";
import type { PlanningDay } from "@/models/planning/planning";

const props = defineProps<{
    totalResult: number;
    days: PlanningDay[];
    dailyResults: number[] | null;
}>();

const emit = defineEmits<{ retry: [] }>();
const gridStyle = computed(() => createPlanningGridStyle(props.days.length));

const currencyFormatter = new Intl.NumberFormat("fr-FR", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
});

const formattedTotalResult = computed<string>(() => {
    return currencyFormatter.format(props.totalResult);
});
</script>
