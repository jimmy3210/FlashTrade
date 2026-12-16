<template>
  <div class="company-view-page">
    <el-card v-loading="loading">
      <template #header>
        <div class="card-header">
          <h2>公司详情</h2>
          <div class="actions">
            <el-button @click="goBack">返回列表</el-button>
            <el-button type="primary" :disabled="!company" @click="editCompany">编辑公司</el-button>
          </div>
        </div>
      </template>

      <div v-if="loadError" class="load-error">
        <el-alert
          title="公司详情加载失败"
          :description="loadError"
          type="error"
          show-icon
          :closable="false"
        />
        <el-button type="primary" plain @click="loadCompany">重试</el-button>
      </div>

      <el-descriptions v-else-if="company" :column="2" border>
        <el-descriptions-item label="公司 ID">{{ company.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="company.isActive ? 'success' : 'info'">
            {{ company.isActive ? '已启用' : '已停用' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="公司名称">{{ company.name }}</el-descriptions-item>
        <el-descriptions-item label="分组数">{{ company.groupCount ?? 0 }}</el-descriptions-item>
        <el-descriptions-item label="创建时间" :span="2">
          {{ formatDate(company.createdAt) }}
        </el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card v-if="company">
      <template #header>
        <div class="card-header">
          <h2>业务数据保存期限</h2>
          <el-button :loading="retentionLoading" @click="loadRetention">刷新</el-button>
        </div>
      </template>

      <el-alert
        title="期限适用于已结束订单、成交记录、已平仓持仓及历史持仓快照；活动订单、未平仓或待核对持仓，以及当前账户/持仓快照不会清理。每日盈亏快照会至少保留到覆盖当前可查询的三个月业绩区间。超期数据在全局配置的清理窗口内分批永久删除（默认纽约时间 02:00–03:45）。"
        type="warning"
        show-icon
        :closable="false"
      />

      <el-alert
        v-if="retentionError"
        class="retention-error"
        title="业务数据保存期限加载失败"
        :description="retentionError"
        type="error"
        show-icon
        :closable="false"
      />

      <div class="retention-controls">
        <div>
          <div class="retention-label">公司保留期限</div>
          <el-select
            v-model="retentionDays"
            :disabled="retentionLoading || retentionSaving || !!retentionError"
            aria-label="公司业务数据保留期限"
          >
            <el-option :value="90" label="90 天（最低）" />
            <el-option :value="120" label="120 天" />
            <el-option :value="180" label="180 天" />
          </el-select>
        </div>
        <el-button
          type="primary"
          :loading="retentionSaving"
          :disabled="retentionLoading || retentionSaving || !!retentionError || retentionDays === null"
          @click="saveRetention"
        >
          保存期限
        </el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'

interface Company {
  id: number
  name: string
  isActive: boolean
  groupCount: number
  createdAt: string
}

interface CompanyDataRetention {
  companyId: number
  retentionDays: 90 | 120 | 180
  updatedAt: string
}

const route = useRoute()
const router = useRouter()
const company = ref<Company | null>(null)
const loading = ref(false)
const loadError = ref('')
const retentionDays = ref<CompanyDataRetention['retentionDays'] | null>(null)
const retentionLoading = ref(false)
const retentionSaving = ref(false)
const retentionError = ref('')
let activeRequest = 0
let activeRetentionRequest = 0

const errorMessage = (error: unknown) => {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'object' && error !== null && 'message' in error) {
    const message = error.message
    if (typeof message === 'string' && message) return message
  }
  return '请检查管理端 API 服务后重试'
}

const loadCompany = async () => {
  const requestId = ++activeRequest
  const id = Number(route.params.id)
  company.value = null
  loadError.value = ''

  if (!Number.isSafeInteger(id) || id <= 0) {
    loadError.value = '公司 ID 无效'
    loading.value = false
    return
  }

  loading.value = true
  try {
    const result = await request.get<Company>(`/api/v1/admin/companies/${id}`)
    if (!result || typeof result.id !== 'number' || typeof result.name !== 'string') {
      throw new Error('服务器返回的公司详情格式无效')
    }
    if (requestId === activeRequest) company.value = result
  } catch (error: unknown) {
    if (requestId === activeRequest) {
      loadError.value = errorMessage(error)
    }
  } finally {
    if (requestId === activeRequest) loading.value = false
  }
}

const loadRetention = async () => {
  const requestId = ++activeRetentionRequest
  const id = Number(route.params.id)
  retentionDays.value = null
  retentionError.value = ''

  if (!Number.isSafeInteger(id) || id <= 0) {
    retentionError.value = '公司 ID 无效'
    retentionLoading.value = false
    return
  }

  retentionLoading.value = true
  try {
    const result = await request.get<CompanyDataRetention>(
      `/api/v1/admin/companies/${id}/data-retention`
    )
    if (!result || result.companyId !== id || ![90, 120, 180].includes(result.retentionDays)) {
      throw new Error('服务器返回的业务数据保留设置无效')
    }
    if (requestId === activeRetentionRequest) retentionDays.value = result.retentionDays
  } catch {
    if (requestId === activeRetentionRequest) {
      retentionError.value = '请检查网络连接或稍后刷新；设置未加载前不会允许保存。'
    }
  } finally {
    if (requestId === activeRetentionRequest) retentionLoading.value = false
  }
}

const saveRetention = async () => {
  if (!company.value || retentionDays.value === null || retentionSaving.value) return

  try {
    await ElMessageBox.confirm(
      `确认将该公司的业务数据保留期限设为 ${retentionDays.value} 天吗？保存后，该期限会立即生效；超期的已结束订单、成交记录、已平仓持仓和历史持仓快照将在清理窗口被永久删除，无法恢复。每日盈亏快照会至少保留到覆盖当前可查询的三个月业绩区间。`,
      '确认业务数据保留期限',
      {
        type: 'warning',
        confirmButtonText: '确认保存',
        cancelButtonText: '取消'
      }
    )
  } catch {
    return
  }

  retentionSaving.value = true
  try {
    const updated = await request.put<CompanyDataRetention>(
      `/api/v1/admin/companies/${company.value.id}/data-retention`,
      { retentionDays: retentionDays.value }
    )
    if (!updated || updated.companyId !== company.value.id
        || ![90, 120, 180].includes(updated.retentionDays)) {
      throw new Error('服务器返回的业务数据保留设置无效')
    }
    retentionDays.value = updated.retentionDays
    ElMessage.success('公司业务数据保留期限已更新')
  } catch {
    ElMessage.warning('保存结果未确认，请刷新设置核对当前期限后再操作。')
  } finally {
    retentionSaving.value = false
  }
}

const formatDate = (value: string) => {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
}

const goBack = () => router.push({ name: 'CompanyList' })
const editCompany = () => {
  if (company.value) {
    router.push({ name: 'CompanyEdit', params: { id: company.value.id } })
  }
}

watch(() => route.params.id, () => {
  void loadCompany()
  void loadRetention()
}, { immediate: true })
</script>

<style scoped>
.company-view-page {
  min-width: 0;
}

.card-header,
.actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-header h2 {
  margin: 0;
  font-size: 18px;
}

.retention-error {
  margin-top: 16px;
}

.retention-controls {
  display: flex;
  align-items: flex-end;
  gap: 16px;
  margin-top: 20px;
}

.retention-label {
  margin-bottom: 8px;
  color: #475569;
  font-size: 13px;
}

.load-error {
  display: flex;
  align-items: center;
  gap: 12px;
}

.load-error :deep(.el-alert) {
  flex: 1;
}

@media (max-width: 640px) {
  .card-header {
    align-items: flex-start;
    flex-direction: column;
  }

  .company-view-page :deep(.el-descriptions__body .el-descriptions__table) {
    table-layout: auto;
  }

  .company-view-page :deep(.el-descriptions__cell) {
    overflow-wrap: anywhere;
  }

  .retention-controls {
    align-items: stretch;
    flex-direction: column;
  }
}
</style>
