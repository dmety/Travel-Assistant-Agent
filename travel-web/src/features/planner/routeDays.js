// 全程需要连续的地图编号，单日与计划时间线一样从 1 开始。
export function numberedDays(draft, day = 0) {
  let number = 0
  return (draft?.dailySchedules || [])
    .filter(d => !day || d.dayIndex === day)
    .map(d => ({...d, items: (d.items || []).map((item, i) =>
      ({...item, day:d.dayIndex, stopIndex:i, number:++number}))}))
}

// 只保留当前草案的浏览位置，不写入保存的行程。
const positions = new WeakMap()
export function rememberDay(draft, day) {
  if (draft) positions.set(draft, day)
}
export function planPosition(draft) {
  const days = draft?.dailySchedules
  if (!days?.length) return 0
  const day = positions.get(draft)
  if (day === 0) return 0
  return Math.max(1, days.findIndex(d => d.dayIndex === day) + 1)
}

// Never bridge a missing stop or an overnight break.
export function dailyLegs(stops) {
  const legs = []
  for (let i = 1; i < stops.length; i++) {
    const a = stops[i-1], b = stops[i]
    if (a && b && a.day === b.day && b.number === a.number + 1) legs.push([a,b])
  }
  return legs
}

// A requested route is a preview only. Never silently add unscheduled places to a saved day.
export function requestedStops(text, day, items) {
  const match = text?.trim().match(/^我?第([一二三四五六七八九十]|\d+)天(?:我)?(?:想去|要去|去|想游览|安排去)([^。！？!?\n]+)[。！]?$/)
  if (!match || !day || (Number(match[1]) || '零一二三四五六七八九十'.indexOf(match[1])) !== day) return []
  const names = match[2].split(/[、，,→]/).map(s=>s.trim())
  if (names.length < 2 || names.length > 10 || names.some(s=>!s || s.length>30 || /第.+天/.test(s))) return []
  if (!names.some(name=>items.some(item=>item.name===name)) || names.every(name=>items.some(item=>item.name===name))) return []
  return names.map((name,i)=>({...items.find(item=>item.name===name), name, day, number:i+1, stopIndex:i}))
}
