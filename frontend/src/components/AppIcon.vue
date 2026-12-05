<template>
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name] || paths.vaccine" />
  </svg>
</template>

<script setup>
defineProps({ name: { type: String, default: 'vaccine' } })
const paths = {
  vaccine: 'M9 3h6v6h6v6h-6v6H9v-6H3V9h6z',
  query: 'M21 21l-5-5M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0',
  appointments: 'M8 2v4m8-4v4M3 10h18M5 4h14a2 2 0 0 1 2 2v14H3V6a2 2 0 0 1 2-2m3 11 3 3 5-5',
  records: 'M8 3H5v18h14V3h-3M8 2h8v4H8zM7 11h10M7 15h10M7 18h6',
  alerts: 'M12 3 2 21h20L12 3zm0 6v5m0 3v1',
  shifts: 'M12 8v5l3 2M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0',
  nurses: 'M16 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0M4 21v-3a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v3M15 17h4m-2-2v4',
  supplies: 'm3 7 9-5 9 5v10l-9 5-9-5V7zm0 0 9 5 9-5M12 12v10M7 4.8l9 5',
  batches: 'M4 3h16v18H4zM8 7h8M8 12h8M8 17h5',
  institutions: 'M5 21V3h14v18M2 21h20M9 7h1m4 0h1m-6 4h1m4 0h1M10 21v-6h4v6',
  manufacturers: 'M3 21V10l6 3V7l6 3V3h6v18H3zm4-4h1m4 0h1m4 0h1',
  menu: 'M4 6h16M4 12h16M4 18h16',
  arrow: 'm9 5 7 7-7 7',
}
</script>
