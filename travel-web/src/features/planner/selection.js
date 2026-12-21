import { ref } from 'vue';
export const selectedTrip = ref(null);
export function openTrip(id) { selectedTrip.value = id; }
export function closeTrip() { selectedTrip.value = null; }
