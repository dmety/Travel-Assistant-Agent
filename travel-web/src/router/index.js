import { createRouter, createWebHistory } from 'vue-router';
import { loadRouteStyles } from './styles.js';

const pages = [
  ['/', '首页', () => import('../views/home/Page.vue')],
  ['/explore', '实景图鉴', () => import('../views/home/Atlas.vue')],
  ['/login', '登录', () => import('../views/index/Page.vue')],
  ['/planner', '行程工作台', () => import('../views/planner/PlannerRoute.vue')],
  ['/admin', '管理后台', () => import('../views/admin/Page.vue')],
  ['/api-console', '接口测试台', () => import('../views/api-console/Page.vue')],
  ['/food', '美食推荐', () => import('../views/food/Page.vue')],
  ['/mobile', '移动端', () => import('../views/mobile/Page.vue')],
  ['/settings', '设置', () => import('../views/settings/Page.vue')],
  ['/demo', '功能体验', () => import('../views/demo/Page.vue')]
];

const routes = pages.map(([path, title, component]) => ({ path, component, meta: { title } }));
for (const path of ['/app', '/app.html']) {
  routes.push({ path, redirect: to => ({ path: '/login', query: to.query, hash: to.hash }) });
}
// 兼容已保存的 HTML 链接，保留查询参数和工作台锚点。
for (const [path] of pages) {
  const legacy = path === '/' ? '/index.html' : path + '.html';
  routes.push({ path: legacy, redirect: to => ({ path, query: to.query, hash: to.hash }) });
}

const router = createRouter({ history: createWebHistory(), routes });
router.beforeEach(async to => {
  if (to.path === '/' && ['mode','next','stay'].some(key => key in to.query)) {
    return { path: '/login', query: to.query, hash: to.hash }
  }
  // 列表和筛选公开，卡片、封面、随心逛及直接访问详情共用同一入口。
  if (to.path === '/explore' && to.query.spot) {
    const { http } = await import('../services/http.js')
    const session = await http.get('/api/account/me', { timeout: 5000 }).catch(() => null)
    if (session?.status !== 200 || !session.data?.username) {
      return { path: '/login', query: { next: to.fullPath } }
    }
    to.meta.reader = session.data.username
  }
})
router.beforeResolve(async to => { await loadRouteStyles(to.path); });
router.afterEach(to => {
  const title = to.path === '/login' && to.query.mode === 'register' ? '注册' : to.meta.title;
  document.title = title ? '出逃计划 · ' + title : '出逃计划';
});
export default router;
