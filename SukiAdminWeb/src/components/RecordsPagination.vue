<script setup>
import { computed, ref } from 'vue';
import UiIcon from './UiIcon.vue';
import UiSelect from './UiSelect.vue';

const props = defineProps({
  page: { type: Number, required: true },
  size: { type: Number, required: true },
  total: { type: Number, required: true },
  loading: Boolean,
  error: Boolean,
  compact: Boolean,
});
const emit = defineEmits(['change']);
const sizes = [20, 50].map(n => [String(n), n + ' 条 / 页']);
const last = computed(() => Math.max(1, Math.ceil(props.total / props.size)));
const jump = ref('');
const range = computed(() => {
  if (props.loading) return '加载中…';
  if (props.error) return '加载失败';
  if (!props.total) return '共 0 条记录';
  const start = (props.page - 1) * props.size;
  return '显示 ' + (start + 1) + '–' + Math.min(start + props.size, props.total) + ' 条，共 ' + props.total + ' 条';
});
const numbers = computed(() => {
  if (last.value <= 5) return Array.from({ length: last.value }, (_, index) => index + 1);
  const start = Math.min(Math.max(2, props.page - 1), last.value - 3);
  return [1, start, start + 1, start + 2, last.value];
});

function go(page) {
  if (!props.loading && Number.isInteger(page) && page >= 1 && page <= last.value && page !== props.page) {
    jump.value = '';
    emit('change', page, props.size);
  }
}
</script>

<template>
  <footer class="pagination">
    <span class="page-range" aria-live="polite">{{ range }}</span>
    <nav class="paging" aria-label="表格分页">
      <UiSelect v-if="!compact" label="每页条数" :choices="sizes" :model-value="String(size)" up
                @update:model-value="value => emit('change', 1, Number(value))" />
      <button type="button" class="icon-button" aria-label="上一页" :disabled="page <= 1 || loading" @click="go(page - 1)">
        <UiIcon name="left" />
      </button>
      <span v-if="compact" aria-current="page">{{ page }} / {{ last }}</span>
      <template v-else>
        <template v-for="(number, index) in numbers" :key="number">
          <span v-if="index > 0 && number - numbers[index - 1] > 1" class="ellipsis">…</span>
          <button type="button" class="page-button" :aria-label="'第 ' + number + ' 页'"
                  :aria-current="number === page ? 'page' : undefined" :disabled="loading" @click="go(number)">
            {{ number }}
          </button>
        </template>
      </template>
      <button type="button" class="icon-button" aria-label="下一页" :disabled="page >= last || loading" @click="go(page + 1)">
        <UiIcon name="right" />
      </button>
      <form v-if="!compact && last > 5" class="page-jump" @submit.prevent="go(Number(jump))">
        <input v-model="jump" type="number" inputmode="numeric" required min="1" :max="last" :disabled="loading" aria-label="跳转页码">
        <button type="submit" class="text-button" :disabled="loading">跳转</button>
      </form>
    </nav>
  </footer>
</template>
