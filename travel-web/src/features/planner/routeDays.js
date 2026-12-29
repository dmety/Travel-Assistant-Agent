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
