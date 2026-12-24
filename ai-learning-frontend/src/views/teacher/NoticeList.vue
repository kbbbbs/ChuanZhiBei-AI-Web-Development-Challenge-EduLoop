<template>
  <div class="notice-list workspace-page operations-page">
    <PageHeader
      :title="canEdit ? '通知管理' : '通知公告'">
      <template v-if="canEdit" #actions>
        <el-button type="primary" @click="handleCreate">发布通知</el-button>
      </template>
    </PageHeader>

    <section class="filter-panel" aria-label="筛选通知">
      <el-form :inline="true" :model="filter" @submit.prevent>
        <el-form-item label="通知标题">
          <el-input v-model="filter.title" placeholder="请输入通知标题" clearable @keyup.enter="resetAndLoad" />
        </el-form-item>
        <el-form-item label="通知类型">
          <el-select v-model="filter.noticeType" placeholder="通知类型" clearable>
            <el-option label="全部" value="" />
            <el-option label="通用" value="general" />
            <el-option label="课程" value="course" />
            <el-option label="考试" value="exam" />
            <el-option label="作业" value="homework" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="resetAndLoad">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </section>

    <ErrorNotice
      v-if="loadFailed"
      title="通知列表未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadNotices"
    />

    <section v-else class="table-panel" aria-label="通知列表">
      <el-table :data="noticeList" v-loading="loading">
        <el-table-column v-if="narrow" label="通知标题">
          <template #default="{ row }">
            <span class="row-title">{{ row.title }}</span>
            <small class="row-hint">{{ [audience(row.classId),noticeTypeLabel(row.noticeType),row.status === 1 ? '已发布' : '已撤回'].join(' · ') }}</small>
            <small class="row-hint">{{ formatLocalDateTime(row.createTime) }}</small>
          </template>
        </el-table-column>
        <template v-else>
          <el-table-column prop="id" label="ID" width="80" />
          <el-table-column prop="title" label="通知标题" min-width="180" show-overflow-tooltip />
          <el-table-column prop="noticeType" label="类型" width="110">
            <template #default="{ row }">
              {{ noticeTypeLabel(row.noticeType) }}
            </template>
          </el-table-column>
          <el-table-column label="教学班" width="120">
            <template #default="{ row }">
              {{ audience(row.classId) }}
            </template>
          </el-table-column>
          <el-table-column label="发布时间" width="180">
            <template #default="{ row }">
              {{ formatLocalDateTime(row.createTime) }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag v-if="row.status === 1" type="success">已发布</el-tag>
              <el-tag v-else type="info">已撤回</el-tag>
            </template>
          </el-table-column>
        </template>
        <el-table-column label="操作" :width="narrow ? ROW_SHEET_COLUMN_WIDTH : canEdit ? 260 : 120" fixed="right">
          <template #default="{ row }">
            <RowActions :label="row.title || `通知 ${row.id}`">
              <el-button size="small" @click="handleView(row)">查看</el-button>
              <el-button v-if="canEdit" size="small" type="primary" @click="handleEdit(row)">编辑</el-button>
              <el-button v-if="canEdit" size="small" type="danger" @click="handleDelete(row)">删除</el-button>
            </RowActions>
          </template>
        </el-table-column>
        <template #empty>
          <AppEmpty />
        </template>
      </el-table>

      <el-pagination
        v-if="pagination.pageNum > 1 || pagination.total > pagination.pageSize"
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        :layout="narrow ? 'total, prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
        @current-change="loadNotices"
        @size-change="handleSizeChange"
      />
    </section>

    <el-drawer v-model="detailVisible" title="通知详情" size="min(480px, 100vw)">
      <div v-loading="detailLoading" class="notice-detail">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="标题">{{ detail.title }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ noticeTypeLabel(detail.noticeType) }}</el-descriptions-item>
          <el-descriptions-item label="教学班">{{ detail.classId ? detail.classId : '全站' }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag v-if="detail.status === 1" type="success">已发布</el-tag>
            <el-tag v-else type="info">已撤回</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="发布时间">{{ formatLocalDateTime(detail.createTime) }}</el-descriptions-item>
          <el-descriptions-item label="正文">
            <div class="notice-content">{{ detail.content }}</div>
          </el-descriptions-item>
        </el-descriptions>
      </div>
    </el-drawer>

    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑通知' : '发布通知'" width="600px">
      <el-form :model="form" :rules="rules" ref="formRef" label-position="top">
        <el-form-item label="通知标题" prop="title">
          <el-input v-model="form.title" />
        </el-form-item>
        <el-form-item label="通知类型">
          <el-select v-model="form.noticeType" placeholder="请选择通知类型（可选）" filterable allow-create clearable>
            <el-option label="通用" value="general" />
            <el-option label="课程" value="course" />
            <el-option label="考试" value="exam" />
            <el-option label="作业" value="homework" />
          </el-select>
        </el-form-item>
        <el-form-item label="教学班">
          <el-select v-model="form.classId" placeholder="全站（所有班级）" clearable>
            <el-option v-for="cls in classList" :key="cls.id" :label="cls.className" :value="cls.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="通知正文" prop="content">
          <el-input v-model="form.content" type="textarea" :rows="6" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="1">已发布</el-radio>
            <el-radio v-if="form.id" :label="0">已撤回</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { useConfirm } from '@/composables/useConfirm'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import RowActions from '@/components/ui/RowActions.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { ROW_SHEET_COLUMN_WIDTH, useNarrowScreen } from '@/composables/useNarrowScreen'
import { getNotices, getNoticeById, createNotice, updateNotice, deleteNotice } from '@/api/notice'
import { getTeachingClasses } from '@/api/teachingClass'
import { formatLocalDateTime, getRecords, getTotal, requireSuccess, scopedTeacherParams } from '@/utils/apiHelpers'

const userStore = useUserStore()
const { confirmDelete, confirmSubmit } = useConfirm()
const formRef = ref(null)
const narrow = useNarrowScreen()

const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  noticeList.value = []
  pagination.total = 0
})
const submitLoading = ref(false)
const noticeList = ref([])
const classList = ref([])

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const filter = reactive({
  title: '',
  noticeType: ''
})

