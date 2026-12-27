import type { Router } from 'vue-router'

export function registerTrainingRoutes(router: Router) {
  const remove = [
    ...['/stories', '/stories/:id'].map(path => router.addRoute({ path, component: () => import('../pages/training/Stories.vue'), meta: { title: '项目经历' } })),
    ...['/review', '/review/:id', '/practice', '/practice/:id'].map(path => router.addRoute({ path, component: () => import('../pages/training/TrainingWorkbench.vue'), meta: { title: '错题重练', trainingWorkspace: true } })),
  ]
  return () => remove.forEach(fn => fn())
}
