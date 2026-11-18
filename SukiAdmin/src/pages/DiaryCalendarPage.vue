<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { adminApi } from '../api/admin'
import TableData from '../TableData.vue'
import CustomSelect from '../components/CustomSelect.vue'

defineProps({ csrfToken: String })

const couples = ref([])
const coupleId = ref('')
const localNow = new Date()
const month = ref(`${localNow.getFullYear()}-${String(localNow.getMonth() + 1).padStart(2, '0')}`)
const entries = ref([])
const selectedDate = ref('')
const mode = ref('calendar')
const playingUserId = ref(null)
const error = ref('')
const moods = { Love: '心动', Happy: '开心', Sad: '伤心', Calm: '平静', Irritated: '烦躁', Tired: '心累', Angry: '生气', Excited: '兴奋' }
const days = computed(() => {
  const [year, number] = month.value.split('-').map(Number)
  const first = new Date(year, number - 1, 1)
  const count = new Date(year, number, 0).getDate()
  const offset = (first.getDay() + 6) % 7
  const cells = [...Array(offset).fill(null), ...Array.from({ length: count }, (_, index) => index + 1)]
  return [...cells, ...Array(42 - cells.length).fill(null)]
})
const dayEntries = computed(() => entries.value.filter(entry => entry.logDate === selectedDate.value))
const coupleOptions = computed(() => couples.value.map(couple => ({ value: String(couple.couple_id), label: `情侣空间 ${couple.couple_id}` })))
async function loadCouples() {
  try {
    const result = await adminApi.getCouples()
    couples.value = result.rows
    if (!coupleId.value && couples.value.length) coupleId.value = String(couples.value[0].couple_id)
  } catch (failure) { error.value = failure.message }
}
async function loadMonth() {
  if (!coupleId.value) { entries.value = []; return }
  error.value = ''
  try {
    entries.value = await adminApi.getDiaryMonth(coupleId.value, month.value)
    if (!entries.value.some(entry => entry.logDate === selectedDate.value)) selectedDate.value = entries.value[0]?.logDate || ''
  } catch (failure) { error.value = failure.message; entries.value = [] }
}
function orientPoster(event) {
  const image = event.target
  image.classList.toggle('sideways-thumbnail', image.naturalWidth > image.naturalHeight)
}
function moveMonth(amount) {
  const [year, monthNumber] = month.value.split('-').map(Number)
  const index = year * 12 + monthNumber - 1 + amount
  month.value = `${Math.floor(index / 12)}-${String(index % 12 + 1).padStart(2, '0')}`
}
onMounted(loadCouples)
watch([coupleId, month], loadMonth)
watch(selectedDate, () => { playingUserId.value = null })
</script>

<template>
  <section class="diary-page" :class="{ 'records-mode': mode === 'records' }">
    <div class="tabs diary-tabs" aria-label="日记视图">
      <button class="secondary" :aria-pressed="mode === 'calendar'" @click="mode = 'calendar'">日历</button>
      <button class="secondary" :aria-pressed="mode === 'records'" @click="mode = 'records'">日记记录</button>
    </div>
    <template v-if="mode === 'calendar'">
    <div class="card calendar-card">
      <div class="section-heading">
        <div class="actions"><button class="secondary" @click="moveMonth(-1)">上个月</button><h2>{{ month }}</h2><button class="secondary" @click="moveMonth(1)">下个月</button></div>
        <label>情侣空间<CustomSelect v-model="coupleId" :options="coupleOptions" label="情侣空间" placeholder="请选择情侣空间" /><small>ID 是系统分配的空间编号，用于区分情侣空间。</small></label>
      </div>
      <p v-if="error" class="failure" role="alert">{{ error }}</p>
      <div class="calendar-grid"><strong v-for="name in ['一','二','三','四','五','六','日']" :key="name">周{{ name }}</strong>
        <button v-for="(day, index) in days" :key="index" class="calendar-day" :class="{ blank: !day, selected: day && selectedDate === `${month}-${String(day).padStart(2,'0')}`, recorded: day && entries.some(entry => entry.logDate === `${month}-${String(day).padStart(2,'0')}`) }" :disabled="!day" @click="selectedDate = `${month}-${String(day).padStart(2,'0')}`">
          <span v-if="day">{{ day }}</span><div v-if="day" class="calendar-moods">
            <img v-for="entry in entries.filter(item => item.logDate === `${month}-${String(day).padStart(2,'0')}`)" :key="entry.userId" :src="`/moods/mood_${entry.mood.toLowerCase()}.png`" :alt="moods[entry.mood] || entry.mood" :title="`${entry.nickname} · ${moods[entry.mood] || entry.mood}`">
          </div>
        </button>
      </div>
    </div>
    <section class="card diary-list">
      <div class="section-heading"><div><h2>{{ selectedDate || '选择日期查看日记' }}</h2><p>按情侣空间时区归档 · 视频由 Suki App 拍摄上传</p></div></div>
      <div v-if="dayEntries.length" class="diary-cards">
        <article v-for="entry in dayEntries" :key="entry.userId" class="diary-entry">
          <div class="diary-person"><strong>{{ entry.nickname || `用户 ${entry.userId}` }}</strong>
            <span class="mood"><img :src="`/moods/mood_${entry.mood.toLowerCase()}.png`" :alt="moods[entry.mood] || entry.mood">{{ moods[entry.mood] || entry.mood }}</span>
          </div>
          <p>{{ entry.note || '没有填写文字' }}</p>
          <button v-if="playingUserId !== entry.userId" class="video-poster" :aria-label="`播放 ${entry.nickname} 的日记视频`" @click="playingUserId = entry.userId">
            <img :src="adminApi.getDiaryThumbnailUrl(entry.mediaId)" alt="" class="poster-thumbnail" @load="orientPoster" @error="$event.target.hidden = true">
            <img :src="`/moods/mood_${entry.mood.toLowerCase()}.png`" alt="" class="poster-mood">
            <span class="play-icon" aria-hidden="true">▶</span><small>点击播放日记视频</small>
          </button>
          <video v-else class="diary-video" controls autoplay playsinline preload="none" :src="adminApi.getVideoUrl(entry.mediaId)"></video>
        </article>
      </div>
      <p v-if="selectedDate && !dayEntries.length" class="empty">这一天还没有日记记录</p>
    </section>
    </template>
    <TableData v-else table="suki_log_entry" :csrf-token="csrfToken" />
  </section>
</template>
