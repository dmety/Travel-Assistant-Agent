import { test } from 'node:test'
import assert from 'node:assert/strict'
import { forecastReply, intakeWeather, weatherTemperatures } from '../src/features/planner/assistantWeather.js'

const forecast = {city:'黄山',days:[{date:'2026-12-29',dayWeather:'多云',nightWeather:'小雨',dayTemp:'8',nightTemp:'2'}]}
const intake = {
  reply:'【规划条件待确认】\n已知：\n- 目的地黄山\n还需确认：\n- 预算金额\n天气查询：黄山预报',
  state:{city:'黄山',days:2,planning:{_intent:'weather'}},
  cards:[{type:'weather',data:forecast}]
}

test('已有行程天数时，天气问题仍保留逐日预报，不会转成规划条件', () => {
  const result = intakeWeather(intake,'黄山天气怎么样？')
  assert.deepEqual(result.cards,intake.cards)
  assert.doesNotMatch(result.reply,/目的地|预算|确认/)
  assert.equal(weatherTemperatures(result.cards[0].data.days[0]),'2–8℃')
})

test('天气查询失败或预报为空时提供原城市重试，不显示工具内部提示', () => {
  const failed = {...intake,cards:[],reply:intake.reply+'没查到。不要编造天气。'}
  for (const result of [intakeWeather(failed,'黄山天气怎么样？'),forecastReply('黄山',{days:[]}),forecastReply('黄山',{days:[{}]})]) {
    assert.deepEqual(result.cards,[{type:'weather_retry',data:{city:'黄山'}}])
    assert.doesNotMatch(result.reply,/目的地|不要编造|预算/)
  }
})
test('天气卡片缺项不捏造温度，保留零度和夜间回暖', () => {
  assert.equal(weatherTemperatures({dayTemp:'0',nightTemp:'3'}),'0–3℃')
  assert.equal(weatherTemperatures({dayTemp:null,nightTemp:''}),'')
  assert.equal(weatherTemperatures({dayTemp:'-2'}),'白天 -2℃')
})
test('单独补充出行条件时不套用上一轮的天气请求', () => {
  const agent = {...intake,cards:[],reply:'【旅行需求收集】已知：黄山',state:{city:'黄山',planning:{_intent:'update',weatherRequest:'查天气'}}}
  assert.equal(intakeWeather(agent,'两个人'),null)
  assert.equal(intakeWeather({...intake,reply:'明天有雨，记得带伞。'},'明天要带伞吗？'),null)
})
test('保留未覆盖日期提示和同一轮其他推荐卡片', () => {
  const places = {type:'places',data:[{name:'迎客松'}]}
  const warning = '本次预报未覆盖的旅行日期：2027-01-05'
  const agent = {...intake,cards:[...intake.cards,places],reply:intake.reply+'\n'+warning}
  const result = intakeWeather(agent,'帮我规划黄山两日游并查天气')
  assert.equal(result.reply,warning)
  assert.deepEqual(result.cards,[...intake.cards,places])
})
