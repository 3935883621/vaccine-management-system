<script setup>
import { onMounted, onUnmounted } from 'vue'
import { useDemoClockStore } from './stores/demoClock'
const clock = useDemoClockStore()
onMounted(() => clock.start())
onUnmounted(() => clock.stop())
</script>
<template>
  <router-view />
</template>
