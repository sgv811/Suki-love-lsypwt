<script setup>
import { computed } from 'vue';
import { formatBytes } from '../format.js';
import AccountAvatar from './AccountAvatar.vue';

const props = defineProps({
  column: { type: Object, required: true },
  value: [String, Number],
  avatarUrl: String,
});
const good = new Set(['已绑定', '可用', '启用', '有效']);
const pending = new Set(['待绑定', '待上传', '缩略图待生成', '待清理']);
const dateTime = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'UTC', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
});
const text = computed(() => {
  const { column, value } = props;
  if (value == null || value === '') return '—';
  if (column.values) return column.values[value] || String(value);
  if (column.type === 'signed') return Number(value) > 0 ? '+' + value : String(value);
  if (column.type === 'duration') return (Number(value) / 1000).toLocaleString('zh-CN') + ' 秒';
  if (column.type === 'epochSeconds') return dateTime.format(new Date(Number(value) * 1000));
  if (column.type === 'bytes') return formatBytes(value);
  if (column.type === 'time') {
    const utc = typeof value === 'string' && /^\d{4}-\d\d-\d\d[ T][\d:.]+$/.test(value)
      ? value.replace(' ', 'T') + 'Z' : value;
    const date = new Date(utc);
    return Number.isNaN(date.valueOf()) ? String(value) : dateTime.format(date);
  }
  return String(value);
});
</script>

<template>
  <span v-if="column.type === 'account'" class="account primary-cell">
    <AccountAvatar :url="avatarUrl" /><span>{{ text }}</span>
  </span>
  <span v-else-if="column.type === 'role'" class="role" :class="{ admin: value === 'ADMIN' }">{{ text }}</span>
  <span v-else-if="column.type === 'status'" class="status" :class="{ good: good.has(text), attention: pending.has(text) }">
    {{ text }}
  </span>
  <template v-else>{{ text }}</template>
</template>
