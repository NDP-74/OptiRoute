<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { apiBaseUrl } from '@/api/baseUrl'
import { useDriverAccessStore } from '@/stores/driverAccess'

type DayPart = 'MORNING' | 'AFTERNOON'
type Status = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'
interface AbsenceType { id: string; name: string }
interface Account { id: string; kind: 'CP' | 'RC'; periodStart: string | null; periodEnd: string | null; balance: number }
interface AbsenceRequest {
  id: string; typeName: string; startDate: string; startPart: DayPart; endDate: string
  endPart: DayPart; status: Status; createdAt: string; decisionReason: string | null
}
interface Overview { today: string; types: AbsenceType[]; accounts: Account[]; requests: AbsenceRequest[] }

const access = useDriverAccessStore()
const data = ref<Overview | null>(null)
const loading = ref(true)
const loadError = ref('')
const error = ref('')
const success = ref('')
const saving = ref(false)
const resultUnknown = ref(false)
const typeId = ref('')
const startDate = ref('')
const endDate = ref('')
const startPart = ref<DayPart>('MORNING')
const endPart = ref<DayPart>('AFTERNOON')
const labels: Record<Status, string> = {
  PENDING: 'En attente', APPROVED: 'Validée', REJECTED: 'Refusée', CANCELLED: 'Annulée',
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const response = await fetch(`${apiBaseUrl}/api/mobile/absences`, {
      headers: { Authorization: `Bearer ${access.token}` },
      cache: 'no-store',
    })
    if (response.status === 401 || response.status === 403) {
      loadError.value = 'Votre session ne permet plus de consulter vos absences. Reconnectez-vous.'
      return
    }
    if (!response.ok) {
      loadError.value = 'Impossible de charger vos absences. Réessayez.'
      return
    }
    data.value = await response.json() as Overview
    if (resultUnknown.value) success.value = 'Liste actualisée. Vérifiez vos demandes avant un nouvel envoi.'
    error.value = ''
    resultUnknown.value = false
  } catch {
    loadError.value = 'Impossible de joindre le serveur. Vérifiez votre connexion.'
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (saving.value || resultUnknown.value || !data.value || !typeId.value || !startDate.value || !endDate.value) return
  error.value = ''
  success.value = ''
  if (startDate.value < data.value.today || startDate.value > endDate.value ||
      (startDate.value === endDate.value && startPart.value === 'AFTERNOON' && endPart.value === 'MORNING')) {
    error.value = 'Vérifiez les dates et les demi-journées choisies.'
    return
  }
  saving.value = true
  try {
    const response = await fetch(`${apiBaseUrl}/api/mobile/absences/requests`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${access.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ typeId: typeId.value, startDate: startDate.value, startPart: startPart.value,
        endDate: endDate.value, endPart: endPart.value }),
    })
    if (response.status === 401 || response.status === 403) {
      error.value = 'Votre session ne permet plus d’envoyer une demande. Reconnectez-vous.'
      return
    }
    if (response.status === 409) {
      error.value = 'Cette période chevauche une demande existante, ou le type choisi n’est plus disponible. Actualisez la page.'
      return
    }
    if (response.status === 400) {
      error.value = 'La demande est invalide. Vérifiez les dates et le type choisi.'
      return
    }
    if (!response.ok) {
      resultUnknown.value = true
      error.value = 'L’envoi n’a pas pu être confirmé. Actualisez vos demandes avant de réessayer.'
      return
    }
    const created = await response.json() as AbsenceRequest
    data.value.requests.unshift(created)
    typeId.value = ''
    startDate.value = ''
    endDate.value = ''
    startPart.value = 'MORNING'
    endPart.value = 'AFTERNOON'
    success.value = 'Votre demande a été envoyée et est en attente de validation.'
  } catch {
    resultUnknown.value = true
    error.value = 'L’envoi n’a pas pu être confirmé. Actualisez vos demandes avant de réessayer.'
  } finally {
    saving.value = false
  }
}

function formatDate(value: string) {
  return new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'long', year: 'numeric' })
    .format(new Date(`${value}T12:00:00`))
}
function part(value: DayPart) { return value === 'MORNING' ? 'matin' : 'après-midi' }
function balance(value: number) { return new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 2 }).format(value) }

onMounted(load)
</script>

