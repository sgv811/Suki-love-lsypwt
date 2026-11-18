import { computed, ref, watch } from 'vue'
import { adminApi } from '../api/admin'

export function usePagedTable(tableName) {
  const data = ref(null)
  const page = ref(1)
  const pageSize = ref(20)
  const loading = ref(false)
  const error = ref('')
  const pageCount = computed(() => Math.max(1, Math.ceil((data.value?.total || 0) / pageSize.value)))
  let requestId = 0

  async function load() {
    const id = ++requestId
    loading.value = true
    error.value = ''
    try {
      const result = await adminApi.getTable(tableName, { page: page.value, size: pageSize.value })
      if (id !== requestId) return
      data.value = result
      if (page.value > pageCount.value) page.value = pageCount.value
    } catch (cause) {
      if (id === requestId) error.value = cause.message
    } finally {
      if (id === requestId) loading.value = false
    }
  }

  watch([page, pageSize], load, { immediate: true })
  function setPageSize(value) { pageSize.value = Number(value); page.value = 1 }
  return { data, page, pageSize, pageCount, loading, error, load, setPageSize }
}
