<template>
  <section class="lab" aria-label="学习率实验">
    <div class="plot">
      <div class="plot-heading">
        <div><small>互动课件示例　/　机器学习</small><h2>学习率如何影响收敛？</h2></div>
        <button type="button" @click="rate = initial" aria-label="重置实验" title="重置实验">
          <el-icon><RefreshLeft /></el-icon>
        </button>
      </div>
      <svg viewBox="0 0 480 248" role="img" :aria-label="'二次函数上的两次更新，位置为 ' + trajectory">
        <defs>
          <linearGradient id="loss-fill" x1="0" y1="0" x2="0" y2="1">
            <stop stop-color="#619cfb" stop-opacity="0.01"/><stop offset="1" stop-color="#80d8ff" stop-opacity=".3"/>
          </linearGradient>
        </defs>
        <g stroke="#d2e8ff" stroke-opacity=".11">
          <path v-for="n in 9" :key="n" :d="'M'+x(n-5)+' 12V218'"/>
          <path v-for="n in 5" :key="'y'+n" :d="'M18 '+(206-42*(n-1))+'H462'"/>
        </g>
        <path d="M18 206H462M240 8V219" stroke="#95b6df" stroke-opacity=".6"/>
        <path d="M48 38 Q240 374 432 38V206H48Z" fill="url(#loss-fill)" />
        <path d="M48 38 Q240 374 432 38" fill="none" stroke="#93c4ff" stroke-width="3" stroke-linecap="round" />
        <g font-size="14" fill="#d5e6ff" text-anchor="middle">
          <text v-for="tick in [-4,-2,0,2,4]" :key="tick" :x="x(tick)" y="238">{{ fmt(tick) }}</text>
          <text x="464" y="196" font-style="italic">x</text>
          <text x="241" y="42" fill="#f5faff" font-size="18" font-style="italic">f(x) = x²</text>
        </g>
        <polyline :points="points.map(v => x(v)+','+y(v)).join(' ')" fill="none" stroke="#68f1d0" stroke-width="2.2" stroke-dasharray="5 5"/>
        <g v-for="(v,i) in points" :key="'p'+i" :transform="'translate('+x(v)+' '+y(v)+')'">
          <circle r="13" :fill="colors[i]" opacity=".21"/>
          <circle r="6" :fill="colors[i]" stroke="#122b56" stroke-width="2"/>
        </g>
      </svg>
      <output data-testid="demo-trajectory" aria-live="polite">{{ trajectory }}</output>
    </div>
    <div class="controls">
      <label for="demo-rate">学习率 <span>α</span></label>
      <input id="demo-rate" aria-label="学习率" type="range" min="0.05" max="1" step="0.05" v-model.number="rate"/>
      <strong>{{ rate.toFixed(2) }}</strong>
    </div>
    <p>{{ hint }}</p>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { RefreshLeft } from '@element-plus/icons-vue'

const initial = .75
const rate = ref(initial)
const colors = ['#ffc66d','#fff','#62ffcc']
const x = v => 240 + 48 * v
const y = v => 206 - 10.5 * v * v
const fmt = v => String(+v.toFixed(2)).replace('-', '−')
const points = computed(() => {
  const factor = 1 - 2 * rate.value
  return [-4, -4 * factor, -4 * factor * factor]
})
const trajectory = computed(() => points.value.map(fmt).join(' → '))
const hint = computed(() => {
  if (rate.value === 1) return '两次更新后回到起点，损失一直是 16。'
  if (rate.value === .5) return '只要一步，就到了最低点。'
  return rate.value > .5 ? '每一步都会越过最低点，但离它越来越近。' : '两次更新都在最低点左侧，逐步靠近 0。'
})
</script>

<style scoped>
.lab {
  padding: 9px;
  background: var(--surface-base);
  color: var(--text-strong);
  border: 1px solid var(--line-subtle);
  border-radius: 26px;
  box-shadow: 0 35px 82px -36px rgb(25 58 130 / 40%), 0 8px 20px -10px rgb(17 58 111 / 16%);
  min-width: 0;
}
.plot { color: white; padding: clamp(18px, 2vw, 32px); border-radius: 18px; background: radial-gradient(ellipse at top right,#1a6085,transparent 63%),linear-gradient(145deg,#112646,#1d4092); }
.plot-heading { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.plot-heading small { color: #98eede; font-size: 12px; letter-spacing: .08em; }
h2 { color: white; font-size: clamp(17px,1.55vw,24px); margin: 8px 0 0; }
button { width: 38px; height: 38px; display: grid; place-items: center; color: white; font-size: 20px; border-radius: 50%; background: #ffffff12; border: 1px solid #ffffff44; cursor:pointer; flex: none; }
button:hover { background: #ffffff30; }
.plot > svg { display: block; width: 100%; margin: 12px 0; }
output { display: block; text-align: center; font: 600 clamp(17px,1.45vw,23px) var(--font-mono); color: #92f4dc; }
.controls { display: flex; gap: 16px; padding: 20px 6% 0; align-items: center; }
label { font-weight: 600; }
label span { color: var(--text-subtle); }
input { min-width: 0; flex: 1; accent-color: var(--accent); cursor: ew-resize; }
strong { color: var(--accent); font: 600 17px var(--font-mono); }
p { color: var(--text-subtle); margin: 8px 6% 14px; font-size: var(--text-sm); }
</style>
