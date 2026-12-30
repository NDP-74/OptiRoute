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
const { default: PlanningGrid } = await server.ssrLoadModule("/src/components/planning/PlanningGrid.vue");
const { default: SummaryDetailDrawer } = await server.ssrLoadModule("/src/components/planning/SummaryDetailDrawer.vue");
const { default: AbsenceDetailDrawer } = await server.ssrLoadModule("/src/components/planning/AbsenceDetailDrawer.vue");
const { buildAbsenceLayout } = await server.ssrLoadModule("/src/utils/planningUtils.ts");
const { buildSummaryDetail } = await server.ssrLoadModule("/src/utils/planningSummary.ts");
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
        { ...driver(1, "Alice", { "2026-10-29": [{
            id: 1, routeId: 1, routeCount: 1, name: "Transport",
            departureStart: "2026-10-29T08:00:00+01:00", arrivalStart: "2026-10-30T09:00:00+01:00",
            totalCost: 100.1, driverCost: 40.1, vehicleCost: 40, structureCost: 20,
            driverName: "Alice", revenue: 300,
        }] }), totalCost: 180.6, totalRevenue: 300 },
        { ...driver(2, "Bob", {}), totalCost: 70 },
        { ...driver(-1, "Véhicules non utilisés", {}), totalCost: 1.15 },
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

test("shows only the result in selectable daily and period cells", async () => {
    const html = await render(props);
    const rows = [...html.matchAll(/<tr[^>]*>([\s\S]*?)<\/tr>/g)].map(match => match[1]);
    assert.equal(rows.length, 5);
    const alice = cells(rows[1]);
    assertAmounts(alice[0], 199.9);
    assertAmounts(alice[1], -80.5);
    assertAmounts(alice[2], 119.4);
    assert.ok(!alice[0].includes(formatCurrency(100.1)));
    assert.ok(!alice[0].includes(formatCurrency(300)));
    assert.ok(alice[0].includes("Détails : Alice, Jeu 29/10"));
    assert.ok(alice[2].includes("Détails : Alice, total période"));
    const totals = cells(rows[4]);
    assertAmounts(totals[0], 149.33);
    assertAmounts(totals[1], -101.08);
    assertAmounts(totals[2], 48.25);
    assert.ok(totals[0].includes("Détails : total général, Jeu 29/10"));
    assert.ok(totals[2].includes("Détails : total général, total période"));
});

const detail = selection => buildSummaryDetail(
    selection, props.drivers, props.days, props.driverSummaries, props.unassignedVehicles,
);

test("details reconcile for a driver, a day, the period and filtered views", () => {
    const aliceDay = detail({ driverId: 1, dayKey: "2026-10-29" });
    assert.equal(aliceDay.title, "Alice");
    assert.deepEqual(aliceDay.amounts, { cost: 10010, revenue: 30000 });
    assert.equal(aliceDay.driverCost, 4010);
    assert.equal(aliceDay.vehicleCost, 4000);
    assert.equal(aliceDay.structureCost, 2000);
    assert.equal(aliceDay.transports.length, 1);
    const noRoute = detail({ driverId: 1, dayKey: "2026-10-30" });
    assert.equal(noRoute.salaryWithoutTransport, 8050);
    assert.equal(noRoute.driverCost, 8050);
    assert.equal(noRoute.transports.length, 0);
    const unused = detail({ driverId: -1, dayKey: "2026-10-30" });
    assert.deepEqual(unused.amounts, { cost: 58, revenue: 0 });
    assert.equal(unused.vehicleCost, 58);
    assert.equal(unused.unusedVehicleCost, 58);
    const day = detail({ driverId: null, dayKey: "2026-10-29" });
    assert.deepEqual(day.amounts, { cost: 15067, revenue: 30000 });
    assert.equal(day.driverCost + day.vehicleCost + day.structureCost, day.amounts.cost);
    const period = detail({ driverId: null, dayKey: null });
    assert.deepEqual(period.amounts, { cost: 25175, revenue: 30000 });
    assert.equal(period.salaryWithoutTransport, 15050);
    assert.equal(period.unusedVehicleCost, 115);
    assert.equal(period.driverCost + period.vehicleCost + period.structureCost, period.amounts.cost);
    assert.deepEqual(detail({ driverId: 1, dayKey: null }).amounts, { cost: 18060, revenue: 30000 });
    const filtered = buildSummaryDetail({ driverId: null, dayKey: null },
        [props.drivers[0]], props.days, props.driverSummaries, props.unassignedVehicles);
    assert.deepEqual(filtered.amounts, { cost: 18060, revenue: 30000 });
    assert.equal(detail({ driverId: 999, dayKey: null }), null);
    assert.equal(detail({ driverId: 1, dayKey: "2026-10-28" }), null);
});

