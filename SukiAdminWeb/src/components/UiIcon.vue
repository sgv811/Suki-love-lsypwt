<script setup>
defineProps({ name: { type: String, required: true } });

const icons = {
  overview:'<rect x="3.5" y="4" width="17" height="16" rx="2.5"/><path d="M7.5 15.5v-3m4.5 3V8.5m4.5 7V11"/>',
  users:'<circle cx="9.5" cy="8" r="3"/><path d="M4 19v-1.5a4 4 0 0 1 4-4h3a4 4 0 0 1 4 4V19m1-13.9a3 3 0 0 1 0 5.8m1 2.7a4 4 0 0 1 3 3.9V19"/>',
  couples:'<path d="M12 19.5 5.3 13a4.5 4.5 0 0 1 6.4-6.4l.3.4.3-.4a4.5 4.5 0 0 1 6.4 6.4Z"/>',
  journals:'<rect x="5.5" y="3.5" width="13" height="17" rx="2"/><path d="M9 3.5v17m3-12h3.5M12 12h3.5"/>',
  albums:'<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><circle cx="9" cy="9.5" r="1.5"/><path d="m6 18.5 4-4 2 2 4-4 4 4"/>',
  media:'<rect x="3.5" y="5" width="17" height="14" rx="2.5"/><path d="M10 9v6l5-3Z"/>',
  admins:'<rect x="3.5" y="6" width="17" height="14" rx="2.5"/><path d="M9 6V3.5h6V6m-9 11a3.3 3.3 0 0 1 6.6 0m2.4-5h3m-3 4h3"/><circle cx="9.3" cy="12" r="1.5"/>',
  appUpdates:'<path d="M12 15V4m-4 4 4-4 4 4m-11 6v4a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-4"/>',
  sessions:'<circle cx="12" cy="12" r="8"/><path d="M12 7.5V12l3 2"/>',
  points:'<circle cx="12" cy="12" r="8"/><path d="m12 7.5 1.3 3.2 3.2 1.3-3.2 1.3-1.3 3.2-1.3-3.2-3.2-1.3 3.2-1.3Z"/>',
  serverStatus:'<rect x="3.5" y="5" width="17" height="6" rx="2"/><rect x="3.5" y="13" width="17" height="6" rx="2"/><path d="M7.5 8h.01m0 8h.01m5-8h4m-4 8h4"/>',
  panel:'<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><path d="M9 4.5v15m7-10-2.5 2.5L16 14.5"/>',
  person:'<circle cx="12" cy="8.5" r="3"/><path d="M5.5 20v-1.5a4 4 0 0 1 4-4h5a4 4 0 0 1 4 4V20"/>',
  search:'<circle cx="10.8" cy="10.8" r="5.8"/><path d="m15 15 4 4"/>',
  right:'<path d="m9 6 6 6-6 6"/>',
  left:'<path d="m15 6-6 6 6 6"/>',
  down:'<path d="m6 9 6 6 6-6"/>',
  arrow:'<path d="M6 12h12m-5-5 5 5-5 5"/>',
  play:'<path d="M9 5.5v13l10-6.5Z" fill="currentColor" stroke="none"/>',
  close:'<path d="m6 6 12 12M18 6 6 18"/>'
};
</script>

<template>
  <svg class="icon" viewBox="0 0 24 24" aria-hidden="true" v-html="icons[name]"></svg>
</template>
