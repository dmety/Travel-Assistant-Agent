import { reactive } from 'vue';
export const plannerUi = reactive({
  intake:null,
  board:'popular', browseCity:'', chatOpen:false, draftCity:'',
  activeView:'plan', title:'还没有行程', meta:'说一句话开始规划', user:'加载中', members:[],
  canExport:false, canPdf:false, query:'', prompt:'', busy:false, draftStatus:'草案未保存',
  showActions:false, collapsed:false, saveOpen:false, saving:false, saveError:'',
  saveForm:{title:'',depart:'',returnDate:''}, ticketScope:null, collabId:'', collabPane:'votes',
  city:'', draft:null, messages:[], selectedPoint:null, mapFocus:{day:0,mode:'OVERVIEW'}, drawer:'', toast:'', savedId:''
});
const views = ['plan','ticket','trips','collab','kb','food'];
export function navigate(view, options = {}) {
  const v=views.includes(view) ? view : 'plan';
  if (v === 'ticket') plannerUi.ticketScope = options.trip || null;
  if (v === 'collab' && options.trip) plannerUi.collabId = options.trip;
  if (v === 'collab' && options.pane) plannerUi.collabPane = options.pane;
  plannerUi.activeView=v;
  if (location.hash !== '#' + v) history.replaceState(history.state,'','#' + v);
}
export function initNavigation() {
  navigate((location.hash || '#plan').slice(1));
  const handler=()=>navigate((location.hash || '#plan').slice(1));
  window.addEventListener('hashchange',handler);
  return ()=>window.removeEventListener('hashchange',handler);
}
let timer;
export function notify(message) {
  plannerUi.toast=message; clearTimeout(timer); timer=setTimeout(()=>{plannerUi.toast='';},2600);
}
export function focusPoint(name) {
  navigate('plan');
  plannerUi.board='map';
  const items=(plannerUi.draft?.dailySchedules || []).flatMap(d=>d.items || []);
  const found=items.find(x=>x.name === name);
  if (found) plannerUi.selectedPoint=found;
}