<template>
  <main class="page">
    <div class="content">
      <RouterLink :to="{ name: 'driver-home' }" class="back">
        <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
          stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7" /></svg>
        Accueil
      </RouterLink>
      <header class="heading">
        <p>VOTRE ESPACE</p>
        <h1>Mes absences</h1>
        <span>Vos soldes et vos demandes, en un coup d’œil.</span>
      </header>

      <p v-if="loading" class="state" role="status">Chargement de vos absences…</p>
      <div v-else-if="loadError" class="state error" role="alert">
        <p>{{ loadError }}</p><button class="retry" type="button" @click="load">Réessayer</button>
      </div>
      <template v-else-if="data">
        <section class="section" aria-labelledby="balance-title">
          <div class="section-heading"><h2 id="balance-title">Mes soldes</h2><span>En jours</span></div>
          <p v-if="!data.accounts.length" class="state">Aucun solde renseigné pour le moment.</p>
          <ul v-else class="balances">
            <li v-for="account in data.accounts" :key="account.id" class="balance-card">
              <span class="balance-name">{{ account.kind }}</span>
              <strong>{{ balance(account.balance) }} <small>j</small></strong>
              <span v-if="account.periodStart && account.periodEnd" class="balance-period">
                Du {{ formatDate(account.periodStart) }} au {{ formatDate(account.periodEnd) }}
              </span>
              <span v-else class="balance-period">Sans période</span>
            </li>
          </ul>
          <p class="hint">Les soldes sont débités lors de l’acceptation d’une demande.</p>
        </section>

        <section class="section" aria-labelledby="form-title">
          <div class="section-heading"><h2 id="form-title">Faire une demande</h2></div>
          <form class="card form" @submit.prevent="submit">
            <p v-if="!data.types.length" class="hint">Aucun type d’absence disponible. Contactez votre administration.</p>
            <label>Type d’absence
              <select v-model="typeId" required :disabled="saving || !data.types.length">
                <option disabled value="">Choisir un type</option>
                <option v-for="type in data.types" :key="type.id" :value="type.id">{{ type.name }}</option>
              </select>
            </label>
            <div class="date-row">
              <label>Du
                <input v-model="startDate" type="date" :min="data.today" required :disabled="saving" />
              </label>
              <label>Demi-journée de début
                <select v-model="startPart" :disabled="saving"><option value="MORNING">Matin</option><option value="AFTERNOON">Après-midi</option></select>
              </label>
            </div>
            <div class="date-row">
              <label>Au
                <input v-model="endDate" type="date" :min="startDate || data.today" required :disabled="saving" />
              </label>
              <label>Demi-journée de fin
                <select v-model="endPart" :disabled="saving"><option value="MORNING">Matin</option><option value="AFTERNOON">Après-midi</option></select>
              </label>
            </div>
            <p class="hint">Les demi-journées de début et de fin sont incluses.</p>
            <p v-if="error" class="notice error" role="alert">{{ error }}</p>
            <p v-if="success" class="notice success" role="status">{{ success }}</p>
            <button v-if="resultUnknown" class="retry" type="button" @click="load">Actualiser mes demandes</button>
            <button class="primary" type="submit" :disabled="saving || resultUnknown || !data.types.length">
              {{ saving ? 'Envoi en cours…' : 'Envoyer ma demande' }}
            </button>
          </form>
        </section>

        <section class="section" aria-labelledby="requests-title">
          <div class="section-heading">
            <h2 id="requests-title">Mes demandes <span class="count">({{ data.requests.length }})</span></h2>
            <button type="button" class="refresh" :disabled="saving" @click="load">Actualiser</button>
          </div>
          <p v-if="!data.requests.length" class="state">Vous n’avez pas encore de demande.</p>
          <ul v-else class="request-list">
            <li v-for="request in data.requests" :key="request.id" class="card request-card">
              <div class="request-heading">
                <strong>{{ request.typeName }}</strong>
                <span class="badge" :class="request.status.toLowerCase()">{{ labels[request.status] }}</span>
              </div>
              <p>Du {{ formatDate(request.startDate) }} {{ part(request.startPart) }}<br />
                au {{ formatDate(request.endDate) }} {{ part(request.endPart) }}</p>
              <p v-if="request.decisionReason" class="reason">{{ request.decisionReason }}</p>
            </li>
          </ul>
        </section>
      </template>
    </div>
  </main>
</template>

