<template>
  <div class="notification-page">
    <el-card v-if="isSuperAdmin" class="incident-settings-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>自动故障通知</h2>
            <p class="subtitle">
              仅控制自动故障和恢复通知；关闭后仍会记录故障事件，不影响手动通知计划。
            </p>
          </div>
        </div>
      </template>
      <el-alert
        v-if="incidentSettingsError"
        class="form-alert"
        title="自动故障通知设置不可用"
        :description="incidentSettingsError"
        type="error"
        show-icon
        :closable="false"
      />
      <el-form label-position="top" class="incident-settings-form">
        <el-form-item label="自动发送故障和恢复通知">
          <el-switch
            v-model="incidentSettings.enabled"
            active-text="开启"
            inactive-text="关闭"
            :disabled="!incidentSettingsLoaded || incidentSettingsLoading || incidentSettingsSaving"
          />
        </el-form-item>
        <el-form-item label="通知对象公司（可多选）">
          <el-select
            v-model="incidentSettings.companyIds"
            multiple
            filterable
            collapse-tags
            :max-collapse-tags="3"
            :loading="targetsLoading || incidentSettingsLoading"
            :disabled="!incidentSettingsLoaded || targetsLoading || incidentSettingsLoading || incidentSettingsSaving || !!targetsError"
            placeholder="选择接收自动故障通知的公司"
            no-data-text="暂无公司"
          >
            <el-option
              v-for="company in companies"
              :key="company.id"
              :label="company.isActive ? company.name : `${company.name}（已停用）`"
              :value="company.id"
              :disabled="!company.isActive"
            />
          </el-select>
        </el-form-item>
        <p class="incident-settings-hint">
          通知发送给所选公司中符合条件的交易用户；恢复通知沿用故障发生时记录的接收对象。
        </p>
        <div class="actions">
          <el-button
            :loading="incidentSettingsLoading"
            :disabled="incidentSettingsSaving || targetsLoading || !!targetsError"
            @click="loadIncidentNotificationSettings"
          >
            重新加载设置
          </el-button>
          <el-button
            type="primary"
            :loading="incidentSettingsSaving"
            :disabled="!incidentSettingsLoaded || incidentSettingsLoading || targetsLoading || !!targetsError"
            @click="saveIncidentNotificationSettings"
          >
            保存自动故障通知设置
          </el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="compose-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>{{ editingCampaignId === null ? '发布通知' : '修改通知计划' }}</h2>
            <p class="subtitle">
              {{ editingCampaignId === null
                ? '一次性通知或按指定时区重复发送；停用后不再产生新通知。'
                : '修改仅影响后续发送；已送达用户收件箱的通知不会改变。' }}
            </p>
          </div>
        </div>
      </template>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        class="notification-form"
        @submit.prevent="saveCampaign"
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
            <el-input :model-value="form.zoneId" disabled />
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
          <el-button v-if="editingCampaignId !== null" :disabled="saving" @click="cancelEditing">
            取消修改
          </el-button>
          <el-button
            type="primary"
            :loading="saving"
            :disabled="targetsLoading || !!targetsError"
            @click="saveCampaign"
          >
            {{ editingCampaignId === null ? '创建通知' : '保存修改' }}
          </el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="campaign-card">
      <template #header>
        <div class="card-header">
          <div>
            <h2>通知计划</h2>
            <p class="subtitle">
              一次性计划向符合条件的用户创建通知后显示“已通知”；手动停用仍显示“已停用”。
            </p>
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
        <el-table-column label="状态" width="110">
          <template #default="{ row }: { row: Campaign }">
            <el-tooltip
              v-if="hasBeenNotified(row)"
              :content="notificationStatusHint(row)"
              placement="top"
            >
              <el-tag type="success">已通知</el-tag>
            </el-tooltip>
            <el-tooltip
              v-else-if="hasNoRecipients(row)"
              content="发送时间已到，但没有符合条件的用户收到通知记录。"
              placement="top"
            >
              <el-tag type="warning">无接收对象</el-tag>
            </el-tooltip>
            <el-tooltip
              v-else-if="!row.active"
              content="计划当前不会继续调度，可能是管理员停用或发送周期结束。"
              placement="top"
            >
              <el-tag type="info">已停用</el-tag>
            </el-tooltip>
            <el-tag v-else type="success">启用</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }: { row: Campaign }">
            <el-button v-if="row.active" link type="primary" :disabled="saving" @click="editCampaign(row)">修改</el-button>
            <el-button v-if="row.active" link type="danger" :disabled="saving" @click="deactivate(row)">停用</el-button>
            <el-button link type="danger" :disabled="saving" @click="deleteCampaign(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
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
  lastDispatchedAt: string | null
  lastRecipientCount: number | null
}

