<template>
  <div class="service-center">
    <CenterHeader title="AI 服务管理中心">
      <button type="button" :disabled="loading||running" @click="refresh">
        <el-icon :class="{'is-loading':loading}"><Refresh /></el-icon>刷新配置状态
      </button>
      <router-link to="/settings/assistants"><el-icon><ChatDotRound /></el-icon>助手设置</router-link>
    </CenterHeader>
    <section aria-labelledby="runtime-title" :aria-busy="loading">
      <div class="section-head">
        <div>
          <h2 id="runtime-title">当前生效的服务</h2>
          <p>手动检测将向所选服务发送样例，可能产生费用。</p>
        </div>
        <router-link to="/settings/models">模型设置 <el-icon><ArrowRight /></el-icon></router-link>
      </div>
      <p v-if="failed" role="alert" class="warning">无法读取当前配置，请稍后刷新配置状态。未发起检测。</p>
      <div class="capabilities">
        <article v-for="item in items" :key="item.role" :data-testid="'capability-'+item.role" :aria-labelledby="'service-'+item.role">
          <header>
            <span class="glyph" :class="item.role"><el-icon><component :is="item.icon" /></el-icon></span>
            <div>
              <h3 :id="'service-'+item.role">{{ item.title }}</h3>
              <p>{{ item.use }}</p>
            </div>
          </header>
          <dl>
            <div><dt>生效模型</dt><dd>
              <code>{{ item.name }}</code>
              <span v-if="item.origin" class="origin">{{ item.origin }}</span>
            </dd></div>
            <div><dt>配置状态</dt><dd>{{ item.config }}</dd></div>
            <div><dt>本次检测</dt>
              <dd aria-live="polite" class="result" :class="item.result.tone">
                <el-icon v-if="item.busy" class="is-loading"><Loading /></el-icon>
                <el-icon v-else-if="item.result.tone==='ok'"><CircleCheck /></el-icon>
                <el-icon v-else-if="item.result.tone==='problem'"><Warning /></el-icon>
                {{ item.result.label }}
              </dd>
            </div>
          </dl>
          <ul v-if="item.result.checks?.length" class="checks">
            <li v-for="check in item.result.checks" :key="check.name">
              <span>{{ check.label }}</span><span>{{ check.status }}{{ check.duration }}</span>
              <p v-if="check.hint" class="check-hint" role="status">{{ check.hint }}</p>
            </li>
          </ul>
          <footer>
            <router-link :to="{path:'/settings/models',query:{role:item.role}}">
              <el-icon><Setting /></el-icon>模型设置
            </router-link>
            <button v-if="item.busy" type="button" @click="cancelProbe(item.role)">停止等待</button>
            <button v-else type="button" class="primary" :disabled="!item.canProbe" @click="checkService(item)">
              {{ item.result.button }}
            </button>
          </footer>
        </article>
      </div>
      <p class="notice">检测结果仅对应本次样例。刷新配置或离开页面后，需要重新检测。</p>
    </section>
    <router-link class="back" to="/console"><el-icon><ArrowLeft /></el-icon>返回平台运营中心</router-link>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ArrowLeft, ArrowRight, ChatDotRound, CircleCheck, Loading, Refresh, Setting, Warning } from '@element-plus/icons-vue'
import { getModelStatus, probeActiveModel } from '@/api/configuration'
import { useModelProbes } from '@/composables/useModelProbes'
import { capabilities, probeSummary } from './serviceStatus'
import CenterHeader from './CenterHeader.vue'

const {probes, probeControllers, runProbe, cancelProbe, cancelAllProbes} = useModelProbes()
const loading = ref(true)
const failed = ref(false)
const status = ref([])
const running = computed(() => Object.keys(probeControllers).length > 0)
const items = computed(() => capabilities(status.value,loading.value).map(item=>{
  const busy=!!probeControllers[item.role]
  return {...item,busy,result:probeSummary(item.role,probes[item.role],busy)}
}))

async function refresh() {
  if (running.value) return
  loading.value=true
  failed.value=false
  status.value=[]
  for (const role of Object.keys(probes)) delete probes[role]
  try {
    const data=await getModelStatus()
    if (!Array.isArray(data)) throw new Error('Invalid status')
    status.value=data
  } catch {
    failed.value=true
  } finally {
    loading.value=false
  }
}

function checkService({role,canProbe}) {
  if (!canProbe || loading.value || probeControllers[role]) return
  runProbe(role,'当前生效配置',signal=>probeActiveModel(role,{signal}))
}
onMounted(refresh)
onBeforeUnmount(cancelAllProbes)
</script>

<style scoped src="./serviceOverview.css"></style>
