const originalOrder = new WeakMap()

// 支持退回初始顺序，返回后继续沿用原攻略与导出逻辑。
export function moveStop(draft, day, from, to) {
  if (!originalOrder.has(day)) originalOrder.set(day, day.items.slice())
  day.items.splice(to, 0, day.items.splice(from, 1)[0])
  day.reordered = day.items.some((item, i) => item !== originalOrder.get(day)[i])
  draft.reordered = draft.dailySchedules.some(d => d.reordered)
}

// 后端按原路线重新生成时间段。调整过的日期只采用已核对的景点，不沿用旧交通与时间估算。
export function scheduleOrder(draft, schedules = []) {
  if (!draft?.reordered) return schedules
  const mismatch = () => { throw new Error('景点与当前草案不一致，尚未保存。请检查日期和路线后再试。') }
  if (draft.dailySchedules.length !== schedules.length) mismatch()
  return schedules.map((schedule, index) => {
    const day = draft.dailySchedules[index]
    if (!day.reordered) return schedule
    const pool = [...(schedule.activities || [])]
    const activities = day.items.map(item => {
      const found = pool.findIndex(activity => activity.title === item.name)
      if (found < 0) mismatch()
      const [activity] = pool.splice(found, 1)
      return {...activity, time:'待定', startTime:null, endTime:null}
    })
    return {...schedule, note:'手动调整过游览顺序，请重新确认交通和开放时间。', activities}
  })
}
