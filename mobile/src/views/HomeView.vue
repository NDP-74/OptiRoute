<script setup lang="ts">
import { RouterLink, useRouter } from 'vue-router'
import logo from '@/assets/logo-optiroute.png'
import { useDriverAccessStore } from '@/stores/driverAccess'

const router = useRouter()
const driverAccess = useDriverAccessStore()

function logout() {
  driverAccess.logout()
  void router.replace({ name: 'login' })
}
</script>

<template>
  <main class="home">
    <div class="home-content">
      <header class="topbar">
        <img :src="logo" alt="OptiRoute" class="logo" />
        <button type="button" class="logout" aria-label="Se déconnecter" @click="logout">
          <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
            stroke-linecap="round" stroke-linejoin="round">
            <path d="M10 17v2a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3a2 2 0 0 1 2 2v2" />
            <path d="M14 8l4 4-4 4M8 12h10" />
          </svg>
          <span>Déconnexion</span>
        </button>
      </header>

      <section class="welcome" aria-labelledby="welcome-title">
        <p class="eyebrow"><span class="eyebrow-dot"></span> ESPACE CONDUCTEUR</p>
        <h1 id="welcome-title">Bienvenue,<br /><span>{{ driverAccess.firstName }} {{ driverAccess.lastName }}.</span></h1>
        <p class="welcome-copy">Toutes vos informations utiles, au même endroit.</p>
        <div class="welcome-decoration" aria-hidden="true">
          <svg viewBox="0 0 120 120" fill="none">
            <circle cx="60" cy="60" r="44" stroke="currentColor" stroke-width="1" />
            <circle cx="60" cy="60" r="30" stroke="currentColor" stroke-width="1" stroke-dasharray="3 5" />
            <path d="M45 75l9-21 21-9-9 21-21 9Z" stroke="currentColor" stroke-width="2" stroke-linejoin="round" />
            <circle cx="60" cy="60" r="3" fill="currentColor" />
          </svg>
        </div>
      </section>

      <section class="services" aria-labelledby="services-title">
        <div class="section-heading">
          <div>
            <p class="section-kicker">VOTRE QUOTIDIEN</p>
            <h2 id="services-title">Que souhaitez-vous faire ?</h2>
          </div>
        </div>

        <div class="service-list">
          <RouterLink :to="{ name: 'driver-routes' }" class="service-card">
            <span class="service-icon icon-blue">
              <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
                stroke-linecap="round" stroke-linejoin="round">
                <circle cx="6" cy="18" r="2" />
                <circle cx="18" cy="6" r="2" />
                <path d="M8 18h6a4 4 0 0 0 0-8h-4a4 4 0 0 1 0-8h1" />
              </svg>
            </span>
            <span class="service-text">
              <span class="service-title">Mes itinéraires</span>
              <span class="service-description">Consulter mes trajets et leurs étapes</span>
            </span>
            <svg class="arrow" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
              stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M9 5l7 7-7 7" />
            </svg>
          </RouterLink>

          <RouterLink :to="{ name: 'driver-absence' }" class="service-card">
            <span class="service-icon icon-violet">
              <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
                stroke-linecap="round" stroke-linejoin="round">
                <rect x="3" y="5" width="18" height="16" rx="3" />
                <path d="M7 3v4M17 3v4M3 10h18M12 13v5M9.5 15.5h5" />
              </svg>
            </span>
            <span class="service-text">
              <span class="service-title">Demande d'absence</span>
              <span class="service-description">Faire une demande de congé ou d'absence</span>
            </span>
            <svg class="arrow" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
              stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M9 5l7 7-7 7" />
            </svg>
          </RouterLink>

          <RouterLink :to="{ name: 'driver-fees' }" class="service-card">
            <span class="service-icon icon-blue">
              <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
                stroke-linecap="round" stroke-linejoin="round">
                <rect x="4" y="3" width="16" height="18" rx="3" />
                <path d="M8 8h8M8 12h8M8 16h4" />
              </svg>
            </span>
            <span class="service-text">
              <span class="service-title">Mes frais</span>
              <span class="service-description">Confirmer ou déclarer mes frais</span>
            </span>
            <svg class="arrow" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
              stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M9 5l7 7-7 7" />
            </svg>
          </RouterLink>

          <RouterLink :to="{ name: 'driver-maintenance' }" class="service-card">
            <span class="service-icon icon-amber">
              <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
                stroke-linecap="round" stroke-linejoin="round">
                <path d="M14.7 6.3a5 5 0 0 0-6.4 6.4L3.8 17.2a2.1 2.1 0 0 0 3 3l4.5-4.5a5 5 0 0 0 6.4-6.4l-3.1 3.1-3-3 3.1-3.1Z" />
              </svg>
            </span>
            <span class="service-text">
              <span class="service-title">Entretien du matériel</span>
              <span class="service-description">Suivre l'entretien de mon matériel</span>
            </span>
            <svg class="arrow" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
              stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M9 5l7 7-7 7" />
            </svg>
          </RouterLink>
        </div>
      </section>

      <p class="footer">OptiRoute <span aria-hidden="true">·</span> Votre compagnon de route</p>
    </div>
  </main>
