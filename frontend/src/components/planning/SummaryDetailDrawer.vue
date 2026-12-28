<template>
    <AppDetailDrawer :open="detail !== null" title="Détail du résultat" @close="emit('close')">
        <template #header>
            <div v-if="detail" class="min-w-0">
                <p class="text-xs font-medium uppercase tracking-wide text-blue-600">Synthèse financière</p>
                <h2 class="mt-1 truncate text-lg font-semibold text-slate-900">{{ detail.title }}</h2>
                <p class="mt-1 text-sm text-slate-500">{{ detail.period }}</p>
            </div>
        </template>
        <div v-if="detail" class="space-y-6 p-6">
            <DetailSection title="Résultat">
                <DetailRow label="Chiffre d'affaires" :value="money(detail.amounts.revenue)" />
                <DetailRow label="Coûts totaux" :value="money(detail.amounts.cost)" />
                <DetailRow label="Résultat" :value="money(detail.amounts.revenue - detail.amounts.cost)" />
            </DetailSection>
            <DetailSection title="Répartition des coûts">
                <DetailRow label="Chauffeur" :value="money(detail.driverCost)" />
                <DetailRow label="Dont salaire sans trajet" :value="money(detail.salaryWithoutTransport)" />
                <DetailRow label="Véhicule" :value="money(detail.vehicleCost)" />
                <DetailRow v-if="detail.unusedVehicleCost !== 0" label="Dont véhicules non utilisés"
                    :value="money(detail.unusedVehicleCost)" />
                <DetailRow label="Structure" :value="money(detail.structureCost)" />
            </DetailSection>
            <details open class="rounded-xl border border-slate-200 bg-white">
                <summary class="cursor-pointer px-5 py-4 text-sm font-semibold text-slate-700">
                    Trajets ({{ detail.transports.length }})
                </summary>
                <div v-if="detail.transports.length" tabindex="0" aria-label="Liste des trajets"
                    class="max-h-80 overflow-y-auto divide-y divide-slate-100 border-t border-slate-100 px-5">
                    <div v-for="transport in detail.transports" :key="transport.routeId" class="flex items-start justify-between gap-4 py-3">
                        <div class="min-w-0">
                            <p class="text-sm font-medium text-slate-800">{{ transport.name }}</p>
                            <p class="text-xs text-slate-500">{{ transport.driverName }} · {{ formatDateTime(transport.departureStart) }}</p>
                        </div>
                        <span class="shrink-0 text-sm font-semibold"
                            :class="transport.revenue - transport.totalCost >= 0 ? 'text-emerald-700' : 'text-red-600'">
                            {{ formatCurrency(transport.revenue - transport.totalCost) }}
                        </span>
                    </div>
                </div>
                <p v-else class="border-t border-slate-100 px-5 py-3 text-sm text-slate-500">Aucun trajet pour cette sélection.</p>
            </details>
        </div>
    </AppDetailDrawer>
</template>

<script setup lang="ts">
import AppDetailDrawer from "@/components/ui/AppDetailDrawer.vue";
import DetailRow from "@/components/ui/DetailRow.vue";
import DetailSection from "@/components/ui/DetailSection.vue";
import { formatCurrency, formatDateTime } from "@/utils/formatters";
import type { SummaryDetail } from "@/utils/planningSummary";

defineProps<{ detail: SummaryDetail | null }>();
const emit = defineEmits<{ close: [] }>();
const money = (cents: number) => formatCurrency(cents / 100);
</script>
