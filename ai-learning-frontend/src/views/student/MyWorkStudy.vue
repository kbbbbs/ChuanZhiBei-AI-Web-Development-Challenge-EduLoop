<template>
  <div class="my-work-study workspace-page">
    <PageHeader title="我的岗位">
      <template #actions>
        <el-button @click="$router.push('/work-study-jobs')">浏览岗位</el-button>
      </template>
    </PageHeader>

    <section class="study-list" aria-label="我的申请">
      <div class="tab-strip">
        <el-tabs v-model="activeTab" @tab-change="handleTabChange">
          <el-tab-pane label="全部" name="all" />
          <el-tab-pane label="待审核" name="0" />
          <el-tab-pane label="已通过" name="1" />
          <el-tab-pane label="已拒绝" name="2" />
        </el-tabs>
      </div>

      <ErrorNotice
        v-if="loadFailed"
        title="申请记录未加载"
        message="请确认网络后重试。"
        retry-label="重新加载"
        :busy="loading"
        @retry="loadData"
      />

      <div v-else v-loading="loading">
        <AppEmpty v-if="!list.length && !loading" description="暂无申请记录" />
        <article v-for="row in list" :key="row.id" class="study-line">
          <strong :class="'status-'+row.auditStatus">{{ ['待审核','已通过','已拒绝'][row.auditStatus] || '状态未知' }}</strong>
          <div class="study-copy">
            <h2>{{ row.jobName }}</h2>
            <p>申请于 {{ row.applyTime ? new Date(row.applyTime).toLocaleString() : '未知时间' }}
              <span v-if="row.auditTime"> · 审核于 {{ new Date(row.auditTime).toLocaleString() }}</span></p>
            <details v-if="Number(row.auditStatus) === 2">
              <summary>拒绝原因</summary>
              <p>{{ row.rejectReason || '暂未填写拒绝原因' }}</p>
            </details>
            <details v-if="Number(row.auditStatus) === 1">
              <summary>劳务详情</summary>
              <p>{{ row.workMonth || '月份待填写' }} · {{ row.workHours ?? '—' }} 小时 · {{ row.hourlyRate ?? '—' }} 元/小时</p>
              <strong>劳务费 {{ row.totalAmount ?? '—' }} 元</strong>
            </details>
          </div>
        </article>
      </div>
      <el-pagination v-if="!loadFailed && pagination.total > pagination.pageSize" :pager-count="5"
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @current-change="loadData"
        @size-change="handleSizeChange"
      />
    </section>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useUserStore } from '@/store/user'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'
import { getMyApplications } from '@/api/workStudy'

const userStore = useUserStore()

const list = ref([])
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  list.value = []
  pagination.total = 0
})
const activeTab = ref('all')

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const loadData = () => guarded(async (isCurrent) => {
  const params = {
    pageNum: pagination.pageNum,
    pageSize: pagination.pageSize,
    studentId: Number(userStore.userId)
  }
  if (activeTab.value !== 'all') {
    params.auditStatus = Number(activeTab.value)
  }
  const res = requireSuccess(await getMyApplications(params))
  if (!isCurrent()) return
  list.value = getRecords(res.data)
  pagination.total = getTotal(res.data)
})

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadData()
}

const handleTabChange = () => {
  pagination.pageNum = 1
  loadData()
}

onMounted(() => {
  loadData()
})
</script>

<style scoped src="./studyList.css"></style>
<style scoped>
.status-1 {color:var(--positive)}
.status-2 {color:var(--critical)}
.tab-strip :deep(.el-tabs__header) {margin:0}
</style>
