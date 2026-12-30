import { api } from './api.js';

export function previewLinks(items, signal) {
  return api('media/preview-links', signal, items);
}

export function videoLink(id, signal) {
  return api('media/videos/' + encodeURIComponent(id) + '/playback', signal);
}

export function photoLink(id, signal) {
  return api('media/photos/' + encodeURIComponent(id) + '/original', signal);
}

export function releaseVideo(player) {
  if (!player) return;
  player.pause();
  player.removeAttribute('src');
  player.load();
}
