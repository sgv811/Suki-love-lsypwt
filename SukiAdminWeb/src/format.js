const decimal = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 1 });

export function formatBytes(value) {
  if (value == null || !Number.isFinite(Number(value))) return '—';
  const bytes = Number(value);
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB'];
  const scale = bytes < 1024 ? 0 : Math.min(units.length - 1, Math.floor(Math.log2(bytes) / 10));
  return decimal.format(bytes / 1024 ** scale) + ' ' + units[scale];
}
