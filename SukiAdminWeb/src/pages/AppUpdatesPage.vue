<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { api } from '../api.js';
import RecordsPagination from '../components/RecordsPagination.vue';

const releases = ref([]);
const apk = ref(null);
const fileInput = ref(null);
const versionName = ref('');
const versionCode = ref('');
const customNotes = ref(null);
const notes = computed({
  get: () => customNotes.value ?? (versionName.value && versionCode.value
    ? `版本名称${versionName.value}，内部版本号${versionCode.value}，记录美好生活。`
    : ''),
  set: value => { customNotes.value = value; },
});
const busy = ref(false);
const loaded = ref(false);
const notice = ref(null);
const noticeElement = ref(null);
const confirmation = ref(null);
const noteDialog = ref(null);
const pending = ref(null);
const editing = ref(null);
const transfer = ref(null);
const historyPage = ref(1);
const historySize = ref(20);
const currentHistoryPage = computed(() => Math.min(historyPage.value, Math.max(1, Math.ceil(releases.value.length / historySize.value))));
const historyRows = computed(() => {
  const start = (currentHistoryPage.value - 1) * historySize.value;
  return releases.value.slice(start, start + historySize.value);
});
let uploadMonitor;
let uploadedDraft;
const current = computed(() => releases.value.find(release => release.status === 'PUBLISHED'));
const downloadOrigin = import.meta.env.VITE_SUKI_DOWNLOAD_ORIGIN || window.location.origin;
const downloadUrl = computed(() => current.value
  ? new URL(`/api/v1/app-updates/${encodeURIComponent(current.value.id)}/apk`, downloadOrigin).href
  : '');
const highest = computed(() => Math.max(0, ...releases.value.filter(release => release.publishedAt).map(release => release.versionCode)));
const states = { DRAFT: '草稿', PUBLISHED: '当前发布', SUPERSEDED: '历史版本', WITHDRAWN: '已撤回' };
const size = bytes => `${(bytes / 1048576).toFixed(2)} MiB`;
const stageLabels = {
  PREPARING: '正在申请 OSS 上传地址',
  OSS: '正在直接上传到 OSS',
  SAVING: '后端正在校验 OSS 文件并保存草稿',
};
const percent = computed(() => {
  const progress = transfer.value;
  return progress?.total > 0 ? Math.min(100, Math.floor(progress.loaded * 100 / progress.total)) : null;
});

watch(notice, (value, _, onCleanup) => {
  if (!value) return;
  const element = noticeElement.value;
  if (element?.showPopover && !element.matches(':popover-open')) element.showPopover();
  const timer = setTimeout(() => { notice.value = null; }, 2000);
  onCleanup(() => clearTimeout(timer));
}, { flush: 'post' });

function fillUploadDefaults() {
  const previous = releases.value.reduce((latest, release) =>
    !latest || release.versionCode > latest.versionCode ? release : latest, null);
  if (!previous) return;

  const name = previous.versionName.match(/^(v?(?:\d+\.)*)(\d+)([-+].+)?$/i);
  versionName.value = name
    ? `${name[1]}${String(BigInt(name[2]) + 1n).padStart(name[2].length, '0')}${name[3] ?? ''}`
    : '';
  versionCode.value = previous.versionCode < 2147483647 ? previous.versionCode + 1 : '';
  customNotes.value = null;
}

async function load() {
  releases.value = await api('app-updates');
  if (!loaded.value) fillUploadDefaults();
  loaded.value = true;
}

async function work(action) {
  if (busy.value) return;
  busy.value = true;
  notice.value = null;
  try { await action(); }
  catch (failure) { notice.value = { error: true, text: failure.message || '操作失败，请重试。' }; }
  finally { busy.value = false; }
}

function putApk(upload, file, signal) {
  const url = new URL(upload.url);
  if (url.protocol !== 'https:' || url.username || url.password) throw new Error('OSS 上传地址必须使用 HTTPS。');
  return new Promise((resolve, reject) => {
    if (signal.aborted) return reject(new DOMException('上传已取消', 'AbortError'));
    const xhr = new XMLHttpRequest();
    const abort = () => xhr.abort();
    xhr.open('PUT', url.href);
    Object.entries(upload.headers).forEach(([name, value]) => xhr.setRequestHeader(name, value));
    xhr.upload.addEventListener('progress', event => {
      transfer.value = { stage: 'OSS', loaded: event.loaded, total: file.size };
    });
    xhr.addEventListener('load', () => {
      if (xhr.status >= 200 && xhr.status < 300) resolve();
      else reject(new Error(`OSS 上传失败（HTTP ${xhr.status}），请重新上传。`));
    });
    xhr.addEventListener('error', () => reject(new Error('无法连接 OSS，请检查网络和 OSS 跨域规则。')));
    xhr.addEventListener('abort', () => reject(new DOMException('上传已取消', 'AbortError')));
    xhr.addEventListener('loadend', () => signal.removeEventListener('abort', abort));
    signal.addEventListener('abort', abort, { once: true });
    xhr.send(file);
  });
}

