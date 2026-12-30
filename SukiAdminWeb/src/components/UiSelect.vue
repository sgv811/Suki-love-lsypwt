<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, useId } from 'vue';
import UiIcon from './UiIcon.vue';

const props = defineProps({
  label: { type: String, required: true },
  choices: { type: Array, required: true },
  up: Boolean,
});
const value = defineModel({ type: String, default: '' });
const root = ref(null);
const trigger = ref(null);
const list = ref(null);
const open = ref(false);
const id = useId();
const caption = computed(() => props.choices.find(([key]) => key === value.value)?.[1] || props.label);

function options() {
  return Array.from(list.value?.querySelectorAll('[role="option"]') || []);
}

function show() {
  open.value = true;
  nextTick(() => {
    const buttons = options();
    (buttons.find(button => button.dataset.value === value.value) || buttons[0])?.focus();
  });
}

function close(restoreFocus = false) {
  open.value = false;
  if (restoreFocus) trigger.value?.focus();
}

function pick(key) {
  value.value = key;
  close(true);
}

function toggle() {
  if (open.value) close(true);
  else show();
}

function outside(event) {
  if (open.value && !root.value?.contains(event.target)) close();
}

function focusOut(event) {
  if (open.value && !root.value?.contains(event.relatedTarget)) close();
}

function onKey(event) {
  if (event.key === 'Escape' && open.value) {
    event.preventDefault();
    event.stopPropagation();
    close(true);
    return;
  }
  if (event.key === 'Tab' && open.value) {
    close(true);
    return;
  }
  if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
  event.preventDefault();
  if (!open.value) {
    show();
    return;
  }
  const buttons = options();
  const at = buttons.indexOf(document.activeElement);
  if (!buttons.length) return;
  if (event.key === 'Home') buttons[0].focus();
  if (event.key === 'End') buttons.at(-1).focus();
  if (event.key === 'ArrowDown') buttons[(at + 1) % buttons.length].focus();
  if (event.key === 'ArrowUp') buttons[(at + buttons.length - 1) % buttons.length].focus();
}

onMounted(() => document.addEventListener('pointerdown', outside));
onUnmounted(() => document.removeEventListener('pointerdown', outside));
</script>

<template>
  <div ref="root" class="dropdown" :class="{ up }" @keydown="onKey" @focusout="focusOut">
    <button ref="trigger" type="button" class="select-trigger" aria-haspopup="listbox"
            :aria-label="label + '：' + caption" :aria-controls="id" :aria-expanded="open" @click="toggle">
      <span>{{ caption }}</span><UiIcon name="down" />
    </button>
    <Transition name="select-reveal">
      <div v-show="open" :id="id" ref="list" class="select-options" role="listbox" :aria-label="label" :inert="!open">
        <button v-for="[key, text] in choices" :key="key" type="button" tabindex="-1" class="select-option"
                role="option" :data-value="key" :aria-selected="key === value" @click="pick(key)">{{ text }}</button>
      </div>
    </Transition>
  </div>
</template>
