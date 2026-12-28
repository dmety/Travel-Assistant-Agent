// 开发者共用私有库。浏览器和已部署的 JAR 都不接触 Git 凭据。
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'
import { constants, existsSync } from 'node:fs'
import { copyFile, lstat, mkdir, mkdtemp, readdir, rename, rm, stat, writeFile } from 'node:fs/promises'
import { basename, dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { parseArgs } from 'node:util'

const exec = promisify(execFile)
const root = dirname(dirname(fileURLToPath(import.meta.url)))
const data = resolve(root, process.env.TRAVEL_DATA_DIR || 'data')
const library = join(data, 'home-films')
const repo = 'LiChengziaaa/Travel-Assistant-Films.git'
const https = 'https://github.com/' + repo
const ssh = 'git@github.com:' + repo
const env = { ...process.env, GIT_TERMINAL_PROMPT:'0', GCM_INTERACTIVE:'never', GIT_HTTP_LOW_SPEED_LIMIT:'1024', GIT_HTTP_LOW_SPEED_TIME:'20' }
// Git hooks and IDEs can pass the parent repository's index to child processes.
for (const key of ['GIT_DIR', 'GIT_WORK_TREE', 'GIT_INDEX_FILE', 'GIT_COMMON_DIR']) delete env[key]
env.GIT_SSH_COMMAND ??= 'ssh -o BatchMode=yes'
async function git(cwd, ...args) {
  const result = await exec('git', ['-c', 'credential.interactive=false', ...args],
    { cwd, env, windowsHide:true, timeout:300000 })
  return result.stdout.trim()
}

async function sync() {
  await mkdir(data, { recursive:true })
  const dir = await lstat(library).catch(e => { if (e.code !== 'ENOENT') throw e })
  if (dir && !dir.isDirectory()) throw Error('请检查 home-films 目录')
  if (!dir || !(await readdir(library)).length) {
    const origin = await git(root, 'config', '--get', 'remote.origin.url').catch(() => '')
    const remote = /^(git@github\.com:|ssh:\/\/git@github\.com\/)/.test(origin) ? ssh : https
    const temp = await mkdtemp(join(data, '.films-download-'))
    try {
      await git(temp, 'clone', '--depth=1', '--branch', 'main', remote, 'library')
      // 只在下载完成后向后端展示完整片单。
      await rename(join(temp, 'library'), library)
    } finally {
      await rm(temp, { recursive:true, force:true })
    }
  } else {
    if (!(await lstat(join(library, '.git')).catch(() => null))?.isDirectory())
      throw Error('保留原有的非 Git 视频目录，不自动覆盖')
    const origin = await git(library, 'config', '--get', 'remote.origin.url')
    if (![https, ssh].includes(origin.endsWith('.git') ? origin : origin + '.git') || await git(library, 'branch', '--show-current') !== 'main')
      throw Error('非团队视频库 main 分支，已跳过同步')
    if (await git(library, 'status', '--porcelain', '-uno'))
      throw Error('视频库有未提交修改，已暂停同步')
    await git(library, 'fetch', '--quiet', 'origin', 'main')
    // 不能把本地未推送的提交连同别人的视频一起上传。
    await git(library, 'merge-base', '--is-ancestor', 'HEAD', 'origin/main')
    await git(library, 'merge', '--ff-only', 'origin/main')
  }
  const logo = join(library, 'credit.png')
  const dest = join(root, 'travel-web/src/assets/discover/mediastorm/credit.png')
  if (!existsSync(dest) && (await lstat(logo).catch(() => null))?.isFile()) {
    await mkdir(dirname(dest), { recursive:true })
    await copyFile(logo, dest, constants.COPYFILE_EXCL).catch(e => { if (e.code !== 'EEXIST') throw e })
  }
}

// 开发服务器在后台检查，普通构建等待首次拉取。没有私库权限也能正常构建。
let syncing
export function refreshFilms() {
  if (process.env.CI || process.env.TRAVEL_FILMS_SYNC === 'off') return
  return syncing ??= sync().catch(e => {
    console.warn('[首页视频] ' + (e.code ? '同步未完成，请检查网络、Git 登录和私库权限' : e.message)
      + '。继续使用本地影片或内置背景。')
  }).finally(() => { syncing = undefined })
}

async function prepare(folder, file) {
  const name = basename(file)
  if (!/^[\p{L}\p{N}][\p{L}\p{N} _-]{0,99}\.mp4$/u.test(name))
    throw Error('请使用简短的地名和小写 .mp4 扩展名，例如 11-洱海.mp4')
  const input = resolve(file)
  const stem = name.slice(0, -4)
  const files = [name, stem + '.jpg', stem + '.thumb.jpg']
  if (files.some(path => existsSync(join(folder, path)))) throw Error('本批文件重名')
  const {stdout} = await exec('ffprobe', ['-v','error','-select_streams','v:0','-show_entries',
    'stream=codec_name','-of','csv=p=0',input])
  if (stdout.trim() !== 'h264') throw Error(name + ' 需要先转为 H.264 MP4')
  const ffmpeg = (...args) => exec('ffmpeg', ['-loglevel','error','-nostdin','-n',...args], {cwd:folder})
  await ffmpeg('-i',input,'-map','0:v:0','-an','-c:v','copy','-map_metadata','-1',
    '-map_chapters','-1','-movflags','+faststart',name)
  if ((await stat(join(folder,name))).size >= 100 * 1024 ** 2) throw Error(name + ' 请压缩到 100 MiB 以下')
  for (const [index, width] of [[1,1920],[2,320]]) {
    await ffmpeg('-i',name,'-frames:v','1','-vf','scale=min(iw\\,' + width + '):-2','-q:v','2',files[index])
  }
  return files
}

async function upload(files, {replace, source}) {
  if (!files.length) throw Error('用法：node tools/home-films.mjs upload 11-洱海.mp4')
  if (source !== undefined && (files.length !== 1 || !/^m-[0-9]+$/.test(source)))
    throw Error('--source 仅适用于单个视频，请填写影视飓风素材编号')
  await sync()
  // 单独的临时工作区和索引，避免把本机的其他文件夹或暂存修改带入视频提交。
  const temp = await mkdtemp(join(data, '.films-upload-'))
  const stage = join(temp, 'stage')
  try {
    await git(library, 'worktree', 'add', '--detach', '--no-checkout', stage, 'origin/main')
    await git(stage, 'read-tree', 'HEAD')
    const assets = []
    const credits = await git(stage, 'ls-files', '--', 'credits.json')
      ? JSON.parse(await git(stage, 'show', 'HEAD:credits.json')) : {}
    const previous = JSON.stringify(credits)
    for (const file of files) {
      if (!replace && await git(stage, 'ls-files', '--', ':(icase,literal)' + basename(file)))
        throw Error('已有同名视频，确认替换时加 --replace')
      assets.push(...await prepare(stage, file))
      if (source) credits[basename(file)] = source
      else delete credits[basename(file)]
    }
    if (JSON.stringify(credits) !== previous) {
      await writeFile(join(stage, 'credits.json'), JSON.stringify(credits, null, 2) + '\n')
      assets.push('credits.json')
    }
    await git(stage, 'add', '--', ...assets)
    if (!(await git(stage, 'diff', '--cached', '--name-only'))) throw Error('视频没有变化')
    await git(stage, 'commit', '-m', '更新首页影片 ' + files.map(f => basename(f)).join('、'))
    await git(stage, 'push', 'origin', 'HEAD:refs/heads/main')
    console.log('已上传到团队视频库，共 ' + files.length + ' 段')
  } finally {
    if (existsSync(join(stage, '.git'))) await git(library, 'worktree', 'remove', '--force', stage)
    await rm(temp, { recursive:true, force:true })
  }
  await refreshFilms()
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const {positionals:[command,...files], values} = parseArgs({
      options:{replace:{type:'boolean'},source:{type:'string'}}, allowPositionals:true
    })
    if (command === 'upload') await upload(files, values)
    else if (command === 'sync') await sync()
    else throw Error('请选择 sync 或 upload')
  } catch (e) {
    console.error('[首页视频] ' + (e.code === 'ENOENT' ? '缺少命令或文件 ' + e.path :
      e.code ? '操作未完成，请检查 Git 权限、网络、影片格式及远端更新。' : e.message))
    process.exitCode = 1
  }
}
