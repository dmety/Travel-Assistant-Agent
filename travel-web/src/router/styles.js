// 各页面原有的全局样式按路由切换，避免相互覆盖。
const tokens = () => import('../assets/styles/tokens.css?inline');
const components = () => import('../assets/styles/components.css?inline');
const styles = {
  '/': [() => import('../assets/styles/pages/home.css?inline')],
  '/explore': [() => import('../assets/styles/pages/home.css?inline')],
  '/login': [() => import('../assets/styles/pages/index.css?inline')],
  '/planner': [() => import('../assets/styles/pages/planner.css?inline')],
  '/admin': [tokens, () => import('../assets/styles/pages/admin.css?inline')],
  '/api-console': [() => import('../assets/styles/pages/api-console.css?inline')],
  '/food': [tokens, components, () => import('../assets/styles/pages/food.css?inline')],
  '/mobile': [tokens, components],
  '/settings': [() => import('../assets/styles/pages/settings.css?inline')],
  '/demo': [tokens]
};

export async function loadRouteStyles(path) {
  const parts = await Promise.all((styles[path] || []).map(load => load()));
  let element = document.getElementById('route-styles');
  if (!element) {
    element = document.createElement('style');
    element.id = 'route-styles';
    document.head.appendChild(element);
  }
  element.textContent = parts.map(part => part.default).join('\n');
}
