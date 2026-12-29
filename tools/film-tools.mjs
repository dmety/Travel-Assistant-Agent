// 仅在上传或补齐本地播放版时准备工具。校验值来自该版本 GitHub Release 的未压缩文件。
import { execFile } from 'node:child_process'
import { createHash } from 'node:crypto'
import { createReadStream, createWriteStream } from 'node:fs'
import { mkdir, mkdtemp, rename, rm } from 'node:fs/promises'
import { homedir } from 'node:os'
import { join } from 'node:path'
import { pipeline } from 'node:stream/promises'
import { promisify } from 'node:util'
import { createGunzip } from 'node:zlib'

const exec = promisify(execFile)
const release = 'b6.1.1'
const url = 'https://github.com/eugeneware/ffmpeg-static/releases/download/' + release
const hashes = {
  'ffmpeg-darwin-arm64': 'a90e3db6a3fd35f6074b013f948b1aa45b31c6375489d39e572bea3f18336584',
  'ffmpeg-darwin-x64': 'ebdddc936f61e14049a2d4b549a412b8a40deeff6540e58a9f2a2da9e6b18894',
  'ffmpeg-linux-arm': '0afba4a11110e6e402053e0fc14c33a7eb207d7a588688ae87dba471a0f06c71',
  'ffmpeg-linux-arm64': '6bb182d0d75d23028db82e9e4f723ca69b853d055698486e6984ddb2c06fb8ce',
  'ffmpeg-linux-ia32': 'c6472eb993612db72ca50893a34137ba11173e60a1a4c028d4660a3f755d2490',
  'ffmpeg-linux-x64': 'e7e7fb30477f717e6f55f9180a70386c62677ef8a4d4d1a5d948f4098aa3eb99',
  'ffmpeg-win32-x64': '04e1307997530f9cf2fe35cba2ca7e8875ca91da02f89d6c7243df819c94ad00',
  'ffprobe-darwin-arm64': 'bb2db6f5d8cef919da12fbf592119a987202a8c060a886f3cab091f9cab90b64',
  'ffprobe-darwin-x64': 'fa3add0ce901f7241abe0dfc0155d958fc834aca3f8ce61f87cc712ae669c1e0',
  'ffprobe-linux-arm': 'e61ef24870ddc3b80aa8b435512a545bd889e4ed4c2fc7c885f7d3dabad2a53f',
  'ffprobe-linux-arm64': 'd17ae9b4c297d48e2521ba14e417bb0537c6ff77c584cdbcd6bb0d8d0307a2e8',
  'ffprobe-linux-ia32': 'a13b4cce0a4b9bd6714672e4df81076ec06f4c295d798162d48e3de68c781d6d',
  'ffprobe-linux-x64': '4f231a1960d83e403d08f7971e271707bec278a9ae18e21b8b5b03186668450d',
  'ffprobe-win32-x64': '3a7e2dc003dc2cd1472827e4c7c4f056ae1ae0ae7c5bbc580c99b49827351ba4',
}

async function usable(path, tool) {
  const args = tool === 'ffmpeg' ? ['-hide_banner','-encoders'] : ['-version']
  try {
    const {stdout} = await exec(path, args, {windowsHide:true, timeout:10000})
    return tool === 'ffmpeg' ? /\blibx264\b/.test(stdout) && /\bmjpeg\b/.test(stdout)
      : stdout.includes('ffprobe version')
  } catch { return false }
}

async function verified(path, digest) {
  const hash = createHash('sha256')
  try {
    for await (const chunk of createReadStream(path)) hash.update(chunk)
    return hash.digest('hex') === digest
  } catch (e) {
    if (e.code === 'ENOENT') return false
    throw e
  }
}

async function resolveTool(tool) {
  if (await usable(tool, tool)) return tool
  const windows = process.platform === 'win32'
  const platform = windows && process.arch === 'arm64' ? 'win32-x64' : process.platform + '-' + process.arch
  const asset = tool + '-' + platform
  const digest = hashes[asset]
  if (!digest) throw Error(platform + ' 暂无自动安装包，请安装 ' + tool)
  const base = process.env.TRAVEL_WEB_TOOLCHAIN || join(process.env.LOCALAPPDATA || join(homedir(), '.cache'), 'travel-assistant-web')
  const folder = join(base, 'film-tools', release, platform)
  const path = join(folder, windows ? tool + '.exe' : tool)
  if (!await verified(path, digest)) {
    console.log('[首页视频] 正在自动下载 ' + tool + ' 到本机缓存')
    await mkdir(folder, {recursive:true})
    const temp = await mkdtemp(join(folder, '.download-'))
    try {
      const file = join(temp, tool)
      const response = await fetch(url + '/' + asset + '.gz', {signal:AbortSignal.timeout(180000)})
      if (!response.ok) throw Error('HTTP ' + response.status)
      await pipeline(response.body, createGunzip(), createWriteStream(file, {mode:0o700}))
      if (!await verified(file, digest)) throw Error('文件校验失败')
      // 下载完成后原子替换。另一开发进程可能已先完成安装。
      if (!await verified(path, digest)) await rename(file, path)
    } catch (e) {
      throw Error(tool + ' 自动下载失败（' + e.message + '），请检查 GitHub 连接和缓存目录')
    } finally {
      await rm(temp, {recursive:true, force:true})
    }
  }
  if (!await usable(path, tool)) throw Error('已下载的 ' + tool + ' 无法运行，请检查系统兼容性')
  return path
}

let ready
export function filmTools() {
  return ready ??= Promise.all([resolveTool('ffmpeg'), resolveTool('ffprobe')])
    .then(([ffmpeg, ffprobe]) => ({ffmpeg, ffprobe}))
    .catch(error => { ready = undefined; throw error })
}