<style scoped>
.page { min-height: 100vh; min-height: 100dvh; padding: max(20px, env(safe-area-inset-top)) max(20px, env(safe-area-inset-right)) max(32px, env(safe-area-inset-bottom)) max(20px, env(safe-area-inset-left)); background: #f5f7fb; }
.content { max-width: 560px; margin: 0 auto; }
.back { min-height: 44px; display: inline-flex; align-items: center; gap: 5px; color: #315a9c; font-size: 14px; font-weight: 700; text-decoration: none; }
.back svg { width: 20px; height: 20px; }
.heading { margin: 24px 0 28px; }
.heading p { margin: 0 0 8px; color: #8290a4; font-size: 10px; font-weight: 800; letter-spacing: .13em; }
.heading h1 { margin: 0 0 8px; color: #17243b; font-size: 28px; letter-spacing: -.035em; }
.heading span, .hint { color: #748197; font-size: 13px; line-height: 1.5; }
.section + .section { margin-top: 30px; }
.section-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.section-heading h2 { margin: 0; color: #1d2b42; font-size: 17px; }
.section-heading > span { color: #8290a4; font-size: 13px; }
.count { color: #8290a4; font-size: 13px; font-weight: 500; }
.refresh { min-height: 44px; padding: 8px; border: 0; background: transparent; color: #315a9c; font-size: 13px; font-weight: 700; cursor: pointer; }
.refresh:disabled { opacity: .5; }
.balances, .request-list { display: grid; gap: 10px; margin: 0; padding: 0; list-style: none; }
.balances { grid-template-columns: repeat(auto-fit, minmax(min(100%, 155px), 1fr)); }
.balance-card, .card, .state { border: 1px solid #e8edf5; border-radius: 17px; background: #fff; box-shadow: 0 4px 14px rgb(29 51 84 / 4%); }
.balance-card { display: grid; gap: 7px; padding: 16px; }
.balance-name { color: #61728b; font-size: 12px; font-weight: 700; }
.balance-card strong { color: #2456a4; font-size: 24px; }
.balance-card small { font-size: 13px; }
.balance-period { color: #748197; font-size: 12px; line-height: 1.4; }
.hint { margin: 10px 0 0; }
.form { display: grid; gap: 15px; padding: 18px; }
.form .hint { margin: 0; }
label { min-width: 0; display: grid; gap: 7px; color: #35445c; font-size: 13px; font-weight: 700; }
input, select { box-sizing: border-box; width: 100%; min-width: 0; min-height: 46px; padding: 10px; border: 1px solid #d9e1ed; border-radius: 10px; background: #fff; color: #1d2b42; font: inherit; font-weight: 500; }
.date-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.primary, .retry { min-height: 46px; padding: 10px 16px; border: 0; border-radius: 10px; font: inherit; font-size: 14px; font-weight: 700; cursor: pointer; }
.primary { background: #245bc0; color: #fff; }
.primary:disabled { opacity: .5; cursor: not-allowed; }
.retry { background: #eaf2ff; color: #315a9c; }
.state { margin: 0; padding: 22px; color: #748197; font-size: 14px; line-height: 1.5; text-align: center; }
.state p { margin: 0 0 12px; }
.notice { margin: 0; padding: 12px; border-radius: 10px; font-size: 13px; line-height: 1.5; }
.error { color: #a22d36; background: #fff2f2; }
.success { color: #176745; background: #eaf8f0; }
.request-card { padding: 16px; }
.request-heading { display: flex; align-items: center; justify-content: space-between; gap: 10px; color: #1d2b42; font-size: 15px; }
.badge { flex-shrink: 0; padding: 5px 9px; border-radius: 20px; background: #eef2f6; color: #5d6b7c; font-size: 11px; font-weight: 700; }
.badge.pending { background: #fff3da; color: #946200; }
.badge.approved { background: #e8f7ed; color: #237a4c; }
.badge.rejected { background: #fff0ef; color: #ad3636; }
.request-card p { margin: 10px 0 0; color: #6b7990; font-size: 13px; line-height: 1.55; }
.request-card .reason { color: #a22d36; overflow-wrap: anywhere; }
.back:focus-visible, button:focus-visible, input:focus-visible, select:focus-visible { outline: 3px solid #70a5ff; outline-offset: 3px; }
@media (max-width: 360px) { .date-row { grid-template-columns: 1fr; } }
</style>
