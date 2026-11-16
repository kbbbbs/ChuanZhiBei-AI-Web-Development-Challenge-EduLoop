<template>
  <div class="course-list workspace-page">
    <PageHeader eyebrow="课程与班级" title="课程管理" description="创建课程、维护章节内容，并控制课程的上架状态。">
      <template #actions>
        <el-button @click="router.push('/teacher-knowledge-base')">整理旧资料归属</el-button>
        <el-button type="primary" @click="handleCreate">新建课程</el-button>
      </template>
    </PageHeader>

    <section class="filter-panel" aria-label="筛选课程">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="课程名称">
          <el-input v-model="searchForm.title" placeholder="请输入课程名称" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="searchForm.categoryId" placeholder="请选择分类" clearable>
            <el-option v-for="cat in categories" :key="cat.id" :label="cat.name" :value="cat.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </section>

    <ErrorNotice
      v-if="loadFailed"
      title="课程列表未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadCourses"
    />

    <section v-else class="table-panel" aria-label="课程列表">
      <el-table :data="courses" stripe v-loading="loading">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="title" label="课程名称" min-width="220">
          <template #default="{ row }"><span class="row-title">{{ row.title }}</span></template>
        </el-table-column>
        <el-table-column prop="difficulty" label="难度" width="130" />
        <el-table-column prop="studentCount" label="学生数" width="100" />
        <el-table-column prop="viewCount" label="浏览量" width="100" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.status === 1" type="success">正常</el-tag>
            <el-tag v-else-if="row.status === 2" type="info">草稿</el-tag>
            <el-tag v-else type="danger">下架</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" :width="narrow ? ROW_SHEET_COLUMN_WIDTH : 320" fixed="right">
          <template #default="{ row }">
            <RowActions :label="row.title">
              <el-button size="small" @click="handleDetail(row)">进入课程</el-button>
              <el-button v-if="row.status === 2" size="small" @click="router.push({ path: `/courses/${row.id}`, query: { setup: 'materials' } })">继续准备</el-button>
              <el-button size="small" type="primary" @click="handleEdit(row)">编辑</el-button>
              <el-button v-if="row.status !== 1" size="small" type="success" @click="handleEnable(row)">启用</el-button>
              <el-button size="small" type="danger" @click="handleDelete(row)">删除</el-button>
            </RowActions>
          </template>
        </el-table-column>
        <template #empty>
          <AppEmpty />
        </template>
      </el-table>

      <el-pagination
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        layout="total, sizes, prev, pager, next, jumper"
        @current-change="loadCourses"
        @size-change="handleSizeChange"
      />
    </section>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useConfirm } from '@/composables/useConfirm'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import RowActions from '@/components/ui/RowActions.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { ROW_SHEET_COLUMN_WIDTH, useNarrowScreen } from '@/composables/useNarrowScreen'
import { enableCourse, getCourses, deleteCourse } from '@/utils/course'
import { getCategories } from '@/utils/course'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'

const router = useRouter()
const { confirmDelete } = useConfirm()
const narrow = useNarrowScreen()

const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  courses.value = []
  pagination.total = 0
})
const deleteLoading = ref(false)
const searchForm = reactive({
  title: '',
  categoryId: null
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const courses = ref([])
const categories = ref([])

const loadCourses = () => guarded(async (isCurrent) => {
  const params = {
    ...searchForm,
    pageNum: pagination.pageNum,
    pageSize: pagination.pageSize
  }
  const res = requireSuccess(await getCourses(params))
  if (!isCurrent()) return
  courses.value = getRecords(res.data)
  pagination.total = getTotal(res.data)
})

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadCourses()
}

const handleSearch = () => {
  pagination.pageNum = 1
  loadCourses()
}

const loadCategories = async () => {
  try {
    const res = await getCategories()
    if (res.code === '200') {
      categories.value = res.data
    }
  } catch (e) {
    // 全局已提示
  }
}

const handleCreate = () => {
  router.push('/courses/create')
}

const handleDetail = (row) => {
  router.push(`/courses/${row.id}`)
}

const handleEdit = (row) => {
  router.push({ name: 'CourseCreate', query: { id: row.id } })
}

const handleEnable = async (row) => {
  try {
    const res = await enableCourse(row.id)
    if (res.code === '200') {
      ElMessage.success('课程已启用')
      loadCourses()
    }
  } catch (e) {
    // 全局已提示
  }
}

const handleDelete = async (row) => {
  try {
    const confirmed = await confirmDelete('确认删除此课程？')
    if (!confirmed) return
    deleteLoading.value = true
    const res = await deleteCourse(row.id)
    if (res.code === '200') {
      ElMessage.success('删除成功')
      loadCourses()
    }
  } catch (e) {
    // 全局已提示
  } finally {
    deleteLoading.value = false
  }
}

const handleReset = () => {
  searchForm.title = ''
  searchForm.categoryId = null
  pagination.pageNum = 1
  loadCourses()
}

onMounted(() => {
  loadCategories()
  loadCourses()
})
</script>
