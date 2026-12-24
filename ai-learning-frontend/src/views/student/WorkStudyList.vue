<template>
  <div class="work-study-list workspace-page">
    <PageHeader title="勤工俭学">
      <template #actions>
        <el-button @click="$router.push('/my-work-study')">我的岗位</el-button>
      </template>
    </PageHeader>

    <section class="filter-panel" aria-label="筛选岗位">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="岗位名称">
          <el-input v-model="searchForm.jobName" placeholder="请输入岗位名称" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </section>

    <ErrorNotice
      v-if="appliedFailed"
      title="申请状态未加载"
      message="无法确认哪些岗位已申请，申请入口已暂停，请重试。"
      retry-label="重新加载"
      :busy="checking"
      @retry="loadAppliedIds"
    />

    <ErrorNotice
      v-if="loadFailed"
      title="岗位列表未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadData"
    />

    <section v-else class="study-list" aria-label="岗位列表" v-loading="loading">
      <AppEmpty v-if="!list.length && !loading" :description="searchForm.jobName ? '未找到匹配岗位' : '暂无招聘中的岗位'" />
      <article v-for="row in list" :key="row.id" class="study-line">
        <div class="study-copy">
          <h2>{{ row.jobName }}</h2>
          <p>{{ row.workLocation || '地点待定' }} · {{ row.workHours || '时间待定' }}
            <span v-if="row.maxRecruit != null"> · 招聘 {{ row.maxRecruit }} 人</span></p>
          <p v-if="row.jobDesc">{{ row.jobDesc }}</p>
        </div>
        <strong>{{ row.hourlyRate != null ? row.hourlyRate + ' 元/小时' : '时薪待定' }}</strong>
        <div class="study-actions">
          <el-button :type="hasApplied(row) ? 'default' : 'primary'"
            :loading="applyingId === row.id" :disabled="!canApply(row)" @click="handleApply(row)">
            {{ hasApplied(row) ? '已申请' : '申请岗位' }}
          </el-button>
        </div>
      </article>
      <p v-if="checking" role="status">正在核对申请状态…</p>
      <el-pagination v-if="pagination.total > pagination.pageSize" :pager-count="5"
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
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'
import { getWorkStudies, applyForPosition, getMyApplications } from '@/api/workStudy'

const userStore = useUserStore()

const list = ref([])
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  list.value = []
  pagination.total = 0
})
const applyingId = ref(null)
const appliedIds = ref([])
const appliedFailed = ref(false)
const checking = ref(true)
const hasApplied = row => appliedIds.value.includes(String(row.id))
const canApply = row => !checking.value && !appliedFailed.value && applyingId.value === null && !hasApplied(row)

const searchForm = reactive({
  jobName: ''
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const loadAppliedIds = async () => {
  checking.value = true
  appliedFailed.value = false
  try {
    const ids = new Set()
    let loaded = 0
    for (let pageNum = 1; ; pageNum++) {
      const res = requireSuccess(await getMyApplications({ pageNum, pageSize: 100, studentId: Number(userStore.userId) }))
      const data = res.data
      if (![data, data?.records, data?.content, data?.data].some(Array.isArray)) throw new Error('申请状态不完整')
      const rows = getRecords(data)
      const previous = ids.size
      for (const row of rows) ids.add(String(row.workStudyId))
      loaded += rows.length
      if (loaded >= getTotal(data)) break
      if (ids.size === previous) throw new Error('申请状态不完整')
    }
    appliedIds.value = [...ids]
  } catch {
    appliedFailed.value = true
  } finally {
    checking.value = false
  }
}

const loadData = () => guarded(async (isCurrent) => {
  const params = {
    jobName: searchForm.jobName || undefined,
    status: 1, // 只显示招聘中的岗位
    pageNum: pagination.pageNum,
    pageSize: pagination.pageSize
  }
  const res = requireSuccess(await getWorkStudies(params))
  if (!isCurrent()) return
  list.value = getRecords(res.data)
  pagination.total = getTotal(res.data)
})

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadData()
}

const handleSearch = () => {
  pagination.pageNum = 1
  loadData()
}

const handleApply = async (row) => {
  if (!canApply(row)) return
  applyingId.value = row.id
  try {
    const res = await applyForPosition({
      workStudyId: row.id,
      studentId: Number(userStore.userId)
    })
    if (res.code === '200') {
      ElMessage.success('申请成功，请等待审核')
      appliedIds.value.push(String(row.id))
    }
  } catch (err) {
    // 全局已提示
  } finally {
    applyingId.value = null
  }
}

const handleReset = () => {
  searchForm.jobName = ''
  pagination.pageNum = 1
  loadData()
}

onMounted(() => {
  loadAppliedIds()
  loadData()
})
</script>

<style scoped src="./studyList.css"></style>
