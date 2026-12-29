export const intakeHeader = /^【(?:规划条件待确认|旅行需求收集)】/

function temperature(value) {
  const text = String(value ?? '').trim()
  return /^-?\d+(?:\.\d+)?$/.test(text) ? Number(text) : null
}

export function weatherTemperatures(day) {
  const high = temperature(day.dayTemp)
  const low = temperature(day.nightTemp)
  if (high == null) return low == null ? '' : '夜间 '+low+'℃'
  if (low == null) return '白天 '+high+'℃'
  return high === low ? high+'℃' : Math.min(high,low)+'–'+Math.max(high,low)+'℃'
}

export function forecastReply(city, forecast) {
  const days = Array.isArray(forecast?.days) ? forecast.days.filter(d =>
    d?.date && (d.dayWeather || d.nightWeather || weatherTemperatures(d))) : []
  if (!days.length) {
    return {reply:city+'的天气预报暂时没查到。', cards:[{type:'weather_retry',data:{city}}]}
  }
  return {reply:'',cards:[{type:'weather',data:{...forecast,city:forecast.city || city,days}}]}
}

// 收集行程条件时，服务端也可能同时返回预报。优先展示本轮的查询结果。
export function intakeWeather(agent, text) {
  if (!intakeHeader.test(agent.reply)) return null
  const cards = agent.cards || []
  const weather = cards.find(c=>c.type==='weather')
  const city = weather?.data?.city || agent.state?.city
  if (!city || cards.some(c=>c.intent==='PLAN_DRAFT')) return null
  if (!weather && agent.state?.planning?._intent !== 'weather'
      && !/天气|气温|下雨|降雨|带伞|预报/.test(text)) return null
  const result = forecastReply(city, weather?.data)
  result.cards.push(...cards.filter(c=>c.type!=='weather'))
  const warning = agent.reply.match(/本次预报未覆盖的旅行日期[^\n]*/)?.[0]
  if (warning) result.reply = warning
  return result
}
