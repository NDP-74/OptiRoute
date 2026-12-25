<template>
    <div class="min-h-0 flex-1 overflow-auto bg-white">
        <div v-if="loading" class="flex min-h-[240px] items-center justify-center text-sm text-slate-500">
            Chargement de la synthèse...
        </div>
        <div v-else-if="error || missingDailyCosts" class="flex min-h-[240px] flex-col items-center justify-center gap-4 text-center">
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
                        class="border-b border-r border-slate-200 px-4 py-3">
                        <SummaryAmounts :amount="amount" />
                    </td>
                    <td class="border-b border-slate-200 bg-slate-50 px-4 py-3">
                        <SummaryAmounts :amount="row.total" />
                    </td>
                </tr>
            </tbody>
            <tfoot class="bg-slate-100 font-semibold">
                <tr class="align-top">
                    <th scope="row" class="border-r border-slate-200 px-4 py-4 text-left">Total général</th>
                    <td v-for="(amount, index) in dayTotals" :key="days[index]?.key"
                        class="border-r border-slate-200 px-4 py-3"><SummaryAmounts :amount="amount" /></td>
                    <td class="px-4 py-3"><SummaryAmounts :amount="grandTotal" /></td>
                </tr>
            </tfoot>
        </table>
    </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import SummaryAmounts from "@/components/planning/SummaryAmounts.vue";
import type { PlanningDay, PlanningDriver, PlanningDriverSummary, PlanningUnassignedVehicles } from "@/models/planning/planning";

interface Amounts { cost: number; revenue: number }
const props = defineProps<{
    drivers: PlanningDriver[];
    days: PlanningDay[];
    driverSummaries: PlanningDriverSummary[];
    unassignedVehicles: PlanningUnassignedVehicles;
    loading: boolean;
    error: string | null;
}>();
const emit = defineEmits<{ retry: [] }>();

const cents = (amount: number): number => Math.round(amount * 100);
const add = (a: Amounts, b: Amounts): Amounts => ({ cost: a.cost + b.cost, revenue: a.revenue + b.revenue });
const zero = (): Amounts => ({ cost: 0, revenue: 0 });

const missingDailyCosts = computed(() => {
    const summaries = new Map(props.driverSummaries.map(driver => [driver.id, driver]));
    return props.drivers.some(driver => props.days.some(day => {
        const amounts = driver.id === -1
            ? props.unassignedVehicles.depreciationByDay
            : summaries.get(driver.id)?.salaryByDay;
        const amount = amounts?.[day.key];
        return typeof amount !== "number" || !Number.isFinite(amount);
    }));
});

const rows = computed(() => {
    const summaries = new Map(props.driverSummaries.map(driver => [driver.id, driver]));
    return props.drivers.map(driver => {
        const amounts = props.days.map(day => {
            const fixedCost = driver.id === -1
                ? props.unassignedVehicles.depreciationByDay[day.key]
                : summaries.get(driver.id)?.salaryByDay[day.key];
            const transports = driver.days[day.key] ?? [];
            return transports.reduce((total, transport) => add(total, {
                cost: cents(transport.totalCost),
                revenue: cents(transport.revenue),
            }), { cost: cents(fixedCost ?? 0), revenue: 0 });
        });
        return { id: driver.id, name: driver.name, days: amounts, total: amounts.reduce(add, zero()) };
    });
});
const dayTotals = computed(() => props.days.map((_, index) =>
    rows.value.reduce((total, row) => add(total, row.days[index] ?? zero()), zero())));
const grandTotal = computed(() => dayTotals.value.reduce(add, zero()));
</script>
