<script setup>
import { ref, watch } from 'vue';
import UiIcon from './UiIcon.vue';

const props = defineProps({ url: String });
const failed = ref(false);
watch(() => props.url, () => { failed.value = false; });
</script>

<template>
  <span class="avatar" aria-hidden="true">
    <img v-if="url && !failed" :src="url" alt="" decoding="async" @error="failed = true">
    <UiIcon v-else name="person" />
  </span>
</template>
