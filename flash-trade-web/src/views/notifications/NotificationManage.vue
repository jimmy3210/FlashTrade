<template>
  <div class="notification-page">
    <el-card class="compose-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>发布通知</h2>
            <p class="subtitle">一次性通知或按指定时区重复发送；停用后不再产生新通知。</p>
          </div>
        </div>
      </template>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        class="notification-form"
        @submit.prevent="createCampaign"
      >
        <el-form-item label="标题（可选）" prop="title">
          <el-input v-model="form.title" maxlength="100" :disabled="saving" />
        </el-form-item>
        <el-form-item label="消息内容" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="4"
            maxlength="4000"
            show-word-limit
            :disabled="saving"
          />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="通知对象" prop="targetType">
            <el-select v-model="form.targetType" :disabled="saving" @change="form.targetId = null">
              <el-option v-if="isSuperAdmin" label="全部交易用户" value="ALL" />
              <el-option label="公司分组" value="COMPANY" />
              <el-option label="指定用户" value="USER" />
            </el-select>
          </el-form-item>
          <el-form-item
            v-if="form.targetType !== 'ALL'"
            :label="form.targetType === 'COMPANY' ? '公司' : '用户'"
            prop="targetId"
          >
            <el-select
              v-model="form.targetId"
              filterable
              :loading="targetsLoading"
              :disabled="saving || targetsLoading || !!targetsError"
              :no-data-text="form.targetType === 'COMPANY' ? '暂无公司' : '暂无用户'"
              :placeholder="form.targetType === 'COMPANY' ? '选择公司' : '选择用户'"
            >
              <template v-if="form.targetType === 'COMPANY'">
                <el-option
                  v-for="company in companies"
                  :key="company.id"
                  :label="company.name"
                  :value="company.id"
                  :disabled="!company.isActive"
                />
              </template>
              <template v-else>
                <el-option
                  v-for="user in users"
                  :key="user.userId"
                  :label="`${user.username} (${user.loginId})`"
                  :value="user.userId"
                  :disabled="user.deleteFlag !== 0"
                />
              </template>
            </el-select>
          </el-form-item>
          <el-form-item label="发送频率" prop="scheduleType">
            <el-select v-model="form.scheduleType" :disabled="saving">
              <el-option label="一次性" value="ONCE" />
              <el-option label="每天" value="DAILY" />
              <el-option label="每周" value="WEEKLY" />
              <el-option label="每月" value="MONTHLY" />
            </el-select>
          </el-form-item>
          <el-form-item label="开始时间" prop="startsAt">
            <el-date-picker
              v-model="form.startsAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              :disabled="saving"
              :clearable="false"
            />
          </el-form-item>
          <el-form-item v-if="form.scheduleType !== 'ONCE'" label="结束时间（可选）">
            <el-date-picker
              v-model="form.endsAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              :disabled="saving"
              clearable
            />
          </el-form-item>
          <el-form-item label="时区">
            <el-input :model-value="zoneId" disabled />
          </el-form-item>
        </div>
        <el-alert
          v-if="targetsError"
          class="form-alert"
          title="通知对象加载失败"
          :description="targetsError"
          type="error"
          show-icon
          :closable="false"
        />
        <el-alert
          v-if="submitError"
          class="form-alert"
          :title="submitError"
          type="error"
          show-icon
          :closable="false"
        />
        <div class="actions">
          <el-button :loading="targetsLoading" :disabled="saving" @click="loadTargets">
            重新加载对象
          </el-button>
          <el-button type="primary" :loading="saving" :disabled="targetsLoading || !!targetsError" @click="createCampaign">
            创建通知
          </el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="campaign-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>通知计划</h2>
            <p class="subtitle">已发送通知保留在用户端最近一周列表；停用不会删除已送达记录。</p>
          </div>
          <el-button :loading="loading" @click="loadCampaigns">刷新</el-button>
        </div>
      </template>
      <el-alert
        v-if="loadError"
        title="通知计划加载失败"
        :description="loadError"
        type="error"
        show-icon
        :closable="false"
      />
      <el-table v-else v-loading="loading" :data="campaigns" row-key="id" empty-text="暂无通知计划">
        <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
        <el-table-column label="对象" min-width="170">
          <template #default="{ row }: { row: Campaign }">{{ targetLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="频率" width="100">
          <template #default="{ row }: { row: Campaign }">{{ scheduleLabel(row.scheduleType) }}</template>
        </el-table-column>
        <el-table-column prop="nextRunAt" label="下次发送（UTC）" min-width="180">
          <template #default="{ row }: { row: Campaign }">{{ row.nextRunAt || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }: { row: Campaign }">
            <el-tag :type="row.active ? 'success' : 'info'">{{ row.active ? '启用' : '已停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }: { row: Campaign }">
            <el-button v-if="row.active" link type="danger" @click="deactivate(row)">停用</el-button>
            <span v-else>—</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import request from '@/utils/request'
import { loadAdminCompanies, type AdminCompanyOption } from '@/utils/adminCompanies'

type TargetType = 'ALL' | 'COMPANY' | 'USER'
type ScheduleType = 'ONCE' | 'DAILY' | 'WEEKLY' | 'MONTHLY'

interface UserOption {
  userId: number
  loginId: string
  username: string
  companyId: number | null
  deleteFlag: number
}

interface Campaign {
  id: number
  title: string
  content: string
  targetType: TargetType
  targetId: number | null
  scheduleType: ScheduleType
  startsAt: string
  endsAt: string | null
  zoneId: string
  nextRunAt: string | null
  active: boolean
  createdAt: string
}

interface NotificationForm {
  title: string
  content: string
  targetType: TargetType
  targetId: number | null
  scheduleType: ScheduleType
  startsAt: string
  endsAt: string
}

const formRef = ref<FormInstance>()
const zoneId = Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
const isSuperAdmin = ref(false)
const targetsLoading = ref(false)
const targetsError = ref('')
const companies = ref<AdminCompanyOption[]>([])
const users = ref<UserOption[]>([])
const campaigns = ref<Campaign[]>([])
const loading = ref(false)
const loadError = ref('')
const saving = ref(false)
const submitError = ref('')
const form = reactive<NotificationForm>({
  title: '',
  content: '',
  targetType: 'COMPANY',
  targetId: null,
  scheduleType: 'ONCE',
  startsAt: localDateTimeValue(new Date(Date.now() + 60_000)),
  endsAt: ''
})

const rules: FormRules<NotificationForm> = {
  content: [{ required: true, whitespace: true, message: '请输入通知内容', trigger: ['blur', 'change'] }],
  targetType: [{ required: true, message: '请选择通知对象', trigger: 'change' }],
  targetId: [{
    validator: (_rule, value: number | null, callback) => {
      if (form.targetType !== 'ALL' && (!Number.isSafeInteger(value) || (value ?? 0) <= 0)) {
        callback(new Error('请选择通知对象'))
      } else callback()
    },
    trigger: 'change'
  }],
  scheduleType: [{ required: true, message: '请选择发送频率', trigger: 'change' }],
  startsAt: [{ required: true, message: '请选择开始时间', trigger: 'change' }]
}

const targetLabel = (campaign: Campaign) => {
  if (campaign.targetType === 'ALL') return '全部用户'
  if (campaign.targetType === 'COMPANY') {
    return companies.value.find(company => company.id === campaign.targetId)?.name
      ?? `公司 #${campaign.targetId}`
  }
  const user = users.value.find(item => item.userId === campaign.targetId)
  return user ? `${user.username} (${user.loginId})` : `用户 #${campaign.targetId}`
}

const scheduleLabel = (type: ScheduleType) => ({
  ONCE: '一次性',
  DAILY: '每天',
  WEEKLY: '每周',
  MONTHLY: '每月'
}[type])

const errorMessage = (error: unknown, fallback: string) => {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'object' && error !== null && 'message' in error
      && typeof error.message === 'string') return error.message
  return fallback
}

async function loadTargets() {
  targetsLoading.value = true
  targetsError.value = ''
  try {
    const [companyOptions, userOptions, session] = await Promise.all([
      loadAdminCompanies(),
      request.get<UserOption[]>('/users'),
      request.get<{ username: string; roles: string[] }>('/api/v1/auth/me')
    ])
    if (!Array.isArray(userOptions) || !Array.isArray(session?.roles)) {
      throw new Error('服务器返回的通知对象数据格式无效')
    }
    companies.value = companyOptions
    users.value = userOptions
    isSuperAdmin.value = session.roles.includes('ROLE_SUPER_ADMIN')
    if (!isSuperAdmin.value && form.targetType === 'ALL') form.targetType = 'COMPANY'
  } catch (error: unknown) {
    targetsError.value = errorMessage(error, '请检查管理端 API 服务后重试')
    throw error
  } finally {
    targetsLoading.value = false
  }
}

const loadCampaigns = async () => {
  loading.value = true
  loadError.value = ''
  try {
    const result = await request.get<Campaign[]>('/api/v1/admin/notifications')
    if (!Array.isArray(result)) throw new Error('服务器返回的通知计划格式无效')
    campaigns.value = result
  } catch (error: unknown) {
    loadError.value = errorMessage(error, '通知计划加载失败')
  } finally {
    loading.value = false
  }
}

const createCampaign = async () => {
  if (saving.value || !formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  submitError.value = ''
  try {
    await request.post('/api/v1/admin/notifications', {
      title: form.title.trim() || null,
      content: form.content.trim(),
      targetType: form.targetType,
      targetId: form.targetType === 'ALL' ? null : form.targetId,
      scheduleType: form.scheduleType,
      startsAt: new Date(form.startsAt).toISOString(),
      endsAt: form.scheduleType === 'ONCE' || !form.endsAt
        ? null
        : new Date(form.endsAt).toISOString(),
      zoneId
    })
    ElMessage.success('通知计划已创建')
    form.content = ''
    form.title = ''
    await loadCampaigns()
  } catch (error: unknown) {
    submitError.value = `${errorMessage(error, '创建通知失败')}；如请求超时，请先刷新通知计划确认结果，不要直接重复提交。`
  } finally {
    saving.value = false
  }
}

const deactivate = async (campaign: Campaign) => {
  try {
    await ElMessageBox.confirm('停用后不会再发送新的通知，已送达的通知不受影响。', '停用通知计划', {
      type: 'warning',
      confirmButtonText: '确认停用',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  try {
    await request.delete(`/api/v1/admin/notifications/${campaign.id}`)
    await loadCampaigns()
    ElMessage.success('通知计划已停用')
  } catch (error: unknown) {
    ElMessage.error(errorMessage(error, '停用通知失败，请刷新确认状态'))
  }
}

function localDateTimeValue(date: Date) {
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:00`
}

onMounted(async () => {
  try {
    await loadTargets()
  } catch {
    // The error is shown inline; the operator can retry from the page.
  }
  await loadCampaigns()
})
</script>

<style scoped>
.notification-page { display: grid; gap: 20px; min-width: 0; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.card-header h2 { margin: 0; font-size: 18px; }
.subtitle { margin: 6px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.notification-form { max-width: 880px; }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 20px; }
.form-grid :deep(.el-select), .form-grid :deep(.el-date-editor) { width: 100%; }
.form-alert { margin-top: 12px; }
.actions { display: flex; justify-content: flex-end; gap: 12px; margin-top: 16px; }
@media (max-width: 720px) { .form-grid { grid-template-columns: 1fr; } }
</style>
