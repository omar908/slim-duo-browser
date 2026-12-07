(function () {
  'use strict';
  const key = '__slimFullscreenVideoInput';
  if (window[key]) { window[key].sync(); return; }
  let owned = null;
  function restore() {
    const old = owned;
    owned = null;
    if (!old) return;
    const style = old.video.style;
    // Do not overwrite a newer change made by the player itself.
    if (style.getPropertyValue('pointer-events') !== 'auto' ||
        style.getPropertyPriority('pointer-events') !== 'important') return;
    if (old.value) style.setProperty('pointer-events', old.value, old.priority);
    else style.removeProperty('pointer-events');
    // Reading the attribute synchronizes Chromium's lazily serialized inline CSS.
    if (!old.hadStyle && old.video.getAttribute('style') === '') old.video.removeAttribute('style');
  }
  function sync() {
    const video = document.fullscreenElement;
    if (owned && owned.video === video) return;
    restore();
    // Wrapper-based players own their controls; never change them or their videos.
    if (!video || video.tagName !== 'VIDEO' || getComputedStyle(video).pointerEvents !== 'none') return;
    const hadStyle = video.hasAttribute('style');
    owned = {video, hadStyle, value: video.style.getPropertyValue('pointer-events'),
      priority: video.style.getPropertyPriority('pointer-events')};
    video.style.setProperty('pointer-events', 'auto', 'important');
  }
  const api = {sync, close() {
    restore();
    document.removeEventListener('fullscreenchange', sync);
    window.removeEventListener('pagehide', restore);
    window.removeEventListener('pageshow', sync);
    if (window[key] === api) delete window[key];
  }};
  window[key] = api;
  document.addEventListener('fullscreenchange', sync);
  window.addEventListener('pagehide', restore);
  window.addEventListener('pageshow', sync);
  sync();
})();
