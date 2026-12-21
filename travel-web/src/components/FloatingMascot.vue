<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue';
defineProps({hidden:Boolean});
const pos=ref(null), scale=ref(1), mood=ref('idle'), bubble=ref(''), dragging=ref(false);
const src=computed(()=>'/mascot/mascot-v4-front-' + ({idle:'idle',user:'shy',pass:'impatient',blink:'blink',annoyed:'impatient',angry:'angry'}[mood.value]) + '.png');
const style=computed(()=>({...pos.value && {left:pos.value.x+'px',top:pos.value.y+'px',right:'auto',bottom:'auto'},width:96*scale.value+'px',height:124*scale.value+'px'}));
let drag=null, timer=0, blink=0, moodTimer=0;
function save() { try {localStorage.setItem('mascotPos',JSON.stringify(pos.value));localStorage.setItem('mascotScale',String(scale.value));} catch {} }
function say() {
  const lines=['说个目的地，我们一起规划旅行。','行程确认后才会保存。','票价和开放时间记得出行前核实。'];
  bubble.value=lines[Math.floor(Math.random()*lines.length)]; clearTimeout(timer); timer=setTimeout(()=>bubble.value='',2600);
  mood.value='user'; clearTimeout(moodTimer); moodTimer=setTimeout(()=>mood.value='idle',1800);
}
function down(e) {
  if (e.button!==0) return;
  const r=e.currentTarget.getBoundingClientRect(); drag={id:e.pointerId,x:e.clientX,y:e.clientY,left:r.left,top:r.top,moved:false};
  e.currentTarget.setPointerCapture(e.pointerId);
}
function move(e) {
  if (!drag || drag.id!==e.pointerId) return;
  const dx=e.clientX-drag.x,dy=e.clientY-drag.y;
  if (Math.abs(dx)+Math.abs(dy)>4) {drag.moved=true;dragging.value=true;bubble.value='';}
  if (drag.moved) pos.value={x:Math.max(0,Math.min(innerWidth-96*scale.value,drag.left+dx)),y:Math.max(0,Math.min(innerHeight-124*scale.value,drag.top+dy))};
}
function up() { if (!drag) return; if (!drag.moved) say(); else save(); drag=null;dragging.value=false; }
function wheel(e) { scale.value=Math.max(.6,Math.min(2,scale.value*(e.deltaY<0?1.1:1/1.1))); save(); }
function key(e) { if (e.key==='Escape') {pos.value=null;bubble.value='';save();} }
function schedule() { blink=setTimeout(()=>{if(!dragging.value && mood.value==='idle'){mood.value='blink';setTimeout(()=>{if(mood.value==='blink') mood.value='idle';},140);} schedule();},3500+Math.random()*3000); }
onMounted(()=>{try {const p=JSON.parse(localStorage.getItem('mascotPos')); if(p && Number.isFinite(p.x) && Number.isFinite(p.y)) pos.value=p; const s=Number(localStorage.getItem('mascotScale')); if(s>=.6 && s<=2) scale.value=s;} catch {} window.addEventListener('keydown',key);schedule();});
onUnmounted(()=>{window.removeEventListener('keydown',key);clearTimeout(timer);clearTimeout(blink);clearTimeout(moodTimer);});
</script>
<template>
<div v-show="!hidden" id="mascotDock" class="mascot-dock" :class="{dragging}" :style="style" role="button" tabindex="0" aria-label="游小满，点击查看提示，拖动移动"
  @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up" @wheel.prevent="wheel" @keydown.enter.prevent="say" @keydown.space.prevent="say">
  <span v-if="bubble" class="mascot-bubble" role="status">{{ bubble }}</span>
  <img :src="src" alt="游小满" draggable="false">
</div>
</template>
<style scoped>
.mascot-dock{position:fixed;right:16px;bottom:16px;z-index:60;cursor:grab;touch-action:none;user-select:none;outline-offset:3px}
.mascot-dock.dragging{cursor:grabbing}.mascot-dock img{display:block;width:100%;height:100%;object-fit:contain;pointer-events:none}
.mascot-bubble{position:absolute;right:90%;bottom:75%;width:max-content;max-width:210px;padding:8px 12px;border-radius:12px;background:var(--surface,#fff);color:var(--text,#263b30);border:1px solid var(--line,#cdd5cc);box-shadow:0 3px 12px #0002;font-size:13px;pointer-events:none}
@media(max-width:700px){.mascot-dock{display:none}}
</style>

