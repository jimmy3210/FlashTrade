<template>
  <div class="retention-page">
    <el-card class="policy-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>日志保留策略</h2>
            <p class="subtitle">设置数据库审计日志何时归档，以及何时清理归档记录。</p>
          </div>
          <el-button :loading="loading" @click="loadPolicies">刷新</el-button>
        </div>
      </template>

      <el-alert
        class="notice"
        title="启用的策略会在纽约时间的执行窗口内分批归档到期日志；归档超过全局保留期后永久删除。未解决的系统事件不会归档。"
        type="info"
        show-icon
        :closable="false"
      />

      <el-alert
        v-if="loadError"
        class="notice"
        title="日志保留策略加载失败"
        :description="loadError"
        type="error"
        show-icon
        :closable="false"
      />

      <el-table v-loading="loading" :data="policies" row-key="logType" empty-text="暂无策略">
        <el-table-column label="日志类型" min-width="180">
          <template #default="{ row }: { row: Policy }">{{ logTypeLabel(row.logType) }}</template>
        </el-table-column>
        <el-table-column label="保留天数" width="150">
          <template #default="{ row }: { row: Policy }">
            {{ row.configured && row.retentionDays !== null ? `${row.retentionDays} 天` : '未配置' }}
          </template>
        </el-table-column>
        <el-table-column label="有效" width="110">
          <template #default="{ row }: { row: Policy }">
            {{ row.configured ? (row.enabled ? '是' : '否') : '未配置' }}
          </template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="最近修改" min-width="190">
          <template #default="{ row }: { row: Policy }">{{ row.updatedAt || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }: { row: Policy }">
            <el-button link type="primary" :disabled="loading" @click="openEditor(row)">
              {{ row.configured ? '编辑' : '配置' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card class="policy-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>全局执行设置</h2>
            <p class="subtitle">归档期限从日志归档时起算；归档期满后永久删除。</p>
          </div>
        </div>
      </template>
      <el-form :model="schedule" label-position="top" class="schedule-form">
        <el-form-item label="归档后保留天数">
          <el-input-number
            v-model="schedule.archiveRetentionDays"
            :min="30"
            :step="30"
            :precision="0"
            :disabled="loading || scheduleSaving || !!loadError"
            controls-position="right"
          />
        </el-form-item>
        <el-form-item label="每天开始时间">
          <el-time-picker
            v-model="schedule.startTime"
            format="HH:mm"
            value-format="HH:mm"
            :clearable="false"
            :disabled="loading || scheduleSaving || !!loadError"
          />
        </el-form-item>
        <el-form-item label="每天停止时间">
          <el-time-picker
            v-model="schedule.stopTime"
            format="HH:mm"
            value-format="HH:mm"
            :clearable="false"
            :disabled="loading || scheduleSaving || !!loadError"
          />
        </el-form-item>
        <el-form-item label="时区">
          <span>{{ schedule.timeZone }}（纽约时间）</span>
        </el-form-item>
        <el-form-item class="schedule-action">
          <el-button
            type="primary"
            :loading="scheduleSaving"
            :disabled="loading || !!loadError"
            @click="saveSchedule"
          >
            保存全局设置
          </el-button>
        </el-form-item>
      </el-form>
      <p class="schedule-note">
        到停止时间后不再启动下一批，未完成的数据会在后续执行窗口继续处理。停止时间须不晚于 04:00。
      </p>
    </el-card>

    <el-dialog
      v-model="editorVisible"
      :title="selectedPolicy ? `${logTypeLabel(selectedPolicy.logType)}策略` : '日志保留策略'"
      width="440px"
      :close-on-click-modal="!saving"
      :close-on-press-escape="!saving"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="保留天数" prop="retentionDays">
          <el-input-number
            v-model="form.retentionDays"
            :min="1"
            :step="1"
            :precision="0"
            :disabled="saving"
            controls-position="right"
            class="full-width"
          />
        </el-form-item>
        <el-form-item label="有效">
          <el-switch v-model="form.enabled" :disabled="saving" />
          <span class="switch-label">{{ form.enabled ? '启用到期归档和清理' : '停用' }}</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="editorVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePolicy">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import request from '@/utils/request'

type LogType = 'OPERATION' | 'LOGIN' | 'API_CALL' | 'SYSTEM_EVENT'

interface Policy {
  logType: LogType
  configured: boolean
  enabled: boolean
  retentionDays: number | null
  updatedAt: string | null
}

interface PolicyForm {
  retentionDays: number | null
  enabled: boolean
}

interface Schedule {
  archiveRetentionDays: number
  startTime: string
  stopTime: string
  timeZone: string
  updatedAt: string | null
}

const policies = ref<Policy[]>([])
const loading = ref(false)
const saving = ref(false)
const scheduleSaving = ref(false)
const loadError = ref('')
const editorVisible = ref(false)
const selectedPolicy = ref<Policy | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<PolicyForm>({
  retentionDays: null,
  enabled: true
})
const schedule = reactive<Schedule>({
  archiveRetentionDays: 360,
  startTime: '02:00',
  stopTime: '03:45',
  timeZone: 'America/New_York',
  updatedAt: null
})

const rules: FormRules<PolicyForm> = {
  retentionDays: [
    { required: true, message: '请输入保留天数', trigger: 'change' },
    {
      validator: (_rule, value, callback) => {
        if (!Number.isInteger(value) || value <= 0) callback(new Error('保留天数必须是大于 0 的整数'))
        else callback()
      },
      trigger: 'change'
    }
  ]
}

const labels: Record<LogType, string> = {
  OPERATION: '操作日志',
  LOGIN: '登录日志',
  API_CALL: 'API 调用日志',
  SYSTEM_EVENT: '系统事件日志'
}

const logTypeLabel = (logType: LogType) => labels[logType] ?? logType

const loadPolicies = async () => {
  loading.value = true
  loadError.value = ''
  try {
    const [policyRows, scheduleSettings] = await Promise.all([
      request.get<Policy[]>('/api/v1/admin/log-retention-policies'),
      request.get<Schedule>('/api/v1/admin/log-retention-policies/schedule')
    ])
    policies.value = policyRows
    Object.assign(schedule, scheduleSettings)
  } catch {
    loadError.value = '请检查网络连接或稍后重试。'
  } finally {
    loading.value = false
  }
}

const openEditor = (policy: Policy) => {
  selectedPolicy.value = policy
  form.retentionDays = policy.retentionDays
  form.enabled = policy.enabled
  editorVisible.value = true
}

const savePolicy = async () => {
  if (!selectedPolicy.value || saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid || form.retentionDays === null) return

  saving.value = true
  try {
    await request.put(
      `/api/v1/admin/log-retention-policies/${selectedPolicy.value.logType}`,
      {
        retentionDays: form.retentionDays,
        enabled: form.enabled
      }
    )
    editorVisible.value = false
    ElMessage.success('日志保留策略已保存')
    await loadPolicies()
  } catch {
    ElMessage.error('保存失败，请检查网络连接或稍后重试。')
  } finally {
    saving.value = false
  }
}

const saveSchedule = async () => {
  if (scheduleSaving.value) return
  if (!Number.isInteger(schedule.archiveRetentionDays)
      || schedule.archiveRetentionDays < 30
      || schedule.archiveRetentionDays % 30 !== 0) {
    ElMessage.error('归档保留天数必须是至少 30 天的 30 天倍数。')
    return
  }
  if (schedule.stopTime <= schedule.startTime || schedule.stopTime > '04:00') {
    ElMessage.error('停止时间必须晚于开始时间且不得晚于纽约时间 04:00。')
    return
  }

  scheduleSaving.value = true
  try {
    const updated = await request.put<Schedule>(
      '/api/v1/admin/log-retention-policies/schedule',
      {
        archiveRetentionDays: schedule.archiveRetentionDays,
        startTime: schedule.startTime,
        stopTime: schedule.stopTime
      }
    )
    Object.assign(schedule, updated)
    ElMessage.success('全局执行设置已保存')
  } catch {
    ElMessage.error('保存失败，请检查网络连接或稍后重试。')
  } finally {
    scheduleSaving.value = false
  }
}

onMounted(loadPolicies)
</script>

<style scoped>
.retention-page {
  display: grid;
  gap: 16px;
}

.policy-card {
  border-radius: 4px;
}

.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.card-header h2 {
  margin: 0;
  font-size: 18px;
}

.subtitle {
  margin: 6px 0 0;
  color: #64748b;
  font-size: 13px;
}

.notice {
  margin-bottom: 16px;
}

.full-width {
  width: 100%;
}

.schedule-form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 16px;
}

.schedule-form :deep(.el-form-item) {
  margin-bottom: 0;
}

.schedule-action {
  margin-left: auto;
}

.schedule-note {
  margin: 14px 0 0;
  color: #64748b;
  font-size: 13px;
}

.switch-label {
  margin-left: 10px;
  color: #475569;
}

:deep(.el-button),
:deep(.el-input__wrapper),
:deep(.el-input-number),
:deep(.el-dialog),
:deep(.el-card) {
  border-radius: 4px;
}
</style>
