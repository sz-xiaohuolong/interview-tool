<script setup lang="ts">
import { computed, ref } from 'vue'
import { RefreshCw, ChevronDown, LockKeyhole } from 'lucide-vue-next'
import { DAILY_QUOTES, getTodayQuote } from '../../utils/dailyQuotes'

const offset = ref(0)
const currentQuote = computed(() => getTodayQuote(offset.value))
function nextQuote() { offset.value = (offset.value + 1) % DAILY_QUOTES.length }
</script>

<template>
  <footer class="daily-quote-wrap">
    <section class="daily-quote" aria-labelledby="daily-quote-title">
      <div class="daily-quote-header">
        <h2 id="daily-quote-title">每日一句</h2>
        <button type="button" class="daily-quote-refresh" aria-label="换一句面试提醒" @click="nextQuote">
          <RefreshCw :size="13" aria-hidden="true" /><span>换一句</span>
        </button>
      </div>
      <div class="daily-quote-content" aria-live="polite" aria-atomic="true">
        <Transition name="quote-fade" mode="out-in">
          <div :key="currentQuote.text" class="daily-quote-line">
            <p class="daily-quote-text">{{ currentQuote.text }}</p>
            <p class="daily-quote-category">{{ currentQuote.category }}</p>
          </div>
        </Transition>
      </div>
      <details class="daily-quote-privacy">
        <summary title="展开查看资料与模型服务说明">
          <LockKeyhole :size="13" aria-hidden="true" />
          <span>本地私人空间</span>
          <ChevronDown :size="12" class="privacy-caret" aria-hidden="true" />
        </summary>
        <p>资料与记录保存在本机。真实练习使用你配置的模型服务。</p>
      </details>
    </section>
  </footer>
</template>

<style scoped>
.daily-quote-wrap {
  margin-top: auto;
  padding: 0 36px 20px;
}
.daily-quote {
  max-width: 1400px;
  margin: 0 auto;
  display: flex;
  align-items: center;
  gap: 14px;
  min-height: 40px;
  padding: 7px 16px;
  border-radius: 14px;
  color: var(--ink-3);
  font-size: 12.5px;
  background: rgba(255, 255, 255, 0.44);
  border: 1px solid rgba(30, 52, 72, 0.07);
  backdrop-filter: blur(12px);
}
:root[data-theme="room"] .daily-quote {
  background: rgba(210, 228, 244, 0.04);
  border-color: rgba(200, 222, 240, 0.08);
}
.daily-quote-header { display: contents; }
.daily-quote-header h2, .daily-quote-category { display: none; }
.daily-quote-content { min-width: 0; flex: 1; order: -1; }
.daily-quote-line { min-width: 0; }
.daily-quote-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--ink-2);
}
.daily-quote-refresh {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  padding: 4px 8px;
  color: var(--ink-2);
  font-size: 12.5px;
  white-space: nowrap;
  transition: background 0.15s ease, color 0.15s ease;
}
.daily-quote-refresh:hover {
  background: rgba(38, 60, 80, 0.07);
  color: var(--ink);
}
.daily-quote-privacy { position: relative; }
.daily-quote-privacy summary {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 8px;
  border-radius: 8px;
  white-space: nowrap;
  list-style: none;
  color: var(--ink-3);
  transition: background 0.15s ease, color 0.15s ease;
}
.daily-quote-privacy summary::-webkit-details-marker { display: none; }
.daily-quote-privacy summary:hover {
  background: rgba(38, 60, 80, 0.07);
  color: var(--ink);
}
.daily-quote-privacy p {
  position: absolute;
  bottom: calc(100% + 8px);
  right: 0;
  width: 248px;
  padding: 12px 14px;
  border-radius: 14px;
  border: 1px solid rgba(30, 52, 72, 0.1);
  background: rgba(255, 255, 255, 0.96);
  color: var(--ink-2);
  font-size: 12.5px;
  line-height: 1.65;
  box-shadow: 0 18px 36px -18px rgba(20, 40, 60, 0.35);
  backdrop-filter: blur(16px);
  z-index: 15;
}
:root[data-theme="room"] .daily-quote-privacy p {
  background: rgba(24, 33, 42, 0.96);
  border-color: rgba(200, 222, 240, 0.14);
}
.quote-fade-enter-active,
.quote-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}
.quote-fade-enter-from { opacity: 0; transform: translateY(3px); }
.quote-fade-leave-to { opacity: 0; transform: translateY(-3px); }

@media (max-width: 900px) {
  .daily-quote-wrap {
    padding: 0 18px 86px;
  }
}
@media (max-width: 600px) {
  .daily-quote-wrap { padding: 0 14px 88px; }
  .daily-quote { gap: 8px; padding: 6px 10px; }
  .daily-quote-refresh,
  .daily-quote-privacy summary { min-height: 36px; }
  .daily-quote-privacy summary span,
  .daily-quote-privacy .privacy-caret { display: none; }
}
</style>
