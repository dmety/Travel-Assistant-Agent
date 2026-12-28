import { ref, shallowRef, watch, computed, onMounted, onUnmounted, nextTick } from 'vue';
import { request } from '../../services/http.js';
import { plannerUi as ui, notify } from '../../stores/planner.js';
export function numberedDays(draft,day=0) {
  let number=0;
  return (draft?.dailySchedules || []).map(d=>({...d,items:(d.items || []).map(item=>({...item,day:d.dayIndex,number:++number}))}))
    .filter(d=>!day || d.dayIndex===day);
}
export function usePlannerMap() {
  const map=shallowRef(null), live=ref(false), note=ref('正在加载地图…'), scenicOn=ref(true), scenic=ref([]);
  const amap=ref(null);
  const scale=ref(1), x=ref(0), y=ref(0), dragging=ref(false);
  const points=computed(()=>numberedDays(ui.draft,ui.mapFocus.day).flatMap(d=>d.items));
  // 示意图按游览顺序折返排布，不使用虚构的地理坐标。
  const pins=computed(()=>{
    const total=points.value.length
    const cols=Math.max(1,Math.ceil(Math.sqrt(total*1.6)))
    const rows=Math.ceil(total/cols)
    return points.value.map((p,i)=>{
      const row=Math.floor(i/cols)
      const col=row%2 ? cols-1-i%cols : i%cols
      const x=total===1 ? 49 : 18+56*col/(cols-1)
      const y=rows===1 ? 52-12*Math.sin(Math.PI*i/Math.max(1,total-1)) : 28+41*row/(rows-1)
      return {...p,x,y}
    })
  })
  const transform=computed(()=>({transform:'translate3d(' + x.value + 'px,' + y.value + 'px,0) scale(' + scale.value + ')'}));
  let pointer=null, stage=null, markers=[], scenicMarkers=[], timer=0, resizeObserver=null, sequence=0, disposed=false, script=null;
  function clamp() {
    if (!stage) return;
    const w=stage.clientWidth,h=stage.clientHeight;
    x.value=Math.max(-w*(scale.value-.5),Math.min(w*.5,x.value));
    y.value=Math.max(-h*(scale.value-.5),Math.min(h*.5,y.value));
  }
  function zoom(f,cx,cy) {
    if (live.value && map.value) { map.value.setZoom(map.value.getZoom()+(f>1?1:-1)); return; }
    const w=stage?.clientWidth || 0,h=stage?.clientHeight || 0;
    cx=cx ?? w/2; cy=cy ?? h/2;
    const old=scale.value; scale.value=Math.max(.6,Math.min(4,old*f));
    const k=scale.value/old; x.value=cx-(cx-x.value)*k; y.value=cy-(cy-y.value)*k; clamp();
  }
  function wheel(e) { if (live.value) return; const r=e.currentTarget.getBoundingClientRect(); zoom(e.deltaY<0?1.15:1/1.15,e.clientX-r.left,e.clientY-r.top); }
  function down(e) {
    if (live.value || e.button !== 0 || e.target.closest('button,a')) return;
    pointer={id:e.pointerId,x:e.clientX,y:e.clientY,tx:x.value,ty:y.value}; dragging.value=true; e.currentTarget.setPointerCapture(e.pointerId);
  }
  function move(e) { if (!pointer || pointer.id!==e.pointerId) return; x.value=pointer.tx+e.clientX-pointer.x; y.value=pointer.ty+e.clientY-pointer.y; clamp(); }
  function up() { pointer=null; dragging.value=false; }
  function reset() {
    scale.value=1; x.value=0; y.value=0;
    if (map.value && markers.length) { try { map.value.setViewport(markers.filter(m=>typeof m.getPosition === 'function').map(m=>m.getPosition()),{margins:[70,70,70,70]}); } catch {} }
  }
  function select(p) { ui.selectedPoint=p; }
  function clearMarkers(list) { if (map.value) for (const m of list) try { map.value.removeOverlay(m); } catch {} list.length=0; }
  function addMarker(lng,lat,p,index,scenicPoint=false) {
    const B=window.BMapGL, marker=new B.Marker(new B.Point(lng,lat),{title:p.name});
    const label=new B.Label(scenicPoint ? String(p.name).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c])) : String(p.number ?? index+1),{position:new B.Point(lng,lat),offset:new B.Size(15,-25)});
    label.setStyle({border:'1px solid #a9a9a6',borderRadius:'12px',padding:'2px 6px',color:'#1d1d1d',backgroundColor:'#fdfdfc'});
    marker.addEventListener('click',()=>select(p)); label.addEventListener('click',()=>select(p));
    map.value.addOverlay(marker); map.value.addOverlay(label);
    (scenicPoint ? scenicMarkers : markers).push(marker,label);
  }
  async function draw() {
    if (!map.value || !live.value) return;
    const n=++sequence; clearMarkers(markers);
    const B=window.BMapGL, geo=new B.Geocoder(), coords=[];
    await Promise.all(points.value.map((p,i)=>new Promise(resolve=>{
      let done=false; const finish=()=>{if(!done){done=true;resolve();}};
      const timeout=setTimeout(finish,6000);
      try { geo.getPoint(p.name,pt=>{clearTimeout(timeout); if (!done && pt && n===sequence) { addMarker(pt.lng,pt.lat,p,i); coords[i]=pt; } finish(); },p.city || ui.draftCity || ui.city || '中国'); }
      catch { clearTimeout(timeout); finish(); }
    })));
    if (n!==sequence || !map.value) return;
    const valid=coords.filter(Boolean);
    // 日期切换或中间站未定位时断开，避免跨天或跨越缺失点连线。
    coords.forEach((pt,i)=>{
      if (!pt || !coords[i-1] || points.value[i-1].day!==points.value[i].day) return
      const line=new B.Polyline([coords[i-1],pt],{strokeColor:'#28536a',strokeWeight:3,strokeOpacity:.85})
      map.value.addOverlay(line)
      markers.push(line)
    })
    if (valid.length) try { map.value.setViewport(valid,{margins:[70,70,70,70]}); } catch {}
  }
  let scenicSeq=0;
  const cache=new Map();
  async function loadScenic() {
    if (amap.value) return;
    clearMarkers(scenicMarkers); scenic.value=[];
    if (!map.value || !live.value || !scenicOn.value) return;
    const n=++scenicSeq;
    let city=ui.city;
    if (!city) {
      city=await new Promise(resolve=>{ const t=setTimeout(()=>resolve(''),6000); try { new window.BMapGL.Geocoder().getLocation(map.value.getCenter(),r=>{clearTimeout(t);resolve(r?.addressComponents?.city || '');}); } catch {clearTimeout(t);resolve('');} });
    }
    if (!city || n!==scenicSeq) return;
    try {
      const data=cache.get(city) || await request('/api/map/scenic?place=' + encodeURIComponent(city) + '&limit=12');
      cache.set(city,data); if (n!==scenicSeq || !scenicOn.value || !map.value) return;
      scenic.value=data?.items || [];
      scenic.value.forEach(p=>{if(p.lat != null && p.lon != null) addMarker(p.lon,p.lat,p,0,true);});
      note.value=scenic.value.length ? '实时地图（BMapGL）' : '实时地图 · 周边未检索到景点';
    } catch { note.value='实时地图 · 周边景点暂不可用'; }
  }
  function toggleScenic() { scenicOn.value=!scenicOn.value; loadScenic(); }
  async function initialize() {
    try {
      const status=await request('/api/location/status').catch(()=>null);
      if (disposed) return;
      amap.value=!!status?.configured;
      if (amap.value) return;
      note.value='示意底图 · 非导航用';
      const cfg=await request('/api/map/config');
      if (!cfg?.enabled || !cfg.ak || disposed) return;
      if (!window.BMapGL) {
        script=document.createElement('script');
        script.src='https://api.map.baidu.com/getscript?type=webgl&v=1.0&ak=' + encodeURIComponent(cfg.ak) + '&services=&t=20261102104425';
        await new Promise((resolve,reject)=>{script.onload=resolve;script.onerror=reject;document.head.appendChild(script);});
      }
      if (disposed || !window.BMapGL) return;
      const canvas=document.createElement('canvas');
      if (!window.WebGLRenderingContext || !(canvas.getContext('webgl') || canvas.getContext('experimental-webgl'))) {note.value='WebGL 不可用 · 示意底图';return;}
      live.value=true; await nextTick();
      const B=window.BMapGL; map.value=new B.Map('bmap'); map.value.enableScrollWheelZoom(true);
      map.value.centerAndZoom(new B.Point(111.05,32.55),11); map.value.setMinZoom(4);
      map.value.addEventListener('tilesloaded',()=>{note.value='实时地图（BMapGL）';});
      map.value.addEventListener('moveend',()=>{if (!ui.city) {clearTimeout(timer);timer=setTimeout(loadScenic,800);}});
      timer=setTimeout(()=>{if (note.value!=='实时地图（BMapGL）') {live.value=false;note.value='地图瓦片加载失败 · 示意底图';}},10000);
      await draw(); await loadScenic();
    } catch { live.value=false; note.value='地图加载失败 · 示意底图'; }
  }
  function mount(el) { stage=el; initialize(); if (window.ResizeObserver) { resizeObserver=new ResizeObserver(()=>{try {map.value?.resize?.();} catch {}}); resizeObserver.observe(el); } }
  watch(points,draw); watch(()=>ui.city,loadScenic);
  onUnmounted(()=>{disposed=true;sequence++;scenicSeq++;clearTimeout(timer);resizeObserver?.disconnect();clearMarkers(markers);clearMarkers(scenicMarkers);script?.remove();});
  return {live,amap,points,note,scenicOn,scenic,pins,transform,dragging,zoom,wheel,down,move,up,reset,select,toggleScenic,mount};
}