interface NotificationForm {
  title: string
  content: string
  targetType: TargetType
  targetId: number | null
  scheduleType: ScheduleType
  startsAt: string
  endsAt: string
  zoneId: string
}

interface BrokerIncidentNotificationSettings {
  enabled: boolean
  companyIds: number[]
}

const formRef = ref<FormInstance>()
const defaultZoneId = Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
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
const editingCampaignId = ref<number | null>(null)
const incidentSettings = reactive<BrokerIncidentNotificationSettings>({
  enabled: false,
  companyIds: []
})
const incidentSettingsLoading = ref(false)
const incidentSettingsSaving = ref(false)
const incidentSettingsLoaded = ref(false)
const incidentSettingsError = ref('')

function initialFormValues(): NotificationForm {
  return {
    title: '',
    content: '',
    targetType: 'COMPANY',
    targetId: null,
    scheduleType: 'ONCE',
    startsAt: localDateTimeValue(new Date(Date.now() + 60_000)),
    endsAt: '',
    zoneId: defaultZoneId
  }
}

const form = reactive<NotificationForm>(initialFormValues())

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

const hasBeenNotified = (campaign: Campaign) =>
  campaign.scheduleType === 'ONCE'
  && !campaign.active
  && campaign.lastDispatchedAt !== null
  && (campaign.lastRecipientCount ?? 0) > 0

const hasNoRecipients = (campaign: Campaign) =>
  campaign.scheduleType === 'ONCE'
  && !campaign.active
  && campaign.lastDispatchedAt !== null
  && campaign.lastRecipientCount === 0

const notificationStatusHint = (campaign: Campaign) =>
  `已为 ${campaign.lastRecipientCount} 位用户创建通知记录。是否已阅读，请查看用户端收件箱。`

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
    if (isSuperAdmin.value) await loadIncidentNotificationSettings()
  } catch (error: unknown) {
    targetsError.value = errorMessage(error, '请检查管理端 API 服务后重试')
    throw error
  } finally {
    targetsLoading.value = false
  }
}

const loadIncidentNotificationSettings = async () => {
  incidentSettingsLoading.value = true
  incidentSettingsLoaded.value = false
  incidentSettingsError.value = ''
  try {
    const result = await request.get<BrokerIncidentNotificationSettings>(
      '/api/v1/admin/notifications/broker-incident-settings'
    )
    if (typeof result?.enabled !== 'boolean'
        || !Array.isArray(result.companyIds)
        || result.companyIds.some(id => !Number.isSafeInteger(id) || id <= 0)) {
      throw new Error('服务器返回的自动故障通知设置格式无效')
    }
    incidentSettings.enabled = result.enabled
    incidentSettings.companyIds = [...result.companyIds]
    incidentSettingsLoaded.value = true
  } catch (error: unknown) {
    incidentSettingsError.value = errorMessage(error, '请检查管理端 API 服务后重试')
  } finally {
    incidentSettingsLoading.value = false
  }
}

