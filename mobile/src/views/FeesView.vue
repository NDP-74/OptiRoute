<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { apiBaseUrl } from '@/api/baseUrl'
import { useDriverAccessStore } from '@/stores/driverAccess'

type Status = 'PENDING' | 'CONFIRMED' | 'DENIED'
interface Fee {
  id: number
  label: string
  actionDate: string
  origin: 'ESTIMATED' | 'DRIVER'
  status: Status
  dueAt: string
  overdue: boolean
}
interface Overview {
  today: string
  types: { id: number; label: string }[]
  pending: Fee[]
  month: Fee[]
}

const access = useDriverAccessStore()
const initialDate = new Date()
const month = ref(new Date(initialDate.getFullYear(), initialDate.getMonth(), 1))
const monthKey = computed(() => `${month.value.getFullYear()}-${String(month.value.getMonth() + 1).padStart(2, '0')}`)
const monthLabel = computed(() => new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }).format(month.value))
const data = ref<Overview | null>(null)
const tab = ref<'verification' | 'month'>('verification')
const loading = ref(true)
const saving = ref(false)
const unknown = ref(false)
const error = ref('')
const success = ref('')
const showForm = ref(false)
const typeId = ref('')
const actionDate = ref('')
let requestId = 0

const statusLabels: Record<Status, string> = { PENDING: 'En attente', CONFIRMED: 'Confirmé', DENIED: 'Décliné' }
const visibleFees = computed(() => tab.value === 'verification' ? data.value?.pending ?? [] : data.value?.month ?? [])

function formatDate(value: string) {
  const [year, monthNumber, day] = value.slice(0, 10).split('-')
  return `${day}/${monthNumber}/${year}`
}

async function load() {
  const id = ++requestId
  loading.value = true
  error.value = ''
  try {
    const response = await fetch(`${apiBaseUrl}/api/mobile/fees?month=${monthKey.value}`, {
      headers: { Authorization: `Bearer ${access.token}` }, cache: 'no-store',
    })
    if (!response.ok) throw new Error('load')
    const overview = await response.json() as Overview
    if (id !== requestId) return
    data.value = overview
    if (!actionDate.value) actionDate.value = overview.today
    if (unknown.value) {
      success.value = 'Liste actualisée. Vérifiez vos frais avant de réessayer.'
      showForm.value = false
    }
    unknown.value = false
  } catch {
    if (id === requestId) error.value = 'Impossible de charger vos frais. Vérifiez votre connexion et réessayez.'
  } finally {
    if (id === requestId) loading.value = false
  }
}

function moveMonth(offset: number) {
  month.value = new Date(month.value.getFullYear(), month.value.getMonth() + offset, 1)
  void load()
}

async function submitRequest(path: string, body: object) {
  if (saving.value || unknown.value) return false
  saving.value = true
  error.value = ''
  success.value = ''
  try {
    const response = await fetch(`${apiBaseUrl}${path}`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${access.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    })
    if (!response.ok) {
      if (response.status === 400 || response.status === 409) {
        error.value = 'Cette action ne peut pas être enregistrée. Actualisez la liste et vérifiez les informations.'
      } else if (response.status === 401 || response.status === 403) {
        error.value = 'Votre session ne permet plus cette action. Reconnectez-vous.'
      } else {
        unknown.value = true
        error.value = 'Le résultat est inconnu. Actualisez la liste avant de réessayer.'
      }
      return false
    }
    return true
  } catch {
    unknown.value = true
    error.value = 'Le résultat est inconnu. Actualisez la liste avant de réessayer.'
    return false
  } finally {
    saving.value = false
  }
}

async function decide(fee: Fee, status: 'CONFIRMED' | 'DENIED') {
  if (await submitRequest(`/api/mobile/fees/${fee.id}/decision`, { status })) {
    success.value = status === 'CONFIRMED' ? 'Action confirmée.' : 'Action déclinée.'
    await load()
  }
}

