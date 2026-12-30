import { test } from 'node:test'
import assert from 'node:assert/strict'
import { suggestAlbums } from '../src/features/planner/albumSearch.js'

const albums = [
  {id:'丽江/丽江古城',place:{city:'丽江',name:'丽江古城'},points:['木府东门','木府','狮子山万古楼']},
  {id:'丽江/束河古镇',place:{city:'丽江',name:'束河古镇'},points:['四方街']},
  {id:'武汉/黄鹤楼公园',place:{city:'武汉',name:'黄鹤楼'},points:['主楼']}
]

test('按景区、全称、城市或内部看点检索，精确看点排在相似名称前',()=>{
  assert.equal(suggestAlbums(albums,' 木府 ')[0].point,'木府')
  assert.equal(suggestAlbums(albums,'万古楼')[0].point,'狮子山万古楼')
  assert.equal(suggestAlbums(albums,'武汉黄鹤楼')[0].album,albums[2])
  assert.equal(suggestAlbums(albums,'黄鹤楼公园')[0].album,albums[2])
  assert.equal(suggestAlbums(albums,'丽江市').length,2)
})
test('空输入与无匹配不产生建议，限制结果数量且保留原始顺序',()=>{
  assert.deepEqual(suggestAlbums(albums,' '),[])
  assert.deepEqual(suggestAlbums(albums,'尚未收录'),[])
  assert.equal(suggestAlbums(albums,'丽江',1).length,1)
  assert.equal(albums[0].points[0],'木府东门')
})