function upload() {
  if (!apk.value) return;
  work(async () => {
    const file = apk.value;
    const metadata = {
      filename: file.name, sizeBytes: file.size, versionName: versionName.value.trim(),
      versionCode: Number(versionCode.value), notes: notes.value.trim(),
    };
    const fingerprint = JSON.stringify(metadata);
    const monitor = uploadMonitor = new AbortController();
    let saved;
    try {
      if (!uploadedDraft || uploadedDraft.file !== file || uploadedDraft.fingerprint !== fingerprint) {
        uploadedDraft = undefined;
        transfer.value = { stage: 'PREPARING', loaded: 0, total: null };
        const upload = await api('app-updates/direct-upload', monitor.signal, metadata);
        transfer.value = { stage: 'OSS', loaded: 0, total: file.size };
        await putApk(upload, file, monitor.signal);
        uploadedDraft = { id: upload.id, file, fingerprint };
      }
      transfer.value = { stage: 'SAVING', loaded: 0, total: null };
      saved = await api(`app-updates/direct-upload/${uploadedDraft.id}/complete`, monitor.signal, {});
      uploadedDraft = undefined;
    } catch (failure) {
      if (failure.status === 404) uploadedDraft = undefined;
      throw failure;
    } finally {
      monitor.abort();
      uploadMonitor = undefined;
      transfer.value = null;
    }
    releases.value = [saved, ...releases.value.filter(release => release.id !== saved.id)];
    historyPage.value = 1;
    apk.value = null;
    fileInput.value.value = '';
    fillUploadDefaults();
    notice.value = { text: `已保存 ${saved.versionName} 草稿。` };
  });
}

function editNotes(release) {
  notice.value = null;
  editing.value = { ...release };
  noteDialog.value.showModal();
}

function saveNotes() {
  const draft = editing.value;
  work(async () => {
    const saved = await api(`app-updates/${draft.id}/notes`, undefined, {notes: draft.notes});
    releases.value = releases.value.map(release => release.id === saved.id ? saved : release);
    noteDialog.value.close();
    notice.value = { text: '已保存更新说明。' };
  });
}

function confirm(release, action) {
  notice.value = null;
  pending.value = {release, action, notes: release.notes};
  confirmation.value.showModal();
}

function changeRelease() {
  const request = pending.value;
  const {release, action} = request;
  work(async () => {
    if (action === 'publish' && !release.notes.trim()) {
      const description = request.notes.trim();
      if (!description) throw new Error('请填写更新说明后再发布。');
      const saved = await api(`app-updates/${release.id}/notes`, undefined, {notes: description});
      releases.value = releases.value.map(item => item.id === saved.id ? saved : item);
      request.release = saved;
    }
    await api(`app-updates/${release.id}/${action}`, undefined, {});
    await load();
    confirmation.value.close();
    notice.value = { text: action === 'publish' ? `已发布 ${release.versionName}。` : `已撤回 ${release.versionName}。` };
  });
}

onMounted(() => work(load));
onUnmounted(() => uploadMonitor?.abort());
</script>