</template>

<style scoped>
.home {
  min-height: 100vh;
  min-height: 100dvh;
  padding: max(20px, env(safe-area-inset-top)) max(20px, env(safe-area-inset-right))
    max(24px, env(safe-area-inset-bottom)) max(20px, env(safe-area-inset-left));
  background: #f5f7fb;
}

.home-content {
  max-width: 560px;
  margin: 0 auto;
}

.topbar {
  min-height: 52px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.logo {
  width: 140px;
  max-width: 45%;
  height: auto;
}

.logout {
  min-height: 44px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 10px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: #64748b;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.logout svg {
  width: 19px;
  height: 19px;
}

.welcome {
  position: relative;
  overflow: hidden;
  margin-top: 24px;
  padding: 26px 24px 28px;
  border-radius: 22px;
  color: #fff;
  background: linear-gradient(125deg, #173b80, #1d5bc1);
  box-shadow: 0 12px 28px rgb(34 77 150 / 18%);
}

.eyebrow,
.section-kicker {
  margin: 0;
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 0.13em;
}

.eyebrow {
  display: flex;
  align-items: center;
  gap: 7px;
  color: #c9dcff;
}

.eyebrow-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #8bc6ff;
}

.welcome h1 {
  position: relative;
  z-index: 1;
  margin: 19px 0 10px;
  font-size: clamp(24px, 6vw, 29px);
  line-height: 1.22;
  letter-spacing: -0.035em;
}

.welcome h1 span {
  color: #c7ddff;
}

.welcome-copy {
  position: relative;
  z-index: 1;
  max-width: 260px;
  margin: 0;
  color: #d6e5ff;
  font-size: 13px;
  line-height: 1.5;
}

.welcome-decoration {
  position: absolute;
  right: -15px;
  bottom: -28px;
  width: 150px;
  color: rgb(255 255 255 / 13%);
}

.services {
  margin-top: 32px;
}

.section-kicker {
  color: #8290a4;
}

.section-heading h2 {
  margin: 7px 0 18px;
  color: #17243b;
  font-size: 20px;
  letter-spacing: -0.025em;
}

.service-list {
  display: grid;
  gap: 12px;
}

.service-card {
  min-height: 90px;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 16px;
  border: 1px solid #e8edf5;
  border-radius: 17px;
  background: #fff;
  color: inherit;
  text-decoration: none;
  box-shadow: 0 4px 14px rgb(29 51 84 / 4%);
  -webkit-tap-highlight-color: transparent;
}

.service-card:active {
  background: #f8faff;
  transform: scale(0.99);
}

.service-icon {
  width: 48px;
  height: 48px;
  flex: 0 0 48px;
  display: grid;
  place-items: center;
  border-radius: 14px;
}

.service-icon svg {
  width: 24px;
  height: 24px;
}

.icon-blue { background: #eaf2ff; color: #2a66ce; }
.icon-violet { background: #f1edff; color: #7956c8; }
.icon-amber { background: #fff2df; color: #b66f1c; }

.service-text {
  min-width: 0;
  flex: 1;
  display: grid;
  gap: 5px;
}

.service-title {
  color: #1d2b42;
  font-size: 15px;
  font-weight: 700;
}

.service-description {
  color: #748197;
  font-size: 12px;
  line-height: 1.4;
}

.arrow {
  width: 20px;
  height: 20px;
  flex: 0 0 20px;
  color: #a4afbf;
}

.service-card:focus-visible,
.logout:focus-visible {
  outline: 3px solid #70a5ff;
  outline-offset: 3px;
}

.footer {
  margin: 32px 0 0;
  color: #9aa8ba;
  font-size: 11px;
  text-align: center;
}

.footer span {
  padding: 0 3px;
}
</style>
