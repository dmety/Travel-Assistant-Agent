import { forecastReply, intakeHeader, intakeWeather } from './assistantWeather.js';
import { scheduleOrder } from './scheduleOrder.js';
import { http, request, streamChat } from '../../services/http.js';
import { plannerUi as ui, notify, navigate } from '../../stores/planner.js';
import { namedPlace, recommendations, cityCandidate, isCity, needsIdeas, shortCity } from './discovery.js';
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
  const emptyPlan=cards.find(c=>c.type==='envelope' && c.intent==='PLAN_DRAFT'
    && !draftFrom(c.data)?.dailySchedules?.some(day=>day.items?.length));
  if (emptyPlan) {
    cards=cards.filter(c=>c!==emptyPlan);
    reply='还没有可安排的景点，请确认目的地和天数，或换个城市重试。';
  }
  ui.messages.push({role:'assistant',text:reply || '',cards,disclaimers});
  const forecast=cards.find(c=>c.type==='weather')?.data;
  remember('assistant',reply || (forecast ? '已展示'+forecast.city+'逐日天气预报。' : ''));
  for (const c of cards) {
    if (c.type === 'map_action') {
      ui.mapFocus={day:Number(c.data?.day) || 0,mode:c.data?.mode || 'OVERVIEW'};
      ui.selectedPoint=null; navigate('plan');
    }
    if (c.type === 'envelope' && c.intent !== 'FOOD_RECOMMEND') {
      const draft=draftFrom(c.data);
      if (!draft?.dailySchedules?.some(day=>day.items?.length)) continue;
      draftState={...state}; draftPrompt=lastText;
      ui.routeMode=state.planning?.details?.transportMode; ui.draftCity=ui.city; ui.draft=draft; ui.savedId=''; ui.canExport=false;
      ui.showActions=!!draft.dailySchedules?.length; ui.canPdf=!!(draft.guideText || draft.advice);
      ui.draftStatus='草案未保存'; ui.selectedPoint=null; ui.mapFocus={day:0,mode:'OVERVIEW'};
    }
  }
}
async function loadWeather(city) {
  let forecast;
  try {
    forecast=await request('/api/location/weather?'+new URLSearchParams({city}));
  } catch(e) {
    if (e.message==='登录已过期' || e.message.startsWith('账号已切换')) throw e;
  }
  const {reply,cards}=forecastReply(city,forecast);
  addReply(reply,cards);
}