<template>
  <Teleport to="body">
    <div v-if="notice" ref="noticeElement" popover="manual" class="notice update-toast"
         :class="notice.error ? 'notice-error' : 'notice-success'" :role="notice.error ? 'alert' : 'status'">
      {{ notice.text }}
    </div>
  </Teleport>
  <button v-if="!loaded && !busy" class="text-button" type="button" @click="work(load)">重试</button>
  <section v-if="loaded" class="panel update-upload" aria-label="上传新版本">
    <h2>{{ current ? `当前发布 ${current.versionName} (${current.versionCode})` : '当前没有发布版本' }}</h2>
    <div v-if="current" class="update-download">
      <label>下载链接 <input :value="downloadUrl" type="url" readonly @focus="$event.target.select()"></label>
      <a class="text-button" :href="downloadUrl">下载 APK</a>
    </div>
    <div class="update-upload-body">
      <form class="update-form" @submit.prevent="upload">
        <label>APK 文件 <input ref="fileInput" class="apk-file" type="file" accept=".apk,application/vnd.android.package-archive" :disabled="busy" required @change="apk = $event.target.files[0] || null"></label>
        <div class="update-version-fields">
          <label>版本名称 <input v-model.trim="versionName" type="text" maxlength="100" :disabled="busy" required aria-describedby="update-version-hint"></label>
          <label>内部版本号 <input v-model="versionCode" type="number" min="1" max="2147483647" step="1" :disabled="busy" required aria-describedby="update-version-hint"></label>
        </div>
        <p id="update-version-hint" class="update-hint">请核对版本名称和内部版本号是否与 APK 一致。</p>
        <label>更新说明 <textarea v-model="notes" rows="3" maxlength="4000" :disabled="busy"></textarea></label>
        <button class="primary-button" type="submit" :disabled="busy || !apk">{{ transfer ? '上传并保存中…' : busy ? '正在处理…' : '上传并保存草稿' }}</button>
      </form>
      <div v-if="transfer" class="update-progress">
        <div class="update-progress-label">
          <span role="status">{{ stageLabels[transfer.stage] }}</span>
          <span v-if="percent !== null" class="update-progress-percent" aria-hidden="true">{{ percent }}%</span>
        </div>
        <div class="update-progress-track" :class="{ 'is-indeterminate': percent === null }"
             role="progressbar" :aria-label="stageLabels[transfer.stage]" aria-valuemin="0" aria-valuemax="100"
             :aria-valuenow="percent ?? undefined">
          <div class="update-progress-fill" :style="{ '--progress': (percent ?? 0) / 100 }"></div>
        </div>
        <span v-if="percent !== null" class="update-progress-size">{{ size(transfer.loaded) }} / {{ size(transfer.total) }}</span>
      </div>
    </div>
  </section>
  <dialog ref="noteDialog" class="overlay-dialog modal-card update-confirm" aria-labelledby="update-notes-title"
          @close="editing = null" @cancel="busy && $event.preventDefault()">
    <form v-if="editing" class="update-form" @submit.prevent="saveNotes">
      <h2 id="update-notes-title">{{ editing.versionName }} 的更新说明</h2>
      <label>更新说明 <textarea v-model="editing.notes" rows="4" maxlength="4000" :disabled="busy"></textarea></label>
      <div class="update-buttons">
        <button class="text-button" type="button" :disabled="busy" @click="noteDialog.close()">取消</button>
        <button class="primary-button" type="submit" :disabled="busy">保存说明</button>
      </div>
    </form>
  </dialog>
  <section v-if="loaded" class="panel update-upload" aria-label="版本记录">
    <h2>版本记录</h2>
    <p v-if="!releases.length">还没有上传过 APK。</p>
    <div v-else class="table-scroll">
      <table>
        <thead><tr><th>显示版本</th><th>内部版本号</th><th>包名</th><th>最低 API</th><th>大小</th><th>上传时间（UTC）</th><th>状态</th><th>操作</th></tr></thead>
        <tbody>
          <tr v-for="release in historyRows" :key="release.id">
            <td>
              <strong>{{ release.versionName }}</strong>
              <details><summary>更新说明</summary><p class="update-notes">{{ release.notes || '待填写' }}</p></details>
            </td>
            <td>{{ release.versionCode }}</td><td>{{ release.packageName }}</td><td>{{ release.minSdk }}</td>
            <td>{{ size(release.sizeBytes) }}</td><td>{{ release.createdAt?.replace('T', ' ') || '—' }}</td><td>{{ states[release.status] }}</td>
            <td>
              <template v-if="release.status === 'DRAFT'">
                <button type="button" class="text-button" :disabled="busy" @click="editNotes(release)">修改说明</button>
              </template>
              <button v-if="release.status === 'PUBLISHED'" type="button" class="text-button" :disabled="busy" @click="confirm(release, 'withdraw')">撤回</button>
              <button v-else type="button" class="text-button" :disabled="busy" @click="confirm(release, 'publish')">{{ release.publishedAt ? '重新发布' : '发布' }}</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <RecordsPagination v-if="releases.length" :page="currentHistoryPage" :size="historySize" :total="releases.length"
                       :loading="busy" @change="(page, size) => { historyPage = page; historySize = size; }" />
  </section>
  <dialog ref="confirmation" class="overlay-dialog modal-card update-confirm" aria-labelledby="update-confirm-title" @close="pending = null" @cancel="busy && $event.preventDefault()">
    <form v-if="pending" class="update-form" @submit.prevent="changeRelease">
      <h2 id="update-confirm-title">{{ pending.action === 'publish' ? '发布' : '撤回' }} {{ pending.release.versionName }}？</h2>
      <p>{{ pending.action === 'publish' ? '这份 APK 将成为当前发布版本。' : '手机将无法再获取这个版本的下载链接。' }}</p>
      <p v-if="pending.action === 'publish' && pending.release.versionCode <= highest" class="notice">
        手机只有在已安装的内部版本号低于此包时，才会收到应用内更新。
      </p>
      <label v-if="pending.action === 'publish' && !pending.release.notes.trim()">更新说明
        <textarea v-model="pending.notes" rows="4" maxlength="4000" required :disabled="busy"></textarea>
      </label>
      <div class="update-buttons">
        <button type="button" class="text-button" :disabled="busy" @click="confirmation.close()">取消</button>
        <button type="submit" class="primary-button" :disabled="busy">{{ busy ? '正在处理…' : pending.action === 'publish' ? '发布版本' : '撤回版本' }}</button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
