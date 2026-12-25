import assert from "node:assert/strict";
import { after, test } from "node:test";
import { createSSRApp, h } from "vue";
import { renderToString } from "@vue/server-renderer";
import { createServer } from "vite";

const server = await createServer({
    server: { middlewareMode: true },
    appType: "custom",
    optimizeDeps: { noDiscovery: true, include: [] },
});
after(() => server.close());

const { default: SummaryGrid } = await server.ssrLoadModule("/src/components/planning/SummaryGrid.vue");
const { formatCurrency } = await server.ssrLoadModule("/src/utils/formatters.ts");

const days = [
    { key: "2026-10-29", label: "Jeu 29/10", date: new Date(2026, 9, 29) },
    { key: "2026-10-30", label: "Ven 30/10", date: new Date(2026, 9, 30) },
];
const driver = (id, name, days) => ({
    id, name, days, vehicleRegistrations: [], totalCost: 0, totalRevenue: 0,
    driverCost: 0, structureCost: 0, vehicleCost: 0,
});
const props = {
    days, loading: false, error: null,
    drivers: [
        driver(1, "Alice", { "2026-10-29": [{ totalCost: 100.1, revenue: 300 }] }),
        driver(2, "Bob", {}),
        driver(-1, "Véhicules non utilisés", {}),
    ],
    driverSummaries: [
        { id: 1, salaryByDay: { "2026-10-29": 0, "2026-10-30": 80.5 } },
        { id: 2, salaryByDay: { "2026-10-29": 50, "2026-10-30": 20 } },
    ],
    unassignedVehicles: {
        registrations: ["A"], depreciationCost: 1.15, vehicles: [],
        depreciationByDay: { "2026-10-29": 0.57, "2026-10-30": 0.58 },
    },
};

const render = (values) => renderToString(createSSRApp({ render: () => h(SummaryGrid, values) }));
const cells = (row) => [...row.matchAll(/<td[^>]*>([\s\S]*?)<\/td>/g)].map(match => match[1]);
const assertAmounts = (cell, ...values) => {
    for (const value of values) assert.ok(cell.includes(formatCurrency(value)), `Missing ${value} in ${cell}`);
};

test("sums daily amounts and period totals including salaries and unused vehicles", async () => {
    const html = await render(props);
    const rows = [...html.matchAll(/<tr[^>]*>([\s\S]*?)<\/tr>/g)].map(match => match[1]);
    assert.equal(rows.length, 5);
    const alice = cells(rows[1]);
    assertAmounts(alice[0], 100.1, 300, 199.9);
    assertAmounts(alice[1], 80.5, 0, -80.5);
    assertAmounts(alice[2], 180.6, 300, 119.4);
    const totals = cells(rows[4]);
    assertAmounts(totals[0], 150.67, 300, 149.33);
    assertAmounts(totals[1], 101.08, 0, -101.08);
    assertAmounts(totals[2], 251.75, 300, 48.25);
});

test("shows an error rather than incomplete totals when daily costs are missing", async () => {
    const html = await render({ ...props, driverSummaries: [] });
    assert.ok(html.includes("Le détail journalier des coûts est indisponible."));
    assert.ok(!html.includes("<table"));
});
