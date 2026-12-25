<template>
    <dl class="space-y-1">
        <div class="flex justify-between gap-4"><dt class="text-slate-500">Coûts</dt><dd>{{ formatCurrency(amount.cost / 100) }}</dd></div>
        <div class="flex justify-between gap-4"><dt class="text-slate-500">CA</dt><dd>{{ formatCurrency(amount.revenue / 100) }}</dd></div>
        <div class="flex justify-between gap-4 font-semibold" :class="result >= 0 ? 'text-emerald-700' : 'text-red-600'">
            <dt>Résultat</dt><dd>{{ formatCurrency(result / 100) }}</dd>
        </div>
    </dl>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { formatCurrency } from "@/utils/formatters";

const props = defineProps<{ amount: { cost: number; revenue: number } }>();
const result = computed(() => props.amount.revenue - props.amount.cost);
</script>
