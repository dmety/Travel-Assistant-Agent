import { test } from 'node:test'
import assert from 'node:assert/strict'
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { execFileSync, spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

// 只允许访问测试用的本地 Git 库。测试不接触团队视频或真实用户配置。
test('两台开发机同步、投稿、同名保护和本地修改保护', t => {
  const root = mkdtempSync(join(tmpdir(), 'home-films-'))
  t.after(() => rmSync(root, {recursive:true, force:true}))
  const remote = join(root, 'mock.git')
  const env = {...process.env, GIT_CONFIG_GLOBAL:join(root,'gitconfig'), GIT_CONFIG_NOSYSTEM:'1',
    GIT_ALLOW_PROTOCOL:'file', TRAVEL_DATA_DIR:'data', CI:''}
  const run = (cmd, ...args) => execFileSync(cmd, args, {env,cwd:root,stdio:'pipe'})
  const git = (...args) => run('git', ...args)
  git('init','--bare','-b','main',remote)
  git('config','--global','user.name','Test')
  git('config','--global','user.email','test@example.invalid')
  git('config','--global','url.' + remote.replaceAll('\\','/') + '.insteadOf',
    'https://github.com/LiChengziaaa/Travel-Assistant-Films.git')
  git('init','-b','main','seed')
  writeFileSync(join(root,'seed','README.md'),'keep')
  git('-C','seed','add','README.md')
  git('-C','seed','commit','-m','seed')
  git('-C','seed','push',remote,'main')
  function machine(id) {
    const path = join(root,id,'tools','home-films.mjs')
    mkdirSync(join(root,id,'tools'), {recursive:true})
    copyFileSync(new URL('../../tools/home-films.mjs',import.meta.url),path)
    return (...args) => run(process.execPath,path,...args)
  }
  const a = machine('a'), b = machine('b')
  a('sync')
  b('sync')
  const library = join(root,'b/data/home-films')
  assert.equal(readFileSync(join(library,'README.md'),'utf8'),'keep')
  if (['ffmpeg','ffprobe'].every(c => spawnSync(c,['-version']).status === 0)) {
    const clip = '01-山海.mp4'
    run('ffmpeg','-f','lavfi','-i','color=s=320x180:d=0.2','-c:v','libx264',clip)
    a('upload','--source','m-123',clip)
    assert.throws(() => a('upload',clip), /--replace/)
    b('sync')
    for (const file of [clip,'01-山海.jpg','01-山海.thumb.jpg'])
      assert.ok(readFileSync(join(library,file)).length > 0)
    assert.equal(JSON.parse(readFileSync(join(library,'credits.json')))[clip],'m-123')
    b('upload','--replace',clip)
    assert.deepEqual(JSON.parse(readFileSync(join(library,'credits.json'))),{})
  }
  writeFileSync(join(library,'README.md'),'pending')
  assert.throws(() => b('sync'), /未提交修改/)
  assert.equal(readFileSync(join(library,'README.md'),'utf8'),'pending')
})
