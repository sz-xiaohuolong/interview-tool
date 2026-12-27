<script setup lang="ts">
import { onModelConfigurationChanged } from './model-settings'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from './components/layout/AppLayout.vue'
import { request } from './api'
import type { Health } from './types'
import ReportTools from './components/training/ReportTools.vue'
import LinkedConfigure from './components/training/LinkedConfigure.vue'
import SessionPracticeTools from './components/training/SessionPracticeTools.vue'
import { navigationFor, trainingNavigation } from './navigation'

const props = withDefaults(defineProps<{ trainingEnabled?: boolean }>(), { trainingEnabled: true })
const route = useRoute()
const health = ref<Health | null>(null)
const loaded = ref(false)
const location = computed(() => navigationFor(route.path))
const label = computed(() =>
  !loaded.value
    ? '正在连接'
    : !health.value
      ? '后端未连接'
      : health.value.provider === 'mock'
        ? '测试模式 · Mock'
        : health.value.configured
          ? `模型已配置 · ${health.value.model}`
          : '模型待配置',
)

async function refreshHealth() {
  try { health.value = await request<Health>('/health') }
  catch { health.value = null }
  finally { loaded.value = true }
}

onMounted(refreshHealth)
onModelConfigurationChanged(refreshHealth)
</script>

<template>
  <AppLayout
    :provider-label="label"
    :mock="health?.provider === 'mock'"
    :configured="health?.configured || false"
    :demo="health?.demo || false"
    :training-enabled="props.trainingEnabled"
  >
    <template v-if="props.trainingEnabled" #training-navigation>
      <RouterLink to="/review" custom v-slot="{ href, navigate }">
        <a
          :href="href"
          @click="navigate"
          aria-label="专项训练"
          title="专项训练"
          class="nav-item"
          :class="{ 'router-link-active': location.primary === 'training' }"
          :aria-current="location.primary === 'training' ? 'page' : undefined"
        >
          <span v-if="location.primary === 'training'" class="nav-pill" aria-hidden="true" />
          <span class="nav-text">专项训练</span>
        </a>
      </RouterLink>
    </template>

    <section
      v-if="props.trainingEnabled && location.training && !route.meta.trainingWorkspace"
      class="training-training-navigation"
      aria-label="专项训练模块"
    >
      <h2>专项训练</h2>
      <nav class="training-subnav" aria-label="持续训练">
        <RouterLink v-for="item in trainingNavigation" :key="item.to" :to="item.to" custom v-slot="{ href, navigate }">
          <a
            :href="href"
            @click="navigate"
            :class="{ 'router-link-active': location.training.to === item.to }"
            :aria-current="location.training.to === item.to ? 'page' : undefined"
          >
            {{ item.title }}
          </a>
        </RouterLink>
      </nav>
    </section>

    <div class="training-route-surface">
      <LinkedConfigure
        v-if="props.trainingEnabled && route.path === '/configure/quick' && typeof route.query.trainingLinkId === 'string'"
        :key="route.fullPath"
      />
      <RouterView
        v-else
        :key="route.meta.trainingWorkspace ? 'training-workspace' : route.meta.jobSearchWorkspace ? 'job-search-workspace' : route.fullPath"
        v-slot="{ Component }"
      >
        <component :is="Component">
          <template #report-tools>
            <ReportTools
              v-if="props.trainingEnabled && route.path.startsWith('/reports/')"
              :key="route.fullPath"
              :session-id="String(route.params.id)"
            />
            <SessionPracticeTools
              v-if="props.trainingEnabled && route.path.startsWith('/reports/')"
              :key="`practice-${route.fullPath}`"
              :session-id="String(route.params.id)"
            />
          </template>
        </component>
      </RouterView>
    </div>
  </AppLayout>
</template>
