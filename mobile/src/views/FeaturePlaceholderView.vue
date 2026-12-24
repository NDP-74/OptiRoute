<script setup lang="ts">
import { RouterLink } from 'vue-router'

withDefaults(defineProps<{
  title: string
  backName?: string
  backLabel?: string
}>(), {
  backName: 'driver-home',
  backLabel: 'Accueil',
})
</script>

<template>
  <main class="page">
    <div class="content">
      <RouterLink :to="{ name: backName }" class="back">
        <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
          stroke-linecap="round" stroke-linejoin="round">
          <path d="M15 5l-7 7 7 7" />
        </svg>
        {{ backLabel }}
      </RouterLink>
      <section class="placeholder" aria-labelledby="page-title">
        <span class="icon" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"
            stroke-linecap="round" stroke-linejoin="round">
            <path d="M12 6v6l4 2" />
            <circle cx="12" cy="12" r="9" />
          </svg>
        </span>
        <h1 id="page-title">{{ title }}</h1>
        <p>Cette fonctionnalité sera disponible prochainement.</p>
      </section>
    </div>
  </main>
</template>

<style scoped>
.page {
  min-height: 100vh;
  min-height: 100dvh;
  padding: max(20px, env(safe-area-inset-top)) max(20px, env(safe-area-inset-right))
    max(24px, env(safe-area-inset-bottom)) max(20px, env(safe-area-inset-left));
  background: #f5f7fb;
}

.content {
  max-width: 560px;
  margin: 0 auto;
}

.back {
  min-height: 44px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: #315a9c;
  font-size: 14px;
  font-weight: 700;
  text-decoration: none;
}

.back svg {
  width: 20px;
  height: 20px;
}

.back:focus-visible {
  outline: 3px solid #70a5ff;
  outline-offset: 3px;
}

.placeholder {
  margin-top: 44px;
  padding: 36px 24px;
  border: 1px solid #e8edf5;
  border-radius: 20px;
  background: #fff;
  text-align: center;
}

.icon {
  width: 54px;
  height: 54px;
  display: inline-grid;
  place-items: center;
  border-radius: 16px;
  background: #eaf2ff;
  color: #2a66ce;
}

.icon svg {
  width: 27px;
  height: 27px;
}

h1 {
  margin: 19px 0 8px;
  color: #1d2b42;
  font-size: 22px;
}

p {
  margin: 0;
  color: #748197;
  font-size: 14px;
  line-height: 1.5;
}
</style>
