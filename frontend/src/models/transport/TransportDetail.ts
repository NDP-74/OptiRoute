import type { TransportStatus } from "@/types/planningType"
import type { ServiceTiming } from "./TransportRequest"
import type { Position } from "@/models/route/Position"
import type { RouteCostDetailsDto } from "@/models/route/Route"

export interface TransportCostItem {
    label: string;
    amount: number;
}

export interface TransportCostCategory {
    costs: TransportCostItem[];
    totalCost: number;
}

export interface TransportCosts {
    vehicle: TransportCostCategory;
    driver: TransportCostCategory;
    structure: TransportCostCategory;
    totalCost: number;
}

export interface TransportRouteDetail {
    routeId: number;
    routeNumber: number;
    routeCount: number;
    emptyTrip: boolean;
    driverId: number | null;
    tractorId: number | null;
    semiTrailerId: number | null;
    originName: string;
    originAddress: string | null;
    originLat: number;
    originLng: number;
    destinationName: string;
    destinationAddress: string | null;
    destinationLat: number;
    destinationLng: number;
    distanceMeters: number | null;
    durationSeconds: number | null;
    polyline: string | null;
    routeType: "FASTEST" | "CHEAPEST" | null;
    departureStart: string | null;
    arrivalStart: string | null;
    loadingDuration: number | null;
    unloadingDuration: number | null;
    waypoints: Position[];
    costs: TransportCosts;
    routingCosts: RouteCostDetailsDto;
    revenue: number;
    warnings: string[];
    scheduleAdjusted: boolean;
}

export interface TransportDetail {
    id: number;
    routeId: number;
    routeNumber: number;
    routeCount: number;
    name: string;
    status: TransportStatus;
    emptyTrip: boolean;

    driverId: number | null;
    driverName: string | null;
    driverEmail: string | null;

    tractorId: number | null;
    tractorRegistration: string | null;

    semiTrailerId: number | null;
    semiTrailerRegistration: string | null;

    customerId: number | null;
    customerName: string | null;
    customerAddress: string | null;

    originName: string;
    originAddress: string | null;
    originLat: number;
    originLng: number;

    destinationName: string;
    destinationAddress: string | null;
    destinationLat: number;
    destinationLng: number;

    distanceMeters: number | null;
    durationSeconds: number | null;

    polyline: string | null;
    routeType: "FASTEST" | "CHEAPEST" | null;
    departureStart: string | null;
    arrivalStart: string | null;

    costs: TransportCosts;
    routingCosts: RouteCostDetailsDto;
    revenue: number;
    serviceTiming: ServiceTiming;
    waypoints: Position[];
    routes: TransportRouteDetail[];
}