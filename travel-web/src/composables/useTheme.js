import { ref, computed, watch, onMounted, onUnmounted } from 'vue';
const modes = ['auto', 'light', 'dark'];
function readMode() {
  try { const value = localStorage.getItem('travel.theme'); return modes.includes(value) ? value : 'auto'; }
  catch { return 'auto'; }
}
export function useTheme() {
  const mode = ref(readMode());
  const systemDark = ref(false);
  const media = window.matchMedia('(prefers-color-scheme: dark)');
  const dark = computed(() => mode.value === 'dark' || (mode.value === 'auto' && systemDark.value));
  const updateSystem = () => { systemDark.value = media.matches; };
  updateSystem();
  watch(mode, value => {
    if (value === 'auto') document.documentElement.removeAttribute('data-theme');
    else document.documentElement.dataset.theme = value;
    try { localStorage.setItem('travel.theme', value); } catch {}
  }, { immediate: true });
  onMounted(() => media.addEventListener('change', updateSystem));
  onUnmounted(() => media.removeEventListener('change', updateSystem));
  function cycle() { mode.value = modes[(modes.indexOf(mode.value) + 1) % modes.length]; }
  return { mode, dark, cycle };
}
