import { http, request } from '../../services/http.js';
import { plannerUi as ui, notify, navigate } from '../../stores/planner.js';
import { cityCandidate, isCity, needsIdeas, shortCity } from './discovery.js';
const post=(path,body)=>request(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
let state={}, history=[], lastText='', saveKey='', draftState=null, draftPrompt='';
function remember(role,text) {
  history.push({role,text:String(text || '').slice(0,240)});
  if (history.length>16) history=history.slice(-16);
}
function titleFrom(s) {
  ui.city=s.city || s.destination || ui.city;
  if (!ui.city) return;
  ui.title=ui.city + ' · 规划中';
  ui.meta=[s.days && s.days+' 天',s.travelers && s.travelers+' 人',s.budget && '¥'+s.budget,s.departDate].filter(Boolean).join(' · ') || '缺项会逐条补问';
  ui.members=ui.user === '加载中' ? [] : [ui.user];
}
function draftFrom(env) {
  const r=env?.result;
  if (!r) return null;
  const f=(r.facts || []).find(x=>x?.type === 'CONTENT' && x.value?.category === 'PLAN_DRAFT');
  return f ? {...f.value, advice:f.value.advice || r.advice, guideText:f.value.guideText || f.value.advice || r.advice} : null;
}
function addReply(reply,cards=[],disclaimers=[]) {
  ui.messages.push({role:'assistant',text:reply || '',cards,disclaimers});
  remember('assistant',reply);
  for (const c of cards) {
    if (c.type === 'map_action') {
      ui.mapFocus={day:Number(c.data?.day) || 0,mode:c.data?.mode || 'OVERVIEW'};
      ui.selectedPoint=null; navigate('plan');
    }
    if (c.type === 'envelope' && c.intent !== 'FOOD_RECOMMEND') {
      const draft=draftFrom(c.data);
      if (!draft) continue;
      draftState={...state}; draftPrompt=lastText;
      ui.draftCity=ui.city; ui.draft=draft; ui.savedId=''; ui.canExport=false;
      ui.showActions=!!draft.dailySchedules?.length; ui.canPdf=!!(draft.guideText || draft.advice);
      ui.draftStatus='草案未保存'; ui.selectedPoint=null; ui.mapFocus={day:0,mode:'OVERVIEW'};
    }
  }
}
export async function send(text,extra=null) {
  text=String(text || '').trim(); if (!text || ui.busy) return;
  lastText=text; ui.query=text; ui.prompt=''; ui.busy=true;
  const before=ui.draft, previousCity=ui.city, beforeFocus=ui.mapFocus;
  const ideas=!extra && needsIdeas(text);
  if (ideas) { navigate('plan'); ui.board='ideas'; }
  const candidate=(!ideas && !extra) ? cityCandidate(text) : '';
  let cityMatch=false;
  const messageIndex=ui.messages.length;
  // 本地景点库可先展示城市，慢速模型的回复不会阻塞首批卡片。
  if (candidate) isCity(candidate).then(matched=>{
    if (!matched || ui.messages[messageIndex]?.text!==text || ui.messages.length>messageIndex+2) return;
    cityMatch=true;
    navigate('plan'); ui.browseCity=candidate; ui.board='city'; ui.chatOpen=false;
  });
  const previous=history.slice(-8);
  ui.messages.push({role:'user',text}); remember('user',text);
  try {
    let agent=null;
    if (!extra) { try { agent=await post('/api/chat',{message:text.slice(0,300),history:previous,state}); } catch(e) { if (e.message === '登录已过期') throw e; } }
    if (agent?.reply) {
      const intake=/^【(?:规划条件待确认|旅行需求收集)】/;
      const s=agent.state;
      const draftWanted=/(初稿|草案|先出一版|直接规划|帮我规划|生成(?:旅行|行程)?计划)/.test(text)
        && !/(不|别|暂缓|先问|不要|不用|无需).{0,6}(初稿|草案|出一版|规划|生成|计划)/.test(text);
      const complete=s?.travelers && s.budget && /[天日]/.test(text) && !/不规划|先别|不要|只问|先不|暂不|别生成/.test(text);
      if (intake.test(agent.reply) && s?.city && s.days && !extra && text!=='先出初稿'
          && (draftWanted || complete) && !agent.cards?.some(c=>c.intent==='PLAN_DRAFT')) {
        state=s; titleFrom(s);
        const preview=await post('/api/chat',{message:'先出初稿',state:s,
          history:[...previous,{role:'user',text},{role:'assistant',text:agent.reply.slice(0,240)}].slice(-8)});
        if (preview?.reply) agent=preview;
      }
      if (agent.state) { state=Object.hasOwn(agent.state,'planning') ? {...agent.state} : {...state,...Object.fromEntries(Object.entries(agent.state).filter(([,v])=>v != null && v !== ''))}; titleFrom(state); }
      if (intake.test(agent.reply) && !agent.cards?.some(c=>c.intent==='PLAN_DRAFT')) {
        const summary=agent.reply.split(/还需确认：|关键条件已齐/)[0].replace(intake,'').replace('已知：','').trim()
        const needs={...state,summary,missing:agent.reply.split('还需确认：')[1]?.split('可选补充')[0] || ''}
        const justBrowsing=ideas || (candidate && (cityMatch || candidate===shortCity(state.city)))
        ui.intake=justBrowsing ? null : needs
        agent={...agent,reply:justBrowsing?'可以先看看推荐，选好后再告诉我想玩几天。':summary || '再补充一下出行条件，就能开始规划。',cards:[{type:'requirements',data:needs}]}
      }
      addReply(agent.reply,agent.cards || [],agent.disclaimers || []); return;
    }
    const intent=await post('/api/intent/parse',{text,history:previous,state});
    if (intent.intent === 'CHAT') { addReply(intent.reply || '说个目的地和大概天数，就可以开始规划。'); return; }
    const context={destination:intent.city || intent.destination || (extra ? state.city || state.destination : null)};
    for (const k of ['days','travelers','budget','currency','preferences','departDate','returnDate']) if (intent[k] != null) context[k]=intent[k];
    if (extra) Object.assign(context,extra);
    titleFrom({...intent,...context});
    if (!context.destination) { addReply(intent.note || '还没确定目的地，请说说想去哪座城市或景区。', intent.alternatives?.length ? [{type:'alternatives',data:intent.alternatives,base:text}] : []); return; }
    const capability=intent.intent === 'FOOD_RECOMMEND' ? 'FOOD_RECOMMEND' : 'PLAN_DRAFT';
    context.intent=capability;
    const env=await post('/api/agent/invoke',{intent:capability,context});
    state={...state,...context,city:context.destination}; titleFrom(state);
    addReply(env?.result?.advice || (env?.result?.notices || []).join(' ') || '已整理本次查询结果。',[{type:'envelope',intent:capability,data:env}]);
  } catch(e) { ui.messages.push({role:'error',text:e.message}); }
  finally {
    ui.busy=false;
    const only=candidate && (cityMatch || candidate===shortCity(ui.city));
    const reply=ui.messages.at(-1);
    const places=reply?.cards?.find(c=>c.type==='places')?.data;
    if (only) {
      ui.browseCity=candidate; ui.board='city';
    } else if (ui.draft!==before) {
      ui.board='draft';
    } else if (ui.mapFocus!==beforeFocus) {
      ui.board='map';
    } else if (!ideas && ui.city && (previousCity!==ui.city || places?.length)) {
      ui.browseCity=shortCity(ui.city); ui.board='city';
    }
    if (only || ui.draft!==before || ui.mapFocus!==beforeFocus || ideas) { navigate('plan'); ui.chatOpen=false; }
  }
}
export function clearPlanning() {
  if (ui.busy) return;
  draftState=null; draftPrompt=''; ui.board='popular'; ui.draftCity=''; ui.browseCity=''; ui.intake=null;
  state={}; history=[]; lastText=''; Object.assign(ui,{query:'',prompt:'',title:'还没有行程',meta:'说一句话开始规划',city:'',draft:null,messages:[],members:[],showActions:false,canPdf:false,canExport:false,savedId:'',selectedPoint:null,mapFocus:{day:0,mode:'OVERVIEW'},drawer:'',draftStatus:'草案未保存'});
  notify('已清除当前需求、草案与地图');
}
export function supplement(extra) { return send(lastText || ui.city,extra); }
export async function applyDates(departDate,returnDate) {
  if (ui.busy || !ui.draft) return;
  const days=(Date.parse(returnDate)-Date.parse(departDate))/86400000+1;
  if (!Number.isInteger(days) || days<1 || days>30) throw new Error('请选择 1 至 30 天的行程');
  const source=draftState || state;
  const destination=ui.draft.destination || ui.draftCity || source.city || source.destination;
  const planning={...source.planning,departDate,returnDate};
  const context={destination,departDate,returnDate,days,details:planning};
  for (const k of ['travelers','budget','currency','preferences']) {
    if (source[k]!=null) context[k]=source[k];
  }
  ui.busy=true;
  try {
    const env=await post('/api/agent/invoke',{intent:'PLAN_DRAFT',context});
    const draft=draftFrom(env);
    if (draft?.dailySchedules?.length!==days || draft.questions?.some(q=>['departDate','returnDate'].includes(q.field)))
      throw new Error('未能按所选日期更新行程，原计划已保留，请重试。');
    state={...source,city:destination,days,planning};
    draftState={...state,departDate,returnDate};
    titleFrom(draftState);
    Object.assign(ui,{draft,draftCity:destination,selectedPoint:null,mapFocus:{day:0,mode:'OVERVIEW'},
      savedId:'',canExport:false,canPdf:!!(draft.guideText || draft.advice),showActions:true,draftStatus:'草案未保存',drawer:''});
    notify('已更新行程日期，确认后可保存');
  } finally { ui.busy=false; }
}
export function regenerate() {
  if (ui.busy) return;
  if (draftState) state={...draftState};
  return send(draftPrompt || lastText);
}
export function collapse(on) { ui.collapsed=on; }
export function openSave() {
  const r=draftState || state; saveKey=globalThis.crypto?.randomUUID?.() || 'save-' + Date.now() + '-' + Math.random().toString(36).slice(2);
  ui.saveForm={title:(r.city || r.destination || ui.city || '行程') + (r.days ? ' ' + r.days + ' 日游' : ''),depart:r.departDate || r.planning?.departDate || '',returnDate:r.returnDate || r.planning?.returnDate || ''};
  ui.saveError=''; ui.saveOpen=true;
}
export function closeSave() { ui.saveOpen=false; }
export async function confirmSave() {
  const f=ui.saveForm;
  if (!f.title.trim() || !f.depart || !f.returnDate || f.returnDate < f.depart) { ui.saveError='请填写标题和有效的出发、返回日期。'; return; }
  if (ui.saving) return;
  ui.saving=true; ui.saveError='';
  try {
    const source=draftState || state;
    const req={destination:source.city || source.destination || ui.draftCity || ui.city,departDate:f.depart,returnDate:f.returnDate};
    for (const k of ['days','travelers','budget','currency','preferences']) if (source[k] != null) req[k]=source[k];
    const p=await post('/api/agent/plan/materialize',{title:f.title.trim(),request:req,attractionIds:[]});
    const t=await post('/api/itineraries',{title:p.title,plan:p.plan,dailySchedules:p.dailySchedules || [],requestKey:saveKey});
    ui.savedId=t.id; ui.canExport=true; ui.canPdf=true; ui.showActions=false; ui.draftStatus='已保存';
    ui.title=p.title; ui.meta='已写入行程，可导出或在票务里用'; ui.saveOpen=false; notify('行程已保存');
  } catch(e) { ui.saveError=e.message; } finally { ui.saving=false; }
}
function download(blob,name) {
  const url=URL.createObjectURL(blob), a=document.createElement('a'); a.href=url; a.download=name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(()=>URL.revokeObjectURL(url),30000);
}
export async function exportText(id=ui.savedId) {
  if (!id) return;
  try { const text=await request('/api/itineraries/' + encodeURIComponent(id) + '/export'); download(new Blob([text],{type:'text/plain;charset=utf-8'}),(ui.title || '行程') + '.txt'); notify('行程单已导出'); }
  catch(e) { notify('导出失败：' + e.message); }
}
export async function exportPdf(id,title) {
  const draftText=!id && (ui.draft?.guideText || ui.draft?.advice);
  const target=id || ui.savedId; if (!target && !draftText) return;
  try {
    const text=draftText || await request('/api/itineraries/' + encodeURIComponent(target) + '/export');
    const r=await http.post('/api/guides/pdf', {title:title || '旅行攻略',text}, {responseType:'blob'});
    if (r.status >= 300) throw new Error('HTTP ' + r.status);
    download(r.data,'旅行攻略.pdf'); notify('PDF 已生成');
  } catch(e) { notify('PDF 生成失败：' + e.message); }
}
export async function initPlanner() {
  try { ui.user=(await request('/api/account/me')).username; } catch(e) { notify(e.message); }
}
export function openTickets(t) { navigate('ticket',{trip:{id:t.id,title:t.title}}); }
export function openCollaboration(id, pane='members') { navigate('collab',{trip:id,pane}); }

