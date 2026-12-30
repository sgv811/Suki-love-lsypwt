<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { api } from '../api.js';
import { previewLinks, videoLink } from '../media.js';
import DiaryVideoCard from '../components/DiaryVideoCard.vue';
import UiIcon from '../components/UiIcon.vue';
import UiSelect from '../components/UiSelect.vue';

const space = defineModel('space', { type: String, default: '' });
const month = defineModel('month', { type: String, default: '' });
const date = defineModel('date', { type: String, default: '' });
const spaceInput = ref('');
const spaces = ref([]);
const monthDays = ref([]);
const day = ref(null);
const settings = ref(null);
const covers = ref({});
const calendarCovers = ref({});
const loading = ref(false);
const dayLoading = ref(false);
const notice = ref('');
const playing = ref(null);
const playbackError = ref(null);
const slotRail = ref(null);
const dayView = ref('slot');
const selectedSlot = ref(null);
const weekdays = ['一', '二', '三', '四', '五', '六', '日'];
const moods = {
  Love: '心动', Happy: '开心', Sad: '伤心', Calm: '平静',
  Irritated: '烦躁', Tired: '心累', Angry: '生气', Excited: '兴奋',
};
const spaceRequest = new AbortController();
let monthRequest;
let dayRequest;
let settingsRequest;
let coverRequest;
let playbackRequest;

function monthText(value) {
  return value.getFullYear() + '-' + String(value.getMonth() + 1).padStart(2, '0');
}

const spaceChoices = computed(() => {
  const ids = new Set(spaces.value.map(row => String(row.coupleId)));
  if (space.value && !ids.has(space.value)) return [['', '情侣空间'], [space.value, '空间 ' + space.value],
    ...Array.from(ids, id => [id, '空间 ' + id])];
  return [['', '情侣空间'], ...Array.from(ids, id => [id, '空间 ' + id])];
});
const dayEntries = computed(() => day.value ? [...day.value.timeline.entries, ...day.value.legacy] : []);
const members = computed(() => {
  const roster = day.value?.members ?? [];
  const knownSpace = spaces.value.find(row => String(row.coupleId) === space.value);
  const records = new Map(dayEntries.value.map(entry => [String(entry.userId), entry.nickname]));
  const ids = [1, 2].map(slot => roster.find(member => member.slot === slot)?.userId
    ?? (slot === 1 ? knownSpace?.firstMember : knownSpace?.secondMember));
  const spare = [...records.keys()].filter(id => !ids.some(known => String(known) === id))
    .sort((left, right) => left.length - right.length || left.localeCompare(right));
  return ids.map((id, index) => {
    const memberId = id == null ? spare.shift() : String(id);
    const name = roster.find(member => member.slot === index + 1)?.nickname || records.get(memberId);
    return { slot: index + 1, userId: memberId, name: name || (index === 0 ? '成员一' : '成员二') };
  });
});
const groups = computed(() => {
  if (!day.value) return [];
  const { timeline, legacy } = day.value;
  const result = timeline.slots.map(slot => ({
    key: slot.index, title: slot.label, range: slot.range,
    entries: timeline.entries.filter(entry => entry.slot === slot.index),
  }));
  if (legacy.length) result.push({ key: 'legacy', title: '原每日记录', entries: legacy });
  return result;
});
const activeGroup = computed(() => {
  const items = groups.value;
  const requested = selectedSlot.value ?? (settings.value?.logDate === date.value ? settings.value.currentSlot : null);
  return items.find(group => group.key === requested) || items.find(group => group.entries.length) || items[0];
});
const visibleGroups = computed(() => dayView.value === 'all'
  ? groups.value.filter(group => group.entries.length)
  : activeGroup.value ? [activeGroup.value] : []);
