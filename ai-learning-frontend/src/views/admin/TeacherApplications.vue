<template>
  <div class="teacher-applications workspace-page operations-page">
    <PageHeader title="教师入驻审核">
      <template #actions>
        <el-radio-group :model-value="status" aria-label="审核状态" @change="switchStatus">
          <el-radio-button v-for="(label,index) in labels" :key="label" :value="index">{{ label }}</el-radio-button>
        </el-radio-group>
      </template>
    </PageHeader>

    <section class="filter-panel" aria-label="筛选申请">
      <el-form :inline="true" @submit.prevent="search">
        <el-form-item label="关键词">
          <el-input v-model="keyword" placeholder="用户名、姓名、邮箱或电话" clearable />
        </el-form-item>
        <el-form-item>
          <el-button native-type="submit" type="primary">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </section>

    <ErrorNotice v-if="loadFailed" title="申请列表未加载" message="请确认网络后重试。"
      retry-label="重新加载" :busy="loading" @retry="loadApplications" />
    <section v-else class="table-panel" aria-label="申请列表">
      <header class="table-panel-head">
        <h2 data-testid="application-total">{{ labels[status] }} · {{ loading ? '…' : pagination.total }} 份</h2>
        <el-button text :disabled="loading" @click="loadApplications"><el-icon><Refresh /></el-icon>刷新</el-button>
      </header>
      <el-table :data="applications" v-loading="loading" row-key="id">
        <template #empty><AppEmpty /></template>
        <el-table-column label="申请人" min-width="139">
          <template #default="{row}">
            <strong>{{ row.nickname || row.username }}</strong>
            <small>{{ row.username }}</small>
          </template>
        </el-table-column>
        <el-table-column v-if="!narrow" label="联系方式" min-width="166">
          <template #default="{row}">
            {{ row.email || '未填邮箱' }}
            <small>{{ row.phone || '未填电话' }}</small>
          </template>
        </el-table-column>
        <el-table-column v-if="!narrow" prop="reason" label="申请说明" min-width="184" show-overflow-tooltip />
        <el-table-column v-if="!narrow" label="提交时间" width="157">
          <template #default="{row}">{{ timestamp(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="84">
          <template #default="{row}">
            <el-tag :type="tags[row.status]">{{ labels[row.status] || '未知' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="104" fixed="right">
          <template #default="{row}">
            <el-button link type="primary" @click="open(row.id)">查看申请</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="pagination.pageNum" v-model:page-size="pagination.pageSize"
        :total="pagination.total" :page-sizes="[5,10,20,50]" :pager-count="5"
        :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
        @change="loadApplications" />
    </section>

    <el-dialog :model-value="requested != null" title="教师申请详情" width="560px" align-center append-to-body
      :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving"
      @update:model-value="visible => { if (!visible) close() }">
      <div class="review-content">
        <p v-if="notice" class="result-note" role="status">{{ notice }}</p>
        <div v-if="details.loadFailed.value" role="alert">
          申请暂不可用，请核对权限和申请编号。
          <el-button link type="primary" @click="loadDetail">重试</el-button>
        </div>
        <el-skeleton v-else-if="details.loading.value" :rows="4" animated />
        <template v-else-if="record">
          <header class="identity">
            <span aria-hidden="true">{{ (record.nickname || record.username || '申').slice(0,1) }}</span>
            <div><h3>{{ record.nickname || record.username }}</h3><small>{{ record.username }} · 申请编号 {{ record.id }}</small></div>
            <el-tag :type="tags[record.status]">{{ labels[record.status] }}</el-tag>
          </header>
          <dl>
            <dt>提交时间</dt><dd>{{ timestamp(record.createTime) }}</dd>
            <dt>邮箱</dt><dd>{{ record.email || '未填写' }}</dd>
            <dt>电话</dt><dd>{{ record.phone || '未填写' }}</dd>
            <dt>申请说明</dt><dd>{{ record.reason || '未填写' }}</dd>
            <template v-if="record.status !== 0">
              <dt>处理时间</dt><dd>{{ timestamp(record.reviewTime) }}</dd>
              <dt>审核意见</dt><dd>{{ record.reviewComment || '未填写' }}</dd>
            </template>
          </dl>
          <div v-if="decision" class="confirmation">
            <p>{{ decision === 1 ? '确认通过后，将为该申请人创建教师账号。' : '确认拒绝后，申请将结束，不会创建账号。' }}</p>
            <el-input v-model="comment" aria-label="审核意见" placeholder="审核意见（可选）" type="textarea"
              :rows="3" maxlength="255" show-word-limit :disabled="saving" />
          </div>
        </template>
      </div>
      <template #footer>
        <div v-if="decision" class="review-actions">
          <el-button :disabled="saving" @click="cancelDecision">取消</el-button>
          <el-button :type="decision === 1 ? 'primary' : 'danger'" :loading="saving" @click="confirm">
            {{ decision === 1 ? '确认通过' : '确认拒绝' }}
          </el-button>
        </div>
        <div v-else class="review-actions">
          <el-button @click="close">关闭详情</el-button>
          <template v-if="record?.status === 0">
            <el-button type="danger" plain @click="decision = 2">拒绝</el-button>
            <el-button type="primary" @click="decision = 1">通过</el-button>
          </template>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { useNarrowScreen } from '@/composables/useNarrowScreen'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'

const route = useRoute()
const router = useRouter()
const narrow = useNarrowScreen()
const labels = ['待审核','已通过','已拒绝']
const tags = ['warning','success','danger']
const timestamp = value => value ? String(value).replace('T',' ').slice(0,16) : '—'
const status = computed(() => ['1','2'].includes(route.query.status) ? Number(route.query.status) : 0)
const keyword = ref('')
const appliedKeyword = ref('')
const applications = ref([])
const pagination = reactive({pageNum:1,pageSize:10,total:0})
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  applications.value = []
  pagination.total = 0
})