.update-upload { flex: none; padding: 18px; margin-bottom: 16px; }
.update-upload .table-scroll { overscroll-behavior-y: auto; }
.update-upload h2, .update-confirm h2 { font-size: 17px; margin: 0 0 14px; }
.update-upload-body { position:relative; display:grid; grid-template-columns:min(58%, 620px) minmax(0, 1fr); gap:clamp(20px, 4vw, 70px); }
.update-form { display: grid; gap: 12px; max-width: 620px; justify-items: start; }
.update-form label { display: grid; gap: 5px; width: 100%; }
textarea, .update-version-fields input, .update-download input { font:inherit; padding:8px; border:1px solid var(--control-edge); border-radius:9px; background:var(--control); }
textarea { resize: vertical; }
.update-form input { max-width: 100%; }
.apk-file { width:100%; padding:4px; border:1px solid var(--control-edge); border-radius:9px; background:var(--control); }
.apk-file::file-selector-button { margin-inline-end:10px; padding:7px 12px; font:inherit; color:var(--accent); background:var(--selected); border:1px solid var(--control-edge); border-radius:7px; cursor:pointer; }
.apk-file:not(:disabled)::file-selector-button:hover { border-color:var(--hover-edge); }
.apk-file:disabled::file-selector-button { cursor:default; opacity:.65; }
.update-version-fields { display: grid; gap: 12px; grid-template-columns: repeat(auto-fit, minmax(min(100%, 170px), 1fr)); width: 100%; }
.update-hint { margin: 0; font-size: 13px; }
.update-progress {
  position:absolute;
  grid-column:2;
  inset:6px 0 auto;
  display:grid;
  gap:9px;
  width:100%;
  padding:12px 14px;
  border:1px solid var(--glass-edge);
  border-radius:12px;
  background:var(--glass);
  box-shadow:var(--shadow);
}
@media(max-width:1050px) {
  .update-upload-body { grid-template-columns:minmax(0, 1fr); }
  .update-progress { position:fixed; inset:auto 16px max(16px, env(safe-area-inset-bottom)); width:auto; max-width:620px; margin-inline:auto; z-index:8; }
}
.update-progress-label { display:flex; flex-wrap:wrap; justify-content:space-between; gap:4px 12px; font-size:13px; }
.update-progress-percent { color:var(--accent); font-weight:700; font-variant-numeric:tabular-nums; }
.update-progress-track { height:9px; overflow:hidden; border-radius:999px; background:var(--chart-track); }
.update-progress-fill {
  height:100%;
  border-radius:inherit;
  background:var(--brand-gradient);
  transform:scaleX(var(--progress));
  transform-origin:left;
  transition:transform 180ms var(--ease);
}
.is-indeterminate .update-progress-fill { width:34%; transform:translateX(-100%); animation:upload-sweep 1.4s ease-in-out infinite; }
@keyframes upload-sweep { to { transform:translateX(295%); } }
.update-progress-size { color:var(--muted); font-size:12px; font-variant-numeric:tabular-nums; }
@media(prefers-reduced-motion:reduce) {
  .update-progress-fill { transition:none; }
  .is-indeterminate .update-progress-fill { animation:none; transform:none; }
}
.update-form button, .update-confirm button { padding-inline: 14px; }
.update-toast {
  position:fixed;
  inset:16px 16px auto auto;
  z-index:30;
  width:max-content;
  max-width:min(420px, calc(100% - 32px));
  margin:0;
  box-shadow:var(--shadow);
  pointer-events:none;
}
.update-notes { max-width: 36ch; white-space: pre-wrap; overflow-wrap: anywhere; }
.update-download { display: flex; align-items: end; flex-wrap: wrap; gap: 8px; margin-bottom: 20px; }
.update-download label { display: grid; gap: 5px; flex: 1 1 350px; min-width: 0; }
.update-confirm { padding:20px; }
.update-confirm h2, .update-confirm p { margin: 0; }
.update-buttons { display: flex; justify-content: flex-end; gap: 10px; }
.update-confirm .update-buttons { width: 100%; }
</style>