const captureFormatter = computed(() => new Intl.DateTimeFormat('zh-CN', {
  timeZone: day.value?.timeline.timeZone || 'Asia/Shanghai',
  month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
}));
const pendingTime = computed(() => {
  const pending = settings.value?.pending;
  if (!pending) return '';
  if (!pending.effectiveAt) return pending.effectiveDate;
  return new Intl.DateTimeFormat('sv-SE', {
    timeZone: settings.value.timeZone,
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).format(new Date(pending.effectiveAt));
});
const dayRule = computed(() => {
  const timeline = day.value?.timeline;
  if (!timeline) return '';
  const mixed = timeline.slots.some(slot => slot.mode && slot.mode !== timeline.mode);
  if (mixed) return '切换日含两种节点，视频按拍摄时生效的规则归档';
  if (timeline.mode === 'PERIODS' && timeline.slots.some(slot => slot.label === '深夜' && slot.range === '22:00–23:59')) {
    return '按六个时段记录 · 次日 00:00 切换，本日深夜截至 23:59';
  }
  return timeline.mode === 'PERIODS' ? '06:00 至次日 05:59 · 按六个时段记录'
    : timeline.layoutVersion >= 2 ? '当天 00:00 至次日 00:00 · 每小时一个时间点'
      : '06:00 至次日 05:59 · 每小时一个时间点';
});
const recorded = computed(() => new Map(monthDays.value.map(entry => [entry.date, entry])));
const calendar = computed(() => {
  const [year, number] = month.value.split('-').map(Number);
  if (!year || !number) return [];
  const offset = (new Date(year, number - 1, 1).getDay() + 6) % 7;
  const days = new Date(year, number, 0).getDate();
  return Array.from({ length: offset + days }, (_, index) => {
    const day = index - offset + 1;
    return day > 0 ? { day, value: month.value + '-' + String(day).padStart(2, '0') } : null;
  });
});

function setMonth(value) {
  if (/^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(value)) month.value = value;
}

function moveMonth(amount) {
  const [year, number] = month.value.split('-').map(Number);
  setMonth(monthText(new Date(year, number - 1 + amount, 1)));
}

function chooseSpace(id) {
  space.value = id;
  spaceInput.value = id;
}

function submitSpace() {
  const raw = spaceInput.value.replace(/^0+/, '');
  if (!/^\d{1,19}$/.test(raw) || (raw.length === 19 && raw > '9223372036854775807')) {
    notice.value = '请输入有效的情侣空间 ID。';
    return;
  }
  chooseSpace(raw);
}

function stopPlayback() {
  playbackRequest?.abort();
  playbackRequest = undefined;
  playing.value = null;
}

function chooseSlot(key) {
  selectedSlot.value = key;
  dayView.value = 'slot';
}

async function loadMonth(id, period) {
  monthRequest?.abort();
  stopPlayback();
  playbackError.value = null;
  monthDays.value = [];
  calendarCovers.value = {};
  dayRequest?.abort();
  day.value = null;
  dayLoading.value = false;
  notice.value = '';
  if (!id || !period) {
    loading.value = false;
    return;
  }
  const previous = date.value;
  date.value = '';
  const request = new AbortController();
  monthRequest = request;
  loading.value = true;
  const params = new URLSearchParams({ coupleId: id, month: period });
  try {
    const rows = await api('diary/calendar?' + params, request.signal);
    if (request.signal.aborted) return;
    monthDays.value = rows;
    date.value = previous.startsWith(period) ? previous : rows[0]?.date || period + '-01';
    const refs = rows.filter(row => row.coverId).map(row => ({ type: 'VIDEO', id: row.coverId }));
    if (refs.length) previewLinks(refs, request.signal).then(result => {
      if (!request.signal.aborted) calendarCovers.value = result;
    }).catch(() => {});
  } catch (error) {
    if (!request.signal.aborted) notice.value = error.message || '日记加载失败。';
  } finally {
    if (monthRequest === request && !request.signal.aborted) loading.value = false;
  }
}

async function loadDay(id, selected) {
  dayRequest?.abort();
  stopPlayback();
  playbackError.value = null;
  day.value = null;
  selectedSlot.value = null;
  dayView.value = 'slot';
  dayLoading.value = Boolean(id && selected);
  if (!dayLoading.value) return;
  notice.value = '';
  const request = new AbortController();
  dayRequest = request;
  try {
    const data = await api('diary/day?' + new URLSearchParams({ coupleId: id, date: selected }), request.signal);
    if (!request.signal.aborted) day.value = data;
  } catch (error) {
    if (!request.signal.aborted) notice.value = error.message || '日记加载失败。';
  } finally {
    if (dayRequest === request && !request.signal.aborted) dayLoading.value = false;
  }
}

async function loadSettings(id) {
  settingsRequest?.abort();
  settings.value = null;
  if (!id) return;
  const request = new AbortController();
  settingsRequest = request;
  try {
    const data = await api('diary/timeline?' + new URLSearchParams({ coupleId: id }), request.signal);
    if (!request.signal.aborted) settings.value = data;
  } catch {
    // Existing records remain available when settings cannot be loaded.
  }
}

function modeLabel(mode) {
  return mode === 'PERIODS' ? '时间段' : '24 小时';
}

function captureTime(entry) {
  return entry?.capturedAt ? captureFormatter.value.format(new Date(entry.capturedAt)) : '';
}

function entriesFor(group) {
  const cards = members.value.map(member => ({
    key: group.key + ':' + member.slot,
    name: member.name,
    entry: group.entries.find(entry => String(entry.userId) === member.userId) || null,
  }));
  const unmatched = group.entries.filter(entry => !cards.some(card => card.entry === entry));
  for (const card of cards) {
    if (card.entry || !unmatched.length) continue;
    card.entry = unmatched.shift();
    card.name = card.entry.nickname || '用户 ' + card.entry.userId;
  }
  return cards;
}

async function loadCovers(rows) {
  coverRequest?.abort();
  covers.value = {};
  const ids = new Set(rows.filter(entry => entry.videoReady && entry.hasThumbnail).map(entry => entry.mediaId));
  const refs = [...ids].slice(0, 50).map(id => ({ type: 'VIDEO', id }));
  if (!refs.length) return;
  const request = new AbortController();
  coverRequest = request;
  try {
    const result = await previewLinks(refs, request.signal);
    if (!request.signal.aborted) covers.value = result;
  } catch {
    // A missing poster leaves the play action available.
  }
}

async function play(id, key) {
  stopPlayback();
  playbackError.value = null;
  const request = new AbortController();
  playbackRequest = request;
  playing.value = { key, url: '' };
  try {
    const link = await videoLink(id, request.signal);
    if (request.signal.aborted) return;
    playing.value = { key, url: link.url };
  } catch (error) {
    if (!request.signal.aborted) {
      stopPlayback();
      playbackError.value = { key, message: error.message || '视频暂不可用。' };
    }
  }
}

function playbackFailed(key) {
  if (playing.value?.key !== key) return;
  stopPlayback();
  playbackError.value = { key, message: '视频无法播放，请重试。' };
}

watch(space, id => { spaceInput.value = id; }, { immediate: true });
watch([space, month], ([id, period]) => loadMonth(id, period), { immediate: true });
watch(date, selected => loadDay(space.value, selected));
watch(space, loadSettings, { immediate: true });
watch(dayEntries, loadCovers);
watch([dayView, () => activeGroup.value?.key], async () => {
  stopPlayback();
  playbackError.value = null;
  await nextTick();
  const rail = slotRail.value;
  const chip = rail?.querySelector('[aria-pressed="true"]');
  if (chip && (chip.offsetLeft < rail.scrollLeft
      || chip.offsetLeft + chip.offsetWidth > rail.scrollLeft + rail.clientWidth)) {
    rail.scrollLeft = chip.offsetLeft - 4;
  }
});

onMounted(async () => {
  if (!month.value) month.value = monthText(new Date());
  try {
    const result = await api('records/couples?page=1&size=20', spaceRequest.signal);
    if (spaceRequest.signal.aborted) return;
    spaces.value = result.items;
    if (!space.value && spaces.value.length) chooseSpace(String(spaces.value[0].coupleId));
  } catch (error) {
    if (!spaceRequest.signal.aborted && !space.value) notice.value = error.message || '情侣空间加载失败。';
  }
});
onBeforeUnmount(() => {
  spaceRequest.abort();
  monthRequest?.abort();
  dayRequest?.abort();
  settingsRequest?.abort();
  coverRequest?.abort();
  stopPlayback();
});
</script>

<template>
  <section class="diary-calendar" aria-label="按日查看日记">
    <div class="calendar-card">
      <form class="diary-space-form" @submit.prevent="submitSpace">
        <UiSelect label="情侣空间" :choices="spaceChoices" :model-value="space" @update:model-value="chooseSpace" />
        <label class="field">
          <input v-model.trim="spaceInput" inputmode="numeric" maxlength="19" placeholder="空间 ID" aria-label="情侣空间 ID">
        </label>
        <button type="submit" class="icon-button" aria-label="按空间 ID 查看"><UiIcon name="search" /></button>
      </form>
      <div class="diary-month-bar">
        <button type="button" class="icon-button" aria-label="上个月" @click="moveMonth(-1)"><UiIcon name="left" /></button>
        <input type="month" min="1000-01" max="9999-12" aria-label="日记月份" :value="month"
               @change="setMonth($event.target.value)">
        <button type="button" class="icon-button" aria-label="下个月" @click="moveMonth(1)"><UiIcon name="right" /></button>
      </div>
      <div class="diary-grid">
        <span v-for="day in weekdays" :key="day" class="diary-weekday">周{{ day }}</span>
        <template v-for="(cell, index) in calendar" :key="cell?.value || 'blank-' + index">
          <span v-if="!cell"></span>
          <button v-else type="button" class="diary-date" :class="{ recorded: recorded.has(cell.value) }"
                  :disabled="!space || loading" :aria-pressed="date === cell.value"
                  :aria-label="cell.value + '，' + (recorded.get(cell.value)?.total || 0) + ' 条日记'" @click="date = cell.value">
            <img v-if="calendarCovers['VIDEO:' + recorded.get(cell.value)?.coverId]?.url"
                 :src="calendarCovers['VIDEO:' + recorded.get(cell.value).coverId].url"
                 alt="" loading="lazy" referrerpolicy="no-referrer">
            {{ cell.day }}
            <small v-if="recorded.has(cell.value)">{{ recorded.get(cell.value).total }}</small>
          </button>
        </template>
      </div>
    </div>
    <div class="diary-day-panel">
      <h2>{{ date || '每日视频' }}</h2>
      <p v-if="settings" class="diary-message">
        当前模式 {{ modeLabel(settings.mode) }}
        <template v-if="settings.pending"> · {{ pendingTime }} 切换为 {{ modeLabel(settings.pending.mode) }}</template>
        · {{ settings.timeZone }}
      </p>
      <div v-if="day" class="diary-day-summary">
        <p><strong>当天 {{ modeLabel(day.timeline.mode) }}</strong> · {{ day.timeline.slots.length }} 个时间点 · {{ dayEntries.length }} 条视频</p>
        <p class="diary-message">{{ dayRule }}</p>
        <div class="diary-day-views" role="group" aria-label="当天查看方式">
          <button type="button" :aria-pressed="dayView === 'slot'" @click="dayView = 'slot'">按时间点查看</button>
          <button type="button" :aria-pressed="dayView === 'all'" @click="dayView = 'all'">当天全部</button>
        </div>
        <div ref="slotRail" class="diary-slot-rail" aria-label="当天时间线">
          <button v-for="group in groups" :key="group.key" type="button"
                  :class="{ occupied: group.entries.length }"
                  :aria-pressed="dayView === 'slot' && activeGroup?.key === group.key"
                  :title="group.range || group.title"
                  :aria-label="group.title + '，' + group.entries.length + ' 条视频'" @click="chooseSlot(group.key)">
            {{ group.title }}
          </button>
        </div>
      </div>
      <p v-if="notice || loading || dayLoading || !day || !visibleGroups.length" class="diary-message" role="status">
        {{ notice || (loading || dayLoading ? '正在加载日记…' : !space ? '请选择情侣空间。'
          : date ? '这一天还没有日记记录。' : '本月还没有日记记录。') }}
      </p>
      <section v-for="group in visibleGroups" :key="group.key" class="diary-slot">
        <h3>{{ group.title }} <small v-if="group.range">{{ group.range }}</small></h3>
        <div class="diary-entries">
          <DiaryVideoCard v-for="card in entriesFor(group)" :key="card.key"
                          :name="card.name" :entry="card.entry" :captured="captureTime(card.entry)"
                          :mood="moods[card.entry?.mood] || card.entry?.mood"
                          :cover="covers['VIDEO:' + card.entry?.mediaId]?.url"
                          :requested="playing?.key === card.key"
                          :url="playing?.key === card.key ? playing.url : ''"
                          :error="playbackError?.key === card.key ? playbackError.message : ''"
                          @play="play(card.entry.mediaId, card.key)" @failed="playbackFailed(card.key)"
                          @cover-failed="delete covers['VIDEO:' + card.entry.mediaId]" />
        </div>
      </section>
    </div>
  </section>
</template>
