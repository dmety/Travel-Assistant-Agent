const orders = new WeakMap()

// 每日独立记录逆向移动。回到原路线后丢弃历史，保留原攻略和导出能力。
function applyMove(draft, day, from, to, state) {
  day.items.splice(to, 0, day.items.splice(from, 1)[0])
  day.reordered = day.items.some((item, i) => item !== state.original[i])
  draft.reordered = draft.dailySchedules.some(d => d.reordered)
  if (!day.reordered) orders.delete(day)
}

export function moveStop(draft, day, from, to) {
  if (from === to || !day.items[from] || !day.items[to]) return
  const state = orders.get(day) || {original:day.items.slice(), history:[]}
  state.history.push({from:to, to:from})
  orders.set(day, state)
  applyMove(draft, day, from, to, state)
}

export function canUndoStop(day) {
  return !!day.reordered && !!orders.get(day)?.history.length
}

export function undoStop(draft, day) {
  if (!canUndoStop(day)) return
  const state = orders.get(day)
  const {from,to} = state.history.pop()
  applyMove(draft, day, from, to, state)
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