async function create() {
  if (!typeId.value || !actionDate.value) return
  if (await submitRequest('/api/mobile/fees', { costParameterId: Number(typeId.value), actionDate: actionDate.value })) {
    success.value = 'Action déclarée.'
    showForm.value = false
    typeId.value = ''
    const parts = actionDate.value.split('-').map(Number)
    if (parts[0] && parts[1]) month.value = new Date(parts[0], parts[1] - 1, 1)
    tab.value = 'month'
    await load()
  }
}

onMounted(load)
</script>

<template>
  <main class="page">
    <div class="content">
      <header class="header">
        <RouterLink :to="{ name: 'driver-home' }" class="back">← Accueil</RouterLink>
        <button type="button" class="refresh" :disabled="loading || saving" @click="load">Actualiser</button>
      </header>
      <div class="heading">
        <p>ESPACE CONDUCTEUR</p>
        <h1>Mes frais</h1>
        <span>Confirmez vos actions ou ajoutez-en une.</span>
      </div>
      <div class="tabs" role="tablist" aria-label="Consultation des frais">
        <button type="button" role="tab" :aria-selected="tab === 'verification'" :class="{ active: tab === 'verification' }" @click="tab = 'verification'">Vérification</button>
        <button type="button" role="tab" :aria-selected="tab === 'month'" :class="{ active: tab === 'month' }" @click="tab = 'month'">Feuille de fin de mois</button>
      </div>

      <p v-if="error" class="message error" role="alert">{{ error }}</p>
      <p v-if="success" class="message success" role="status">{{ success }}</p>
      <button v-if="unknown" type="button" class="secondary wide" @click="load">Actualiser avant de réessayer</button>

      <section v-if="showForm" class="panel">
        <h2>Déclarer une action</h2>
        <form @submit.prevent="create">
          <label>Action
            <select v-model="typeId" required :disabled="saving || unknown">
              <option value="" disabled>Choisir une action</option>
              <option v-for="type in data?.types ?? []" :key="type.id" :value="String(type.id)">{{ type.label }}</option>
            </select>
          </label>
          <p v-if="!data?.types.length" class="muted">Aucune action disponible actuellement.</p>
          <label>Date
            <input v-model="actionDate" type="date" required :max="data?.today" :disabled="saving || unknown" />
          </label>
          <div class="actions">
            <button type="button" class="secondary" :disabled="saving" @click="showForm = false">Annuler</button>
            <button type="submit" class="primary" :disabled="saving || unknown || !typeId || !actionDate">Déclarer</button>
          </div>
        </form>
      </section>
      <button v-else type="button" class="primary wide add" :disabled="!data || loading || unknown" @click="showForm = true">+ Déclarer une action</button>

      <section class="list">
        <div v-if="tab === 'month'" class="month-nav">
          <button type="button" aria-label="Mois précédent" :disabled="loading" @click="moveMonth(-1)">‹</button>
          <strong aria-live="polite">{{ monthLabel }}</strong>
          <button type="button" aria-label="Mois suivant" :disabled="loading" @click="moveMonth(1)">›</button>
        </div>
        <h2>{{ tab === 'verification' ? 'À vérifier' : 'Actions du mois' }}</h2>
        <p v-if="loading" class="muted">Chargement...</p>
        <p v-else-if="!visibleFees.length && !error" class="muted">{{ tab === 'verification' ? 'Aucune action à vérifier.' : 'Aucune action pour ce mois.' }}</p>
        <article v-for="fee in visibleFees" v-else :key="fee.id" class="fee">
          <div class="fee-heading">
            <div><h3>{{ fee.label }}</h3><p>Le {{ formatDate(fee.actionDate) }} · {{ fee.origin === 'DRIVER' ? 'Ajout personnel' : 'Estimation' }}</p></div>
            <span class="badge" :class="fee.status.toLowerCase()">{{ statusLabels[fee.status] }}</span>
          </div>
          <p v-if="fee.status === 'PENDING'" class="due" :class="{ overdue: fee.overdue }">
            {{ fee.overdue ? 'En retard depuis le' : 'À vérifier avant le' }} {{ formatDate(fee.dueAt) }}
          </p>
          <div v-if="fee.status === 'PENDING'" class="actions">
            <button type="button" class="secondary" :disabled="saving || unknown" @click="decide(fee, 'DENIED')">Décliner</button>
            <button type="button" class="primary" :disabled="saving || unknown" @click="decide(fee, 'CONFIRMED')">Confirmer</button>
          </div>
        </article>
      </section>
    </div>
  </main>
