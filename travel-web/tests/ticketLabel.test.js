import { test } from 'node:test'
import assert from 'node:assert/strict'
import { ticketLabel } from '../src/features/planner/ticketLabel.js'

test('不把未核验、冲突和过期票价当作当前价格', () => {
  for (const ticketStatus of [undefined, 'pending', 'unverified', 'expired', 'conflict', 'unknown']) {
    assert.equal(ticketLabel({ticket:'免费', ticketStatus}, ''), '')
    assert.equal(ticketLabel({ticket:'成人票 30 元', ticketStatus}), '票价待确认')
  }
  assert.equal(ticketLabel({ticket:'成人票 30 元，已过期',ticketStatus:'verified'}, ''), '')
  assert.equal(ticketLabel({ticket:'成人票 50 元',ticketStatus:'verified'}), '成人票 ¥50')
})

test('只显示当前单人成人票，跳过已过期和家庭套票', () => {
  const adult = {name:'成人票', adultTicket:true, validity:'current', facePrice:80}
  const ticketOptions = [{...adult, validity:'expired'}, {...adult, name:'亲子套票'}]
  assert.equal(ticketLabel({ticketOptions}, ''), '')
  assert.equal(ticketLabel({ticketOptions:[...ticketOptions, adult]}), '成人票约 ¥80')
  assert.equal(ticketLabel({ticketOptions:[adult],ticketStatus:'conflict'}, ''), '')
})
