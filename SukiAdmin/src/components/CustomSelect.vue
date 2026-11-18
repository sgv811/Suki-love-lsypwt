<script setup>
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'

const props = defineProps({
  modelValue: { type: [String, Number, Boolean], default: '' },
  options: { type: Array, required: true },
  label: { type: String, default: '选项' },
  placeholder: { type: String, default: '请选择' },
})
const emit = defineEmits(['update:modelValue', 'change'])
const root = ref(null)
const trigger = ref(null)
const open = ref(false)
const activeIndex = ref(0)
const menuPosition = ref({ top: '0px', left: '0px', width: '0px', maxHeight: '240px' })
const placement = ref('bottom')
const instanceId = useId()
const selected = computed(() => props.options.find(option => option.value === props.modelValue))
const listboxId = `custom-select-${instanceId}`
const activeId = index => `${listboxId}-option-${index}`

function positionMenu() {
  const rect = trigger.value?.getBoundingClientRect()
  if (!rect) return
  const desiredHeight = Math.min(props.options.length * 44 + 10, 240)
  const below = window.innerHeight - rect.bottom
  const above = rect.top
  const placeAbove = below < desiredHeight + 8 && above > below
  placement.value = placeAbove ? 'top' : 'bottom'
  const available = placeAbove ? above - 10 : below - 10
  const height = Math.max(80, Math.min(desiredHeight, available))
  menuPosition.value = {
    top: `${placeAbove ? Math.max(8, rect.top - height - 5) : rect.bottom + 5}px`,
    left: `${Math.max(8, Math.min(rect.left, window.innerWidth - rect.width - 8))}px`,
    width: `${rect.width}px`,
    maxHeight: `${height}px`,
  }
}
function setOpen(value) {
  open.value = value
  if (value) {
    activeIndex.value = Math.max(0, props.options.findIndex(option => option.value === props.modelValue))
    requestAnimationFrame(positionMenu)
  }
}
function choose(option) {
  if (option.disabled) return
  emit('update:modelValue', option.value)
  emit('change', option.value)
  setOpen(false)
  trigger.value?.focus()
}
function moveActive(delta) {
  if (!props.options.length) return
  let index = activeIndex.value
  for (let attempts = 0; attempts < props.options.length; attempts++) {
    index = (index + delta + props.options.length) % props.options.length
    if (!props.options[index].disabled) { activeIndex.value = index; break }
  }
}
function onKeydown(event) {
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault()
    if (!open.value) setOpen(true)
    else moveActive(event.key === 'ArrowDown' ? 1 : -1)
  } else if (event.key === 'Home' && open.value) { event.preventDefault(); activeIndex.value = 0 }
  else if (event.key === 'End' && open.value) { event.preventDefault(); activeIndex.value = props.options.length - 1 }
  else if ((event.key === 'Enter' || event.key === ' ') && open.value) { event.preventDefault(); choose(props.options[activeIndex.value]) }
  else if (event.key === 'Escape' && open.value) { event.preventDefault(); setOpen(false) }
}
function onPointerDown(event) {
  if (!root.value?.contains(event.target)) setOpen(false)
}
function onScroll(event) { if (open.value && !root.value?.contains(event.target)) setOpen(false) }
function onResize() { if (open.value) positionMenu() }
document.addEventListener('pointerdown', onPointerDown)
onMounted(() => {
  document.addEventListener('scroll', onScroll, true)
  window.addEventListener('resize', onResize)
})
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onPointerDown)
  document.removeEventListener('scroll', onScroll, true)
  window.removeEventListener('resize', onResize)
})
</script>

<template>
  <div ref="root" class="custom-select">
    <button ref="trigger" type="button" class="custom-select-trigger" role="combobox" aria-haspopup="listbox"
      :aria-label="label" :aria-expanded="open" :aria-controls="listboxId" :aria-activedescendant="open ? activeId(activeIndex) : undefined"
      @click="setOpen(!open)" @keydown="onKeydown">
      <span :class="{ 'custom-select-placeholder': !selected }">{{ selected?.label || placeholder }}</span><span class="custom-select-chevron" aria-hidden="true"></span>
    </button>
    <div v-if="open" :id="listboxId" class="custom-select-menu" :class="`opens-${placement}`" :style="menuPosition" role="listbox" :aria-label="label">
      <button v-for="(option, index) in options" :id="activeId(index)" :key="String(option.value)" type="button"
        role="option" class="custom-select-option" :class="{ active: index === activeIndex, selected: option.value === modelValue }"
        :aria-selected="option.value === modelValue" :disabled="option.disabled" @mouseenter="activeIndex = index" @click="choose(option)">
        <span>{{ option.label }}</span><span v-if="option.value === modelValue" class="custom-select-check" aria-hidden="true">✓</span>
      </button>
    </div>
  </div>
</template>