// 快捷按钮已经给出了城市和意图，不让规划模型重新猜测，也不改动当前草案。
export async function askWeather(city) {
  if (!city || ui.busy) return;
  const text=city+'天气怎么样？';
  ui.busy=true;
  ui.messages.push({role:'user',text});
  remember('user',text);
  try { await loadWeather(city); }
  catch(e) { ui.messages.push({role:'error',text:e.message}); }
  finally { ui.busy=false; }
}
export async function send(text,extra=null) {
  text=String(text || '').trim(); if (!text || ui.busy) return;
  const place=!extra && namedPlace(text);
  if (place) return recommendPlace(place);
  ui.intake=null; lastText=text; ui.query=text; ui.prompt=''; ui.busy=true;
  const before=ui.draft, previousCity=ui.city, beforeFocus=ui.mapFocus;
  const ideas=!extra && needsIdeas(text);
  if (ideas) { navigate('plan'); ui.board='ideas'; }
  const candidate=(!ideas && !extra) ? cityCandidate(text) : '';
  let cityMatch=false;
  const messageIndex=ui.messages.length;
  // 本地景点库可先展示城市，慢速模型的回复不会阻塞首批卡片。
  if (candidate) isCity(candidate).then(matched=>{
    if (ui.draft!==before || !matched || ui.messages[messageIndex]?.text!==text || ui.messages.length>messageIndex+2) return;
    cityMatch=true;
    navigate('plan'); ui.browseCity=candidate; ui.board='city'; ui.chatOpen=false;
  });
  const previous=history.slice(-8);
  ui.messages.push({role:'user',text}); remember('user',text);
  try {
    let agent=null;
    if (!extra) {
      try {
        agent=await streamChat({message:text.slice(0,300),history:previous,state},
          partial => { ui.streamText=partial; });
      } catch(e) {
        if (ui.streamText || e.message === '登录已过期' || e.message.startsWith('账号已切换')) throw e;
        // 尚未开始输出时沿用原来的意图解析回退。
      } finally {
        ui.streamText='';
      }
    }
    if (agent?.reply || agent?.cards?.length) {
      const s=agent.state;
      const intake=intakeHeader.test(agent.reply) && !agent.cards?.some(c=>c.intent==='PLAN_DRAFT');
      const weather=intakeWeather(agent,text);
      const canPlan=intake && s?.city && !ideas && !/不规划|先别|不要|只问|先不|暂不|别生成|不用规划/.test(text);
      if (weather) {
        addReply(weather.reply,weather.cards,(agent.disclaimers || []).filter(c=>c!=='FORECAST_NOT_REALTIME'));
        // 曾经选择的天数不代表这次又要生成行程。
        if (canPlan && /规划|安排.{0,8}行程|生成.{0,8}(?:行程|攻略)|出初稿/.test(text))
          await buildPlan(planOptions(s));
        return;
      }
      if (canPlan && (s.days || /规划|行程|初稿|日游|天游/.test(text))) {
        await buildPlan(planOptions(s)); return;
      }
      if (agent.state) { state=Object.hasOwn(agent.state,'planning') ? {...agent.state} : {...state,...Object.fromEntries(Object.entries(agent.state).filter(([,v])=>v != null && v !== ''))}; titleFrom(state); }
      if (intake) {
        const summary=agent.reply.split(/还需确认：|关键条件已齐/)[0].replace(intakeHeader,'').replace('已知：','').trim()
        const needs={...state,summary,missing:agent.reply.split('还需确认：')[1]?.split('可选补充')[0] || ''}
        const justBrowsing=ideas || (candidate && (cityMatch || candidate===shortCity(state.city)))
        ui.intake=null
        agent={...agent,reply:justBrowsing?'可以先看看推荐，选好后再告诉我想玩几天。':summary || '再补充一下出行条件，就能开始规划。',cards:[...(agent.cards || []),{type:'requirements',data:needs}]}
      }
      addReply(agent.reply,agent.cards || [],agent.disclaimers || []); return;
    }
    const intent=await post('/api/intent/parse',{text,history:previous,state});
    if (intent.intent === 'CHAT') { addReply(intent.reply || '说个目的地和大概天数，就可以开始规划。'); return; }
    if (intent.intent === 'WEATHER') {
      const city=intent.city || intent.destination || state.city || ui.browseCity || ui.draftCity;
      if (city) await loadWeather(city);
      else addReply(intent.note || '想查哪座城市的天气？',intent.alternatives?.length ? [{type:'alternatives',data:intent.alternatives,base:text}] : []);
      return;
    }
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
    if (ui.draft!==before) {
      ui.board='draft'; ui.intake=null;
    } else if (only) {
      ui.browseCity=candidate; ui.board='city';

    } else if (ui.mapFocus!==beforeFocus) {
      ui.board='map';
    } else if (!ideas && ui.city && (previousCity!==ui.city || places?.length)) {
      ui.browseCity=shortCity(ui.city); ui.board='city';
    }
    if (only || ui.draft!==before || ui.mapFocus!==beforeFocus || ideas) { navigate('plan'); ui.chatOpen=false; }
  }
}
export function returnDay(start,days) {
  return start ? new Date(Date.parse(start)+(days-1)*86400000).toISOString().slice(0,10) : '';
}
export function planOptions(source=draftState || state) {
  const p=source.planning || {};
  const options={city:source.city || source.destination || ui.browseCity || '',days:source.days || p.days || 1,
    details:{...p.details}};
  for (const k of ['travelers','budget','currency','preferences','departDate','returnDate'])
    if ((source[k] ?? p[k]) != null) options[k]=source[k] ?? p[k];
  return options;
}
export function editPlan(source) {
  ui.intake=planOptions(source);
  if (!source && ui.board==='guide') ui.intake={city:ui.guide.place.city,days:1,details:{mustVisit:[ui.guide.place.name]}};
  ui.chatOpen=true;
}
async function buildPlan(options) {
  const {city,days,details={},...rest}=options;
  const context={...rest,destination:city,days,details};
  if (context.departDate && !context.returnDate) context.returnDate=returnDay(context.departDate,days);
  const env=await post('/api/agent/invoke',{intent:'PLAN_DRAFT',context});
  const draft=draftFrom(env);
  if (!draft?.dailySchedules?.some(d=>d.items?.length))
    throw new Error('暂时没有可安排的景点，请换个目的地或稍后重试。');
  // 人数、预算和天数只存一份，防止下一轮工具参数继承旧草案的天数。
  const planning={details};
  for (const k of ['departDate','returnDate']) if (context[k]) planning[k]=context[k];
  state={city,days,planning};
  for (const k of ['travelers','budget','currency','preferences']) if (context[k]!=null) state[k]=context[k];
  titleFrom(state);
  ui.intake=null; ui.collapsed=false;
  addReply(city+' '+days+' 日行程已生成。',[{type:'envelope',intent:'PLAN_DRAFT',data:env}]);
  navigate('plan'); ui.board='draft'; ui.chatOpen=false;
  const spot=details.mustVisit?.[0];
  if (spot && !draft.dailySchedules.some(d=>d.items?.some(i=>i.name?.includes(spot) || (i.name && spot.includes(i.name)))))
    notify(spot+' 未匹配到可安排的景点，已展示周边方案');
}
export async function planTrip(options) {
  if (ui.busy || !options.city) return;
  ui.busy=true;
  const text=options.city+' '+options.days+' 日游'+(options.details?.mustVisit?.length?' · '+options.details.mustVisit.join('、'):'');
  ui.messages.push({role:'user',text}); remember('user',text);
  ui.query=lastText=text;
  try { await buildPlan(options); return true; }
  catch(e) { notify(e.message); ui.messages.push({role:'error',text:e.message}); return false; }
  finally { ui.busy=false; }
}
export async function recommendPlace(place, match) {
  const back=ui.board==='guide'?ui.guide.back:ui.board;
  const fromKb=ui.activeView==='kb' || (ui.board==='guide' && ui.guide.fromKb);
  ui.guide={place,items:[],loading:true,back,fromKb,match};
  const guide=ui.guide; ui.intake=null; ui.chatOpen=false; ui.prompt='';
  navigate('plan'); ui.board='guide';
  try { const items=await recommendations(place);
    guide.items=items;
  } catch { guide.error=true; }
  finally { guide.loading=false; }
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
  const context={destination,departDate,returnDate,days,details:planning.details || {}};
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
    Object.assign(ui,{draft,routeMode:planning?.details?.transportMode,draftCity:destination,selectedPoint:null,mapFocus:{day:0,mode:'OVERVIEW'},
      savedId:'',canExport:false,canPdf:!!(draft.guideText || draft.advice),showActions:true,draftStatus:'草案未保存',drawer:''});
    notify('已更新行程日期，确认后可保存');
  } finally { ui.busy=false; }
}
export function regenerate() {
  if (ui.busy) return;
  if (draftState) return planTrip(planOptions());
  return send(draftPrompt || lastText);
}
export function collapse(on) { ui.collapsed=on; }
export function openSave() {
  const r=draftState || state; saveKey=globalThis.crypto?.randomUUID?.() || 'save-' + Date.now() + '-' + Math.random().toString(36).slice(2);
  ui.saveForm={title:(r.city || r.destination || ui.city || '行程') + (r.days ? ' ' + r.days + ' 日游' : ''),depart:r.departDate || r.planning?.departDate || '',returnDate:r.returnDate || r.planning?.returnDate || ''};
  if (ui.saveForm.depart) ui.saveForm.returnDate=returnDay(ui.saveForm.depart,ui.draft?.dailySchedules?.length || 1);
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
    const req={details:source.planning?.details,destination:source.city || source.destination || ui.draftCity || ui.city,departDate:f.depart,returnDate:f.returnDate};
    for (const k of ['days','travelers','budget','currency','preferences']) if (source[k] != null) req[k]=source[k];
    const p=await post('/api/agent/plan/materialize',{title:f.title.trim(),request:req,attractionIds:[]});
    const dailySchedules=scheduleOrder(ui.draft,p.dailySchedules || []);
    const plan=ui.draft?.reordered
      ? {...p.plan,notes:'已手动调整游览顺序，请以每日安排为准。以下是调整前的参考攻略。\n'+(p.plan.notes || '')}
      : p.plan;
    const t=await post('/api/itineraries',{title:p.title,plan,dailySchedules,requestKey:saveKey});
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
  const draftText=!id && !ui.draft?.reordered && (ui.draft?.guideText || ui.draft?.advice);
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