test("drawer displays the selected financial detail and collapsible journeys", async () => {
    const context = {};
    await renderToString(createSSRApp({
        render: () => h(SummaryDetailDrawer, { detail: detail({ driverId: null, dayKey: null }) }),
    }), context);
    const html = context.teleports.body;
    assert.ok(html.includes("Total général"));
    assertAmounts(html, 251.75, 300, 48.25, 150.5, 1.15);
    assert.ok(html.includes("Dont salaire sans trajet"));
    assert.ok(html.includes("Dont véhicules non utilisés"));
    assert.match(html, /<details\b[^>]*\bopen(?:=""|(?=[\s>]))/);
    assert.match(html, /<div[^>]*aria-label="Liste des trajets"[^>]*class="[^"]*max-h-80[^"]*overflow-y-auto/);
    assert.ok(html.includes("Trajets (1)"));
    assert.ok(html.includes("Transport"));
});

test("shows an error rather than incomplete totals when daily costs are missing", async () => {
    const html = await render({ ...props, driverSummaries: [] });
    assert.ok(html.includes("Le détail journalier des coûts est indisponible."));
    assert.ok(!html.includes("<table"));
});

test("planning totals match summary daily results and respect visible rows", async () => {
    const renderPlanning = values => renderToString(createSSRApp({ render: () => h(PlanningGrid, values) }));
    const html = await renderPlanning(props);
    const totalRow = html.slice(html.lastIndexOf("border-t-2 border-slate-300"));
    assertAmounts(totalRow, 48.25, 149.33, -101.08);

    const filtered = await renderPlanning({ ...props, drivers: [props.drivers[0]] });
    const filteredTotal = filtered.slice(filtered.lastIndexOf("border-t-2 border-slate-300"));
    assertAmounts(filteredTotal, 119.4, 199.9, -80.5);
    assert.ok(!filteredTotal.includes(formatCurrency(149.33)));
});

test("planning reports missing daily costs without hiding the planning", async () => {
    const html = await renderToString(createSSRApp({
        render: () => h(PlanningGrid, { ...props, driverSummaries: [] }),
    }));
    assert.ok(html.includes("Alice"));
    assert.ok(html.includes("Résultat indisponible"));
    assert.ok(html.includes("Réessayer"));
});

test("both planning views and financial details use the leave-adjusted daily and period salaries", async () => {
    const adjusted = {
        ...props,
        drivers: props.drivers.map(row => row.id === 2 ? { ...row, totalCost: 10, driverCost: 10 } : row),
        driverSummaries: props.driverSummaries.map(row => row.id === 2
            ? { ...row, salaryByDay: { "2026-10-29": 0, "2026-10-30": 10 } } : row),
    };
    const html = await render(adjusted);
    const rows = [...html.matchAll(/<tr[^>]*>([\s\S]*?)<\/tr>/g)].map(match => match[1]);
    const bob = cells(rows[2]);
    assertAmounts(bob[0], 0);
    assertAmounts(bob[1], -10);
    assertAmounts(bob[2], -10);
    const totals = cells(rows[4]);
    assertAmounts(totals[0], 199.33);
    assertAmounts(totals[1], -91.08);
    assertAmounts(totals[2], 108.25);
    const planning = await renderToString(createSSRApp({ render: () => h(PlanningGrid, adjusted) }));
    assertAmounts(planning.slice(planning.lastIndexOf("border-t-2 border-slate-300")), 108.25, 199.33, -91.08);
    const selected = buildSummaryDetail({ driverId: 2, dayKey: null },
        adjusted.drivers, adjusted.days, adjusted.driverSummaries, adjusted.unassignedVehicles);
    assert.equal(selected.driverCost, 1000);
    assert.equal(selected.amounts.cost, 1000);
});

const absence = {
    id: 12, driverId: 1, driverName: "Alice", typeName: "Sans solde", paid: false,
    startDate: "2026-10-28", startPart: "AFTERNOON", endDate: "2026-10-30", endPart: "MORNING",
    createdAt: "2026-10-01T08:00:00Z",
};

test("leave cards span consecutive displayed days and keep overlapping requests in separate lanes", async () => {
    const paid = {
        ...absence, id: 13, typeName: "Congé payé", paid: true,
        startDate: "2026-10-30", startPart: "AFTERNOON", endPart: "AFTERNOON",
    };
    const outside = { ...absence, id: 14, startDate: "2026-11-02", endDate: "2026-11-02" };
    const absences = [paid, outside, absence];
    const placements = buildAbsenceLayout(absences, days.map(day => day.key));
    assert.deepEqual(placements.map(item => [item.absence.id, item.columnStart, item.columnEnd, item.lane]), [
        [12, 0, 1, 0], [13, 1, 1, 1],
    ]);
    const html = await renderToString(createSSRApp({
        render: () => h(PlanningGrid, {
            ...props, drivers: [{ ...props.drivers[0], absences }],
        }),
    }));
    assert.equal((html.match(/Détails du congé :/g) ?? []).length, 2);
    assert.ok(html.includes("Sans solde, Du 28/10/2026 après-midi au 30/10/2026 matin"));
    assert.ok(html.includes("Congé payé, 30/10/2026, après-midi"));
    assert.ok(html.includes("Non rémunéré"));
    assert.match(html, /grid-column:3 \/ 5;grid-row:2/);
    assert.match(html, /grid-column:3 \/ 5;grid-row:4/);
    assert.equal(absences[0].id, 13);
});

test("leave placements clip both ends and reuse lanes only after the previous card ends", () => {
    const first = { ...absence, id: 21, startDate: "2026-10-01", endDate: "2026-10-29" };
    const second = { ...absence, id: 22, startDate: "2026-10-29", endDate: "2026-11-05" };
    const third = { ...absence, id: 23, startDate: "2026-10-30", endDate: "2026-11-05" };
    const keys = days.map(day => day.key);
    assert.deepEqual(buildAbsenceLayout([third, second, first], keys)
        .map(item => [item.absence.id, item.columnStart, item.columnEnd, item.lane]), [
        [21, 0, 0, 0], [22, 0, 1, 1], [23, 1, 1, 0],
    ]);
    assert.deepEqual(buildAbsenceLayout([first], []), []);
});

test("leave drawer shows the original period, paid flag and salary rule", async () => {
    const context = {};
    await renderToString(createSSRApp({
        render: () => h(AbsenceDetailDrawer, { absence }),
    }), context);
    const html = context.teleports.body;
    assert.ok(html.includes("Détail du congé"));
    assert.ok(html.includes("Congé validé"));
    assert.ok(html.includes("Sans solde"));
    assert.ok(html.includes("Alice"));
    assert.ok(html.includes("28/10/2026 après-midi"));
    assert.ok(html.includes("30/10/2026 matin"));
    assert.ok(html.includes("réduit de moitié"));
    const header = html.match(/<header\b[^>]*>([\s\S]*?)<\/header>/)?.[1];
    assert.ok(header?.includes("Détails du congé"));
    assert.match(header, /<h2[^>]*text-xl font-bold[^>]*>Sans solde<\/h2>/);
    assert.ok(header.includes("Alice"));
    assert.equal((html.match(/<section\b/g) ?? []).length, 3);
    for (const title of ["Identification", "Période", "Rémunération"]) {
        assert.ok(html.includes(title));
    }
    assert.ok(!html.includes("<footer"));
    assert.ok(!html.includes("Modifier"));
    assert.ok(!html.includes("Supprimer"));
});
