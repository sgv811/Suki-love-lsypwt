<script setup>
import TableData from '../TableData.vue'
defineProps({ csrfToken: String })
</script>
<template><section class="media-page"><TableData table="suki_media" :csrf-token="csrfToken" /></section></template>
