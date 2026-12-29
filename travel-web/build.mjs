import { refreshFilms, startFilmDrop } from '../tools/home-films.mjs';
import { createRequire } from 'node:module';
import { pathToFileURL, fileURLToPath } from 'node:url';
import { resolve, dirname } from 'node:path';

import { mkdirSync, mkdtempSync, rmSync, copyFileSync, existsSync, readFileSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { parseArgs } from 'node:util';

const root = dirname(fileURLToPath(import.meta.url));
const hash = createHash('sha256').update(readFileSync(resolve(root, 'package-lock.json'))).digest('hex');
// 默认使用桌面任务临时目录，由父进程在构建结束后清理。
if (!process.env.TRAVEL_WEB_TOOLCHAIN) {
  const parent = resolve(root, '../../Codex临时文件/Travel-Assistant-Agent');
  mkdirSync(parent, { recursive: true });
  const temporary = mkdtempSync(resolve(parent, 'travel-web-'));
  let result;
  try {
    result = spawnSync(process.execPath, [fileURLToPath(import.meta.url), ...process.argv.slice(2)], {
      stdio: 'inherit', env: { ...process.env, TRAVEL_WEB_TOOLCHAIN: temporary }
    });
  } finally {
    try { rmSync(temporary, { recursive: true, force: true }); }
    catch (error) { console.warn('临时依赖清理失败：', temporary, error.message); }
  }
  process.exit(result?.status ?? 1);
}
const cacheRoot = process.env.TRAVEL_WEB_TOOLCHAIN;
// 不同依赖版本使用独立目录，避免 Windows 上运行中的进程锁住原生模块。
const cache = resolve(cacheRoot, hash);
mkdirSync(cache, { recursive: true });
for (const file of ['package.json', 'package-lock.json']) {
  copyFileSync(resolve(root, file), resolve(cache, file));
}
const require = createRequire(resolve(cache, 'package.json'));
const stamp = resolve(cache, '.travel-web-lock');
if (!existsSync(resolve(cache, 'node_modules/vite/package.json')) ||
    !existsSync(stamp) || readFileSync(stamp, 'utf8') !== hash) {
  const result = spawnSync(process.platform === 'win32' ? 'npm.cmd' : 'npm', ['ci', '--prefix', cache, '--cache', resolve(cacheRoot, 'npm-cache')], { stdio: 'inherit', shell: process.platform === 'win32' });
  if (result.status !== 0) process.exit(result.status || 1);
  writeFileSync(stamp, hash);
}
const { build, createServer, preview } = await import(pathToFileURL(require.resolve('vite')).href);
const { default: vue } = await import(pathToFileURL(require.resolve('@vitejs/plugin-vue')).href);
const { values: args } = parseArgs({
  options: {
    dev: { type: 'boolean' }, preview: { type: 'boolean' },
    host: { type: 'string' }, port: { type: 'string' }, strictPort: { type: 'boolean' }
  }
});
const apiTarget = process.env.TRAVEL_WEB_API_URL || 'http://127.0.0.1:' + (process.env.SERVER_PORT || '8080');
const proxy = { '^/api/': { target: apiTarget, changeOrigin: true } };
const port = args.port === undefined ? undefined : Number(args.port);
if (port !== undefined && (!Number.isInteger(port) || port < 1 || port > 65535)) {
  throw new Error('端口必须是 1 到 65535 之间的整数');
}
const config = {
  configFile: false,
  root,
  cacheDir: resolve(cache, '.vite'),
  plugins: [vue({ template: { transformAssetUrls: false } })],
  resolve: { alias: {
    vue: require.resolve('vue/dist/vue.runtime.esm-bundler.js'),
    axios: resolve(dirname(require.resolve('axios/package.json')), 'dist/esm/axios.js'),
    'vue-router': resolve(dirname(require.resolve('vue-router/package.json')), 'dist/vue-router.mjs')
  } },
  define: { __VUE_OPTIONS_API__: false, __VUE_PROD_DEVTOOLS__: false, __VUE_PROD_HYDRATION_MISMATCH_DETAILS__: false },
  server: {
    host: args.host || '127.0.0.1', port, strictPort: args.strictPort,
    fs: { allow: [root, cache] }, proxy
  },
  preview: { host: args.host || '127.0.0.1', port, strictPort: args.strictPort, proxy },
  build: {
    outDir: resolve(root, '../travel-server/target/generated-web/static'),
    emptyOutDir: true,
    assetsInlineLimit: 0,
    rollupOptions: { input: resolve(root, 'index.html') }
  }
};
const output = resolve(root, '../travel-server/target/generated-web/static');
function copySharedStyles() {
  for (const name of ['tokens.css', 'components.css']) {
    copyFileSync(resolve(root, 'src/assets/styles', name), resolve(output, name));
  }
}
// 旧播放库需要显式启用，普通构建和开发服务不连接 GitHub 播放库。
const syncFilms = !process.env.CI && process.env.TRAVEL_FILMS_SYNC === 'github';
const dropFilms = syncFilms && process.env.TRAVEL_FILMS_DROP === 'public';
if (syncFilms) {
  if (args.dev || args.preview) {
    void refreshFilms();
    setInterval(refreshFilms, 120000).unref();
  } else {
    await refreshFilms();
  }
}
if (args.dev) {
  const server = await createServer(config);
  await server.listen();
  server.printUrls();
  if (dropFilms) startFilmDrop(server.httpServer);
} else if (args.preview) {
  if (!existsSync(resolve(output, 'index.html'))) throw new Error('请先执行 npm run build');
  const server = await preview(config);
  server.printUrls();
  if (dropFilms) startFilmDrop(server.httpServer);
} else {
  await build(config);
  copySharedStyles();
}