const dialogVisible = ref(false)
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = reactive({})

const canEdit = computed(() => {
  const role = userStore.roleCode
  return role === 'teacher' || role === 'admin'
})

const form = reactive({
  id: null,
  classId: null,
  title: '',
  content: '',
  noticeType: '',
  status: 1
})

const rules = {
  title: [{ required: true, message: '请输入通知标题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入通知正文', trigger: 'blur' }]
}

const noticeTypeLabel = value => ({
  general: '通用', course: '课程', exam: '考试', homework: '作业'
}[value] || value || '-')

const resetAndLoad = () => {
  pagination.pageNum = 1
  loadNotices()
}

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadNotices()
}

const loadNotices = () => guarded(async (isCurrent) => {
  const params = scopedTeacherParams(userStore, {
    pageNum: pagination.pageNum,
    pageSize: pagination.pageSize
  })
  if (filter.noticeType) {
    params.noticeType = filter.noticeType
  }
  if (filter.title && filter.title.trim()) {
    params.title = filter.title.trim()
  }
  const res = requireSuccess(await getNotices(params))
  if (!isCurrent()) return
  noticeList.value = getRecords(res.data)
  pagination.total = getTotal(res.data)
})

const handleReset = () => {
  filter.title = ''
  filter.noticeType = ''
  pagination.pageNum = 1
  loadNotices()
}

const loadClasses = async () => {
  try {
    const res = await getTeachingClasses(scopedTeacherParams(userStore, { pageNum: 1, pageSize: 100 }))
    if (res.code === '200') {
      classList.value = getRecords(res.data)
    }
  } catch (e) {
    // 忽略
  }
}

const handleView = async (row) => {
  detailVisible.value = true
  detailLoading.value = true
  try {
    Object.assign(detail, requireSuccess(await getNoticeById(row.id)).data)
  } catch (e) {
    // 全局已提示；关闭详情，避免继续显示上一条通知
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

function audience(id) {
  if (!id) return '全站'
  return classList.value.find(entry => String(entry.id) === String(id))?.className || '教学班 #' + id
}

const resetForm = () => {
  form.id = null
  form.classId = null
  form.title = ''
  form.content = ''
  form.noticeType = ''
  form.status = 1
}

const handleCreate = () => {
  resetForm()
  dialogVisible.value = true
}

const handleEdit = (row) => {
  resetForm()
  Object.assign(form, {
    id: row.id,
    classId: row.classId,
    title: row.title,
    content: row.content,
    noticeType: row.noticeType || '',
    status: row.status ?? 1
  })
  dialogVisible.value = true
}

const handleSubmit = async () => {
  if (!formRef.value || submitLoading.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid || submitLoading.value) return
    submitLoading.value = true
    try {
      const payload = {
        title: form.title,
        content: form.content,
        noticeType: form.noticeType || null,
        classId: form.classId || null,
        status: form.status
      }
      const withdrawing = payload.status === 0
      const scope = audience(payload.classId)
      if (withdrawing || !payload.classId) {
        const message = withdrawing ? `撤回「${payload.title}」？${scope}将不再看到这条通知。`
          : `向全站发布「${payload.title}」？所有班级都能看到这条通知。`
        if (!await confirmSubmit(message, {
          title: withdrawing ? '撤回通知' : '全站通知',
          confirmButtonText: withdrawing ? '确认撤回' : '确认发布',
          type: 'warning'
        })) return
      }
      const res = form.id ? await updateNotice(form.id, payload) : await createNotice(payload)
      if (res.code === '200') {
        ElMessage.success(withdrawing ? '通知已撤回' : form.id ? '通知已修改' : '通知已发布')
        dialogVisible.value = false
        resetAndLoad()
      }
    } catch (e) {
      // 全局已提示
    } finally {
      submitLoading.value = false
    }
  })
}

const handleDelete = async (row) => {
  if (submitLoading.value || !canEdit.value) return
  submitLoading.value = true
  try {
    const ok = await confirmDelete(`删除${audience(row.classId)}通知「${row.title}」？删除后无法恢复。`,
      { confirmButtonText: '删除通知' })
    if (!ok) return
    requireSuccess(await deleteNotice(row.id))
    ElMessage.success('通知已删除')
    resetAndLoad()
  } catch {
    // 失败保留当前列表，错误由请求层显示。
  } finally {
    submitLoading.value = false
  }
}

onMounted(async () => {
  if (canEdit.value) {
    await loadClasses()
  }
  await loadNotices()
})
</script>

<style scoped>
.notice-detail .notice-content {
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
