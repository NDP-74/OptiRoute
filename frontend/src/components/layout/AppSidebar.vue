<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ChevronDown, KeyRound, LogOut, CircleUser, Coins, Users, Truck, Container, CalendarDays, ChartNoAxesCombined, Route, House, MapPin, Settings } from 'lucide-vue-next'
import SidebarLink from '@/components/layout/SidebarLink.vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/authStore'

// Variables

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const isRoutesSection = computed(() =>
    route.path.startsWith('/routes')
)

const isHomepageSection = computed(() =>
    route.path.startsWith('/homepage')
)

const isUserSection = computed(() =>
    route.path.startsWith('/user')
)

const isAdminSection = computed(() =>
    route.path.startsWith('/admin')
)

const isVehiclesSection = computed(() =>
    route.path.startsWith('/fleet-management/tractors') || route.path.startsWith('/fleet-management/semiTrailers')
)

const isToolsSection = computed(() =>
    route.path.startsWith('/tools')
)

const isHumanResourcesSection = computed(() =>
    route.path.startsWith('/rh')
)

const isFleetManagementSection = computed(() =>
    route.path.startsWith('/fleet-management')
)

const vehiclesOpen = ref(isVehiclesSection.value)

const logout = () => {
    authStore.logout()
    router.push('/login')
}

watch(isVehiclesSection, (isActive) => {
    if (isActive) {
        vehiclesOpen.value = true
    }
})
</script>

<template>
    <aside class="flex h-full w-64 flex-col border-r border-white bg-[#101f36] text-white">

        <!-- LOGO -->
        <div class="flex h-14 items-center justify-center border-b border-white px-4">
            <img src="@/assets/images/logo3.png" alt="OptiRoute logo" class="h-14 w-auto object-contain" />
        </div>

        <!-- NAVIGATION -->
        <nav class="flex-1 space-y-2 overflow-y-auto p-2">

            <!-- ROUTES SECTION -->
            <template v-if="isRoutesSection">
                <SidebarLink to="/routes" label="Rechercher un itinéraire" :icon="Route" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                <SidebarLink to="/routes/pointsOfInterest" label="Points d'intérêt" :icon="MapPin" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
            </template>

            <!-- HOMEPAGE SECTION -->
            <template v-else-if="isHomepageSection">
                <SidebarLink to="/homepage/planning/summary" label="Synthèse" :icon="ChartNoAxesCombined" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>

                <SidebarLink to="/homepage/planning" label="Planning" :icon="CalendarDays" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
            </template>


            <!-- FLEET MANAGEMENT SECTION -->
            <template v-else-if="isFleetManagementSection">
                <!-- VEHICLES MENU -->
                <div>
                    <button type="button"
                        class="flex w-full items-center justify-between rounded-lg px-4 py-2.5 text-left font-medium text-slate-200 transition-colors hover:bg-[#1d3555] hover:text-white"
                        :aria-expanded="vehiclesOpen" @click="vehiclesOpen = !vehiclesOpen">
                        <span class="flex items-center gap-3">
                            <Truck class="h-5 w-5" />
                            <span>Véhicules</span>
                        </span>

                        <ChevronDown class="h-4 w-4 transition-transform duration-200"
                            :class="{ 'rotate-180': vehiclesOpen }" />
                    </button>

                    <div v-show="vehiclesOpen" class="mt-1 space-y-1 border-l border-blue-400/25 pl-3">
                        <SidebarLink to="/fleet-management/tractors" label="Tracteurs" :icon="Truck" />
                        <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                        <SidebarLink to="/fleet-management/semiTrailers" label="Semi-remorques" :icon="Container" />
                    </div>
                </div>
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
            </template>

            <!-- HUMAN RESOURCES SECTION -->
            <template v-else-if="isHumanResourcesSection">
                <SidebarLink to="/rh/drivers" label="Conducteurs" :icon="Users" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                <SidebarLink to="/rh/absences" label="Gestion des absences" :icon="CalendarDays" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                <SidebarLink to="/rh/fees" label="Frais conducteurs" :icon="Coins" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
            </template>

            <!-- TOOLS SECTION -->
            <template v-else-if="isToolsSection">
                <SidebarLink to="/tools/operationCosts" label="Coûts référentiels" :icon="Coins" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                <SidebarLink to="/tools/settings" label="Paramètres" :icon="Settings" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
            </template>

            <!-- USER SECTION -->
            <template v-else-if="isUserSection">
                <SidebarLink to="/user" label="Mes informations" :icon="CircleUser" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                <SidebarLink to="/user/password" label="Modifier mon mot de passe" :icon="KeyRound" />

                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
                <button type="button"
                    class="flex w-full items-center gap-3 rounded-lg px-4 py-2.5 text-left font-medium text-slate-200 transition-colors hover:bg-[#1d3555] hover:text-white"
                    @click="logout">
                    <LogOut class="h-4 w-4" />
                    <span>Se déconnecter</span>
                </button>
            </template>

            <!-- ADMIN SECTION -->
            <template v-else-if="isAdminSection">
                <SidebarLink to="/admin/homepage" label="Homepage" :icon="House" />
                <div aria-hidden="true" class="mx-4 my-1 h-0.5 bg-blue-100/10"></div>
            </template>

        </nav>

    </aside>
</template>