const saveIncidentNotificationSettings = async () => {
  if (!incidentSettingsLoaded.value
      || incidentSettingsSaving.value
      || incidentSettingsLoading.value) return
  if (incidentSettings.enabled && incidentSettings.companyIds.length === 0) {
    incidentSettingsError.value = '开启自动故障通知时，至少选择一家公司'
    return
  }
  if (incidentSettings.enabled && incidentSettings.companyIds.some(id =>
    !companies.value.find(company => company.id === id)?.isActive
  )) {
    incidentSettingsError.value = '请移除已停用的公司后再开启自动故障通知'
    return
  }

  incidentSettingsSaving.value = true
  incidentSettingsError.value = ''
  try {
    const result = await request.put<BrokerIncidentNotificationSettings>(
      '/api/v1/admin/notifications/broker-incident-settings',
      {
        enabled: incidentSettings.enabled,
        companyIds: incidentSettings.companyIds
      }
    )
    if (typeof result?.enabled !== 'boolean'
        || !Array.isArray(result.companyIds)
        || result.companyIds.some(id => !Number.isSafeInteger(id) || id <= 0)) {
      throw new Error('服务器返回的自动故障通知设置格式无效')
    }
    incidentSettings.enabled = result.enabled
    incidentSettings.companyIds = [...result.companyIds]
    incidentSettingsLoaded.value = true
    ElMessage.success('自动故障通知设置已保存')
  } catch (error: unknown) {
    incidentSettingsError.value = errorMessage(error, '保存自动故障通知设置失败')
  } finally {
    incidentSettingsSaving.value = false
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

const saveCampaign = async () => {
  if (saving.value || !formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  let startsAt: string
  let endsAt: string | null
  try {
    startsAt = zonedDateTimeToIso(form.startsAt, form.zoneId)
    endsAt = form.scheduleType === 'ONCE' || !form.endsAt
      ? null
      : zonedDateTimeToIso(form.endsAt, form.zoneId)
  } catch (error: unknown) {
    submitError.value = errorMessage(error, '所选时区的时间无效，请重新选择')
    return
  }
  saving.value = true
  submitError.value = ''
  try {
    const payload = {
      title: form.title.trim() || null,
      content: form.content.trim(),
      targetType: form.targetType,
      targetId: form.targetType === 'ALL' ? null : form.targetId,
      scheduleType: form.scheduleType,
      startsAt,
      endsAt,
      zoneId: form.zoneId
    }
    if (editingCampaignId.value === null) {
      await request.post('/api/v1/admin/notifications', payload)
      ElMessage.success('通知计划已创建')
      formRef.value.resetFields(['title', 'content'])
    } else {
      await request.put(`/api/v1/admin/notifications/${editingCampaignId.value}`, payload)
      ElMessage.success('通知计划已更新')
      await resetForm()
    }
    await loadCampaigns()
  } catch (error: unknown) {
    const fallback = editingCampaignId.value === null ? '创建通知失败' : '更新通知计划失败'
    submitError.value = `${errorMessage(error, fallback)}；如请求超时，请先刷新通知计划确认结果，不要直接重复提交。`
  } finally {
    saving.value = false
  }
}

async function editCampaign(campaign: Campaign) {
  if (!campaign.active || saving.value) return
  formRef.value?.resetFields()
  await nextTick()
  editingCampaignId.value = campaign.id
  submitError.value = ''
  form.title = campaign.title
  form.content = campaign.content
  form.targetType = campaign.targetType
  form.targetId = campaign.targetId
  form.scheduleType = campaign.scheduleType
  form.startsAt = dateTimeValueInZone(campaign.startsAt, campaign.zoneId)
  form.endsAt = campaign.endsAt
    ? dateTimeValueInZone(campaign.endsAt, campaign.zoneId)
    : ''
  form.zoneId = campaign.zoneId
}

async function resetForm() {
  editingCampaignId.value = null
  formRef.value?.resetFields()
  await nextTick()
  Object.assign(form, initialFormValues())
  submitError.value = ''
}

async function cancelEditing() {
  await resetForm()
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
    await request.patch(`/api/v1/admin/notifications/${campaign.id}/deactivate`)
    if (editingCampaignId.value === campaign.id) await resetForm()
    await loadCampaigns()
    ElMessage.success('通知计划已停用')
  } catch (error: unknown) {
    ElMessage.error(errorMessage(error, '停用通知失败，请刷新确认状态'))
  }
}

const deleteCampaign = async (campaign: Campaign) => {
  try {
    await ElMessageBox.confirm(
      '删除后，该计划将从列表中移除并停止后续发送；已送达用户收件箱的通知会保留。',
      '删除通知计划',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'el-button--danger'
      }
    )
  } catch {
    return
  }
  try {
    await request.delete(`/api/v1/admin/notifications/${campaign.id}`)
    if (editingCampaignId.value === campaign.id) await resetForm()
    await loadCampaigns()
    ElMessage.success('通知计划已删除')
  } catch (error: unknown) {
    ElMessage.error(errorMessage(error, '删除通知计划失败，请刷新确认状态'))
  }
}

function localDateTimeValue(date: Date) {
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:00`
}

function dateTimeFieldsInZone(date: Date, zoneId: string) {
  const parts: Record<string, string> = {}
  const formatter = new Intl.DateTimeFormat('en-CA', {
    timeZone: zoneId,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23'
  })
  for (const part of formatter.formatToParts(date)) parts[part.type] = part.value
  return {
    year: Number(parts.year),
    month: Number(parts.month),
    day: Number(parts.day),
    hour: Number(parts.hour),
    minute: Number(parts.minute),
    second: Number(parts.second)
  }
}

function dateTimeValueInZone(value: string, zoneId: string) {
  const fields = dateTimeFieldsInZone(new Date(value), zoneId)
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${fields.year}-${pad(fields.month)}-${pad(fields.day)}`
    + `T${pad(fields.hour)}:${pad(fields.minute)}:${pad(fields.second)}`
}

function zonedDateTimeToIso(value: string, zoneId: string) {
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})$/.exec(value)
  if (!match) throw new Error('请选择有效的开始或结束时间')
  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  const hour = Number(match[4])
  const minute = Number(match[5])
  const second = Number(match[6])
  if (![year, month, day, hour, minute, second].every(Number.isFinite)
      || month < 1 || month > 12 || day < 1 || day > 31
      || hour > 23 || minute > 59 || second > 59) {
    throw new Error('请选择有效的开始或结束时间')
  }
  const desiredUtc = Date.UTC(year, month - 1, day, hour, minute, second)
  const normalizedDate = new Date(desiredUtc)
  if (normalizedDate.getUTCFullYear() !== year
      || normalizedDate.getUTCMonth() !== month - 1
      || normalizedDate.getUTCDate() !== day) {
    throw new Error('请选择有效的开始或结束时间')
  }
  let candidateUtc = desiredUtc
  for (let attempt = 0; attempt < 4; attempt++) {
    const actual = dateTimeFieldsInZone(new Date(candidateUtc), zoneId)
    const actualAsUtc = Date.UTC(
      actual.year,
      actual.month - 1,
      actual.day,
      actual.hour,
      actual.minute,
      actual.second
    )
    const adjustment = desiredUtc - actualAsUtc
    if (adjustment === 0) return new Date(candidateUtc).toISOString()
    candidateUtc += adjustment
  }
  throw new Error('所选时区在该时间不存在此本地时间，请选择其他时间')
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
.incident-settings-form { max-width: 880px; }
.incident-settings-form :deep(.el-select) { width: 100%; }
.incident-settings-hint { margin: 0; color: var(--el-text-color-secondary); font-size: 13px; }
.notification-form { max-width: 880px; }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 20px; }
.form-grid :deep(.el-select), .form-grid :deep(.el-date-editor) { width: 100%; }
.form-alert { margin-top: 12px; }
.actions { display: flex; justify-content: flex-end; gap: 12px; margin-top: 16px; }
@media (max-width: 720px) { .form-grid { grid-template-columns: 1fr; } }
</style>
