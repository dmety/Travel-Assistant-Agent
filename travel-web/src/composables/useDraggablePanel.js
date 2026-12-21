import { ref, onMounted, onUnmounted } from 'vue';
export function useDraggablePanel(key) {
  const panel=ref(null), position=ref(null), dragging=ref(false);
  let drag=null;
  const style=()=>position.value ? {left:position.value.left + 'px',top:position.value.top + 'px',right:'auto',bottom:'auto'} : {};
  function place(left,top) {
    const el=panel.value, parent=el?.offsetParent;
    if (!el || !parent || getComputedStyle(el).position!=='absolute') return;
    position.value={left:Math.max(0,Math.min(parent.clientWidth-el.offsetWidth,left)),top:Math.max(0,Math.min(parent.clientHeight-el.offsetHeight,top))};
  }
  function down(e) {
    const el=panel.value; if (!el || e.button!==0 || e.target.closest('button,a,input,select') || getComputedStyle(el).position!=='absolute') return;
    const p=el.offsetParent.getBoundingClientRect(), r=el.getBoundingClientRect();
    drag={id:e.pointerId,x:e.clientX,y:e.clientY,left:r.left-p.left,top:r.top-p.top}; dragging.value=true; e.currentTarget.setPointerCapture(e.pointerId);
  }
  function move(e) { if (drag?.id===e.pointerId) place(drag.left+e.clientX-drag.x,drag.top+e.clientY-drag.y); }
  function up() { if (!drag) return; drag=null; dragging.value=false; try {localStorage.setItem(key,JSON.stringify(position.value));} catch {} }
  function reset() { position.value=null; try {localStorage.removeItem(key);} catch {} }
  function resize() { if (position.value && panel.value && getComputedStyle(panel.value).position==='absolute') place(position.value.left,position.value.top); }
  onMounted(()=>{try {const p=JSON.parse(localStorage.getItem(key)); if(p && Number.isFinite(p.left) && Number.isFinite(p.top)) position.value=p;} catch {} window.addEventListener('resize',resize);});
  onUnmounted(()=>window.removeEventListener('resize',resize));
  return {panel,position,dragging,style,down,move,up,reset};
}