function loadApplications() {
  return guarded(async current => {
    const { data } = requireSuccess(await request.get('/teacher-applications', {
      params:{status:status.value, keyword:appliedKeyword.value, pageNum:pagination.pageNum, pageSize:pagination.pageSize}
    }))
    if (!current()) return
    if (!Array.isArray(data?.records) || !Number.isSafeInteger(data.total)) throw Error('申请列表不可用')
    applications.value = getRecords(data)
    pagination.total = getTotal(data)
    // If the last pending item on this page was processed, move back to a valid page.
    const lastPage = Math.max(1,Math.ceil(pagination.total / pagination.pageSize))
    if (pagination.pageNum > lastPage) {
      pagination.pageNum = lastPage
      return loadApplications()
    }
  })
}
function search() {
  pagination.pageNum = 1
  appliedKeyword.value = keyword.value.trim()
  loadApplications()
}
function reset() {
  keyword.value = ''
  search()
}
function switchStatus(value) {
  router.replace({query:{status:value}})
}
watch(status, search, {immediate:true})

// The detail URL is an identifier only. Fetch the latest record even if it
// falls outside the list page. Nothing in a URL may submit a review.
const requested = computed(() => route.query.applicationId)
const record = ref(null)
const decision = ref(null)
const comment = ref('')
const saving = ref(false)
const notice = ref('')
const details = useGuardedLoad(() => { record.value = null })

function open(id) {
  router.replace({query:{status:status.value,applicationId:id}})
}
function close() {
  if (!saving.value) switchStatus(status.value)
}
function cancelDecision() {
  decision.value = null
  comment.value = ''
}
function loadDetail() {
  const id = requested.value
  record.value = null
  decision.value = null
  return details.guarded(async current => {
    if (typeof id !== 'string' || !/^[1-9]\d*$/.test(id) || Number(id)>2147483647) throw Error('无效编号')
    const {data} = requireSuccess(await request.get('/teacher-applications/'+id,{silent:true}))
    if (!current()) return
    if (String(data?.id)!==id || ![0,1,2].includes(data?.status)) throw Error('申请不匹配')
    record.value = data
    if (status.value === 0 && data.status !== 0 && !notice.value) {
      notice.value = '该申请已处理，已刷新待审核列表。'
      loadApplications()
    }
  })
}

watch(requested, id => {
  details.reset()
  cancelDecision()
  notice.value = ''
  record.value = null
  if (id != null) loadDetail()
}, {immediate:true})

async function confirm() {
  if (saving.value || !decision.value || record.value?.status !== 0) return
  const id = requested.value
  const selected = decision.value
  saving.value = true
  try {
    const result = await request.post('/teacher-applications/'+id+'/review', {
      status:selected, reviewComment:comment.value.trim()
    }, {silent:true})
    if (id !== requested.value) return
    const conflict = result?.code === '409'
    if (!conflict) requireSuccess(result)
    notice.value = conflict ? '该申请已处理，已刷新审核结果。' : (selected === 1 ? '已通过教师申请。' : '已拒绝教师申请。')
    await Promise.all([loadApplications(),loadDetail()])
  } catch (error) {
    if (id !== requested.value) return
    // A timed out write may have succeeded. Read back before offering another decision.
    notice.value = error.response?.status === 409 ? '该申请已处理，已刷新审核结果。' :
      (error.message || '审核请求未完成')+'。请核对最新状态。'
    await Promise.all([loadApplications(),loadDetail()])
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.table-panel-head h2 {font-size:16px;color:var(--text-strong)}
.table-panel-head .el-icon {margin-right:6px}
small {display:block;font-size:12px;line-height:1.7;color:var(--text-subtle)}
.review-content {max-height:calc(100dvh - 196px);overflow:auto;overflow-wrap:anywhere}
.identity {display:flex;align-items:center;gap:14px;padding:16px;background:var(--surface-sunken);border-radius:4px}
.identity > span:first-child {display:grid;place-items:center;border-radius:4px;flex:0 0 42px;height:42px;background:var(--surface-base);color:var(--accent);font-size:18px}
.identity div {min-width:0;flex:1}
.identity h3 {margin:0 0 3px;color:var(--text-strong);font-size:18px}
dl {display:grid;grid-template-columns:5em minmax(0,1fr);gap:12px;margin:20px 4px 0;line-height:1.65}
dt {color:var(--text-subtle)}
dd {margin:0;white-space:pre-wrap;color:var(--text-strong)}
.result-note,.confirmation p {padding:12px;background:var(--surface-accent);color:var(--text-strong);line-height:1.6;border-radius:9px}
.result-note {margin:0 0 12px}
.review-actions {display:flex;justify-content:flex-end;align-items:center}
@media (max-width:720px) {
  .identity {gap:8px;padding:12px}
  .identity > span:first-child {flex-basis:34px;height:34px}
  dl {gap:8px;margin-top:14px}
  .review-actions .el-button {padding-inline:11px}
}
</style>