</template>

<style scoped>
.page { min-height: 100dvh; padding: max(20px, env(safe-area-inset-top)) 20px max(30px, env(safe-area-inset-bottom)); background: #f5f7fb; color: #17243b; }
.content { max-width: 560px; margin: auto; }
.header, .fee-heading, .actions, .month-nav { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.back, .refresh { color: #2555a4; font-weight: 700; font-size: 14px; text-decoration: none; }
.refresh { border: 0; background: none; padding: 10px 0; }
.heading { margin: 24px 0; }
.heading p { color: #2563b4; font-size: 10px; font-weight: 800; letter-spacing: .13em; }
h1 { margin: 6px 0; font-size: 28px; }
.heading span, .muted, .fee-heading p { color: #64748b; font-size: 14px; }
.tabs { display: flex; gap: 4px; padding: 4px; border-radius: 12px; background: #e7edf6; }
.tabs button { flex: 1; min-height: 44px; border: 0; border-radius: 9px; background: transparent; color: #52647e; font-weight: 700; }
.tabs button.active { background: white; color: #1d4e9e; box-shadow: 0 1px 5px #1c3b661a; }
.primary, .secondary { min-height: 44px; padding: 10px 16px; border-radius: 11px; font-weight: 700; }
.primary { border: 1px solid #255ab3; background: #255ab3; color: white; }
.secondary { border: 1px solid #cbd5e1; background: white; color: #334155; }
button:disabled { opacity: .5; }
.wide { width: 100%; }
.add { margin-top: 20px; }
.panel, .fee { margin-top: 12px; padding: 16px; border: 1px solid #e0e7f0; border-radius: 15px; background: white; box-shadow: 0 4px 14px #1c3b6608; }
.panel h2, .list h2 { margin: 0 0 14px; font-size: 17px; }
.panel label { display: block; margin-top: 14px; font-size: 14px; font-weight: 700; }
.panel select, .panel input { box-sizing: border-box; display: block; width: 100%; min-height: 44px; margin-top: 6px; padding: 8px; border: 1px solid #cbd5e1; border-radius: 9px; background: white; font: inherit; }
.actions { margin-top: 14px; }
.actions button { flex: 1; }
.list { margin-top: 24px; }
.month-nav { margin-bottom: 20px; text-transform: capitalize; }
.month-nav button { width: 44px; height: 44px; border: 1px solid #d5deeb; border-radius: 10px; background: white; color: #31517c; font-size: 24px; }
.fee h3 { margin: 0; font-size: 16px; }
.fee-heading { align-items: flex-start; }
.fee-heading p { margin: 5px 0 0; }
.badge { flex-shrink: 0; border-radius: 999px; padding: 5px 8px; font-size: 11px; font-weight: 700; }
.pending { color: #1e50a1; background: #e8f1ff; }
.confirmed { color: #087343; background: #e6f7ed; }
.denied { color: #a55305; background: #fff1dc; }
.due { margin: 12px 0 0; color: #64748b; font-size: 13px; }
.overdue { color: #ba3f32; font-weight: 700; }
.message { margin: 14px 0; padding: 12px; border-radius: 10px; font-size: 14px; }
.error { background: #fff0ef; color: #a12e26; }
.success { background: #e9f8ef; color: #087343; }
</style>
