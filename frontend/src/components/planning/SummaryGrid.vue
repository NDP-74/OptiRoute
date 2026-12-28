<template>
    <div class="min-h-0 flex-1 overflow-auto bg-white">
        <div v-if="loading" class="flex min-h-[240px] items-center justify-center text-sm text-slate-500">
            Chargement de la synthèse...
        </div>
        <div v-else-if="error || !summary" class="flex min-h-[240px] flex-col items-center justify-center gap-4 text-center">
            <p class="font-medium text-slate-800">{{ error || "Le détail journalier des coûts est indisponible." }}</p>
            <button type="button" class="rounded-lg border border-slate-300 px-4 py-2 text-sm hover:bg-slate-50"
                @click="emit('retry')">Réessayer</button>
        </div>
        <div v-else-if="rows.length === 0" class="flex min-h-[240px] items-center justify-center text-slate-500">
            Aucun chauffeur ou véhicule non utilisé pour cette vue.
        </div>
        <table v-else class="w-full min-w-max border-collapse text-sm">
            <thead class="bg-slate-100 text-left text-slate-700">
                <tr>
                    <th scope="col" class="border-b border-r border-slate-200 px-4 py-3">Chauffeur</th>
                    <th v-for="day in days" :key="day.key" scope="col"
                        class="min-w-[180px] border-b border-r border-slate-200 px-4 py-3">{{ day.label }}</th>
                    <th scope="col" class="min-w-[180px] border-b border-slate-200 px-4 py-3">Total période</th>
                </tr>
            </thead>
            <tbody>
                <tr v-for="row in rows" :key="row.id" class="align-top">
                    <th scope="row" class="border-b border-r border-slate-200 px-4 py-4 text-left font-semibold text-slate-800">
                        {{ row.name }}
                    </th>
                    <td v-for="(amount, index) in row.days" :key="days[index]?.key"
                        class="border-b border-r border-slate-200">
                        <button v-if="days[index]" type="button" class="h-full w-full px-4 py-4 text-left hover:bg-blue-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-blue-600"
                            :aria-label="`Détails : ${row.name}, ${days[index].label}`"
                            @click="selection = { driverId: row.id, dayKey: days[index].key }">
                            <SummaryAmounts :amount="amount" />
                        </button>
                    </td>
                    <td class="border-b border-slate-200 bg-slate-50">
                        <button type="button" class="h-full w-full px-4 py-4 text-left hover:bg-blue-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-blue-600"
                            :aria-label="`Détails : ${row.name}, total période`" @click="selection = { driverId: row.id, dayKey: null }">
                            <SummaryAmounts :amount="row.total" />
                        </button>
                    </td>
                </tr>
            </tbody>
            <tfoot class="bg-slate-100 font-semibold">
                <tr class="align-top">
                    <th scope="row" class="border-r border-slate-200 px-4 py-4 text-left">Total général</th>
                    <td v-for="(amount, index) in dayTotals" :key="days[index]?.key" class="border-r border-slate-200">
                        <button v-if="days[index]" type="button" class="h-full w-full px-4 py-4 text-left hover:bg-blue-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-blue-600"
                            :aria-label="`Détails : total général, ${days[index].label}`"
                            @click="selection = { driverId: null, dayKey: days[index].key }">
                            <SummaryAmounts :amount="amount" />
                        </button>
                    </td>
                    <td>
                        <button type="button" class="h-full w-full px-4 py-4 text-left hover:bg-blue-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-blue-600"
                            aria-label="Détails : total général, total période" @click="selection = { driverId: null, dayKey: null }">
                            <SummaryAmounts :amount="grandTotal" />
                        </button>
                    </td>
                </tr>
            </tfoot>
        </table>
        <SummaryDetailDrawer :detail="selectedDetail" @close="selection = null" />
    </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import SummaryAmounts from "@/components/planning/SummaryAmounts.vue";
import SummaryDetailDrawer from "@/components/planning/SummaryDetailDrawer.vue";
import { buildPlanningSummary, buildSummaryDetail } from "@/utils/planningSummary";
import type { SummarySelection } from "@/utils/planningSummary";
import type { PlanningDay, PlanningDriver, PlanningDriverSummary, PlanningUnassignedVehicles } from "@/models/planning/planning";

const props = defineProps<{
    drivers: PlanningDriver[];
    days: PlanningDay[];
    driverSummaries: PlanningDriverSummary[];
    unassignedVehicles: PlanningUnassignedVehicles;
    loading: boolean;
    error: string | null;
}>();
const emit = defineEmits<{ retry: [] }>();

const summary = computed(() => buildPlanningSummary(props.drivers, props.days, props.driverSummaries, props.unassignedVehicles));
const rows = computed(() => summary.value?.rows ?? []);
const dayTotals = computed(() => summary.value?.dayTotals ?? []);
const grandTotal = computed(() => summary.value?.grandTotal ?? { cost: 0, revenue: 0 });
const selection = ref<SummarySelection | null>(null);
const selectedDetail = computed(() => selection.value && !props.loading && !props.error
    ? buildSummaryDetail(selection.value, props.drivers, props.days, props.driverSummaries, props.unassignedVehicles)
    : null);
watch(() => props.loading, loading => { if (loading) selection.value = null; });
watch(() => props.days.map(day => day.key).join(","), () => { selection.value = null; });
watch(() => props.drivers.map(driver => driver.id).join(","), () => { selection.value = null; });
</script>
