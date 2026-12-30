<template>
    <div class="grid min-h-[140px] min-w-0 border-b border-slate-200 bg-white" :style="gridStyle">
        <InfoCell :style="{ gridColumn: 1, gridRow: fullHeightRow }" :driver-name="driver.name"
            :vehicle-registrations="driver.vehicleRegistrations" :is-unassigned="driver.id === -1" />

        <CostCell :style="{ gridColumn: 2, gridRow: fullHeightRow }" :total-cost="driver.totalCost"
            :total-revenue="driver.totalRevenue" :is-unassigned="driver.id === -1"
            @select="emit('cost-detail-select', driver.id)" />

        <DayCell v-for="(day, index) in days" :key="day.key"
            :style="{ gridColumn: index + FIRST_DAY_COLUMN, gridRow: fullHeightRow }" />

        <div v-for="placement in absencePlacements" :key="placement.absence.id"
            class="relative z-10 min-w-0 px-2 py-1"
            :style="{
                gridColumn: `${placement.columnStart + FIRST_DAY_COLUMN} / ${placement.columnEnd + FIRST_DAY_COLUMN + 1}`,
                gridRow: placement.lane + FIRST_LANE_ROW,
            }">
            <button type="button"
                class="w-full rounded-lg border border-emerald-400 bg-emerald-100 p-3 text-left text-emerald-900 shadow-sm hover:bg-emerald-200 focus-visible:outline focus-visible:outline-2 focus-visible:outline-emerald-600"
                :aria-label="`Détails du congé : ${placement.absence.typeName}, ${absencePeriod(placement.absence)}`"
                @click="emit('absence-select', placement.absence)">
                <span class="block font-semibold">{{ placement.absence.typeName }}</span>
                <span class="mt-1 block text-xs">{{ absencePeriod(placement.absence) }} · {{ placement.absence.paid ? 'Rémunéré' : 'Non rémunéré' }}</span>
            </button>
        </div>

        <div v-for="placement in layout.placements" :key="placement.transport.routeId"
            class="relative z-10 min-w-0 px-2 py-1"
            :style="{
                gridColumn: `${placement.columnStart + FIRST_DAY_COLUMN} / ${placement.columnEnd + FIRST_DAY_COLUMN + 1}`,
                gridRow: placement.lane + FIRST_LANE_ROW + absenceLaneCount,
            }">
            <TransportCard :transport="placement.transport"
                :multi-day="placement.columnEnd > placement.columnStart || placement.continuesBefore || placement.continuesAfter"
                :continues-before="placement.continuesBefore" :continues-after="placement.continuesAfter"
                @select="emit('transport-select', $event)" />
        </div>
    </div>
</template>

<script setup lang="ts">
import { computed } from "vue";

import CostCell from "@/components/planning/CostCell.vue";
import InfoCell from "@/components/planning/DriverCell.vue";
import DayCell from "@/components/planning/DayCell.vue";
import TransportCard from "@/components/planning/TransportCard.vue";

import { buildAbsenceLayout, buildStaircaseLayout, createPlanningGridStyle } from "@/utils/planningUtils";
import { formatDate } from "@/utils/formatters";

import type { PlanningAbsence, PlanningDay, PlanningDriver } from "@/models/planning/planning";

const FIRST_DAY_COLUMN = 3;
// La 1re ligne de la grille est un espacement.
const FIRST_LANE_ROW = 2;

const emit = defineEmits<{
    "transport-select": [selection: { serviceId: number; routeId: number }];
    "cost-detail-select": [driverId: number];
    "absence-select": [absence: PlanningAbsence];
}>();

const props = defineProps<{
    driver: PlanningDriver;
    days: PlanningDay[];
}>();

const layout = computed(() => buildStaircaseLayout(
    Object.values(props.driver.days).flat(),
    props.days.map((day) => day.key),
));
const absencePlacements = computed(() => buildAbsenceLayout(
    props.driver.absences ?? [], props.days.map(day => day.key),
));
const absenceLaneCount = computed(() => Math.max(0, ...absencePlacements.value.map(placement => placement.lane + 1)));
function absencePeriod(absence: PlanningAbsence): string {
    const startPart = absence.startPart === "MORNING" ? "matin" : "après-midi";
    const endPart = absence.endPart === "MORNING" ? "matin" : "après-midi";
    if (absence.startDate === absence.endDate) {
        const part = absence.startPart === absence.endPart ? startPart : "journée";
        return `${formatDate(absence.startDate)}, ${part}`;
    }
    return `Du ${formatDate(absence.startDate)} ${startPart} au ${formatDate(absence.endDate)} ${endPart}`;
}

// Espacement haut + une ligne par niveau d'escalier + une ligne de remplissage pour la hauteur minimale
const laneCount = computed(() => absenceLaneCount.value + layout.value.laneCount);
const rowCount = computed(() => laneCount.value + 2);
const fullHeightRow = computed(() => `1 / span ${rowCount.value}`);

const gridStyle = computed(() => ({
    ...createPlanningGridStyle(props.days.length),
    gridTemplateRows: [
        "0.25rem",
        ...(laneCount.value > 0 ? [`repeat(${laneCount.value}, auto)`] : []),
        "minmax(0.25rem, 1fr)",
    ].join(" "),
}));

</script>