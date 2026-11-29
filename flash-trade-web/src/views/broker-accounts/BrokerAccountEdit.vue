<template>
  <div class="form-page">
    <el-card>
      <template #header>
        <div class="card-header">
          <h2>编辑券商账户</h2>
          <el-button @click="cancel">返回</el-button>
        </div>
      </template>

      <el-skeleton v-if="loading" :rows="7" animated />
      <el-alert
        v-else-if="loadError"
        :title="loadError"
        type="error"
        show-icon
        :closable="false"
      >
        <el-button type="primary" plain @click="loadData">重试</el-button>
      </el-alert>
      <template v-else>
        <el-alert
          v-if="form.apiEnvironment === 'LIVE'"
          title="此账户调用真实券商 API。更改环境只影响未来请求，不会迁移券商账户或撤销既有订单。"
          type="error"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-alert
          v-else
          title="环境由平台管理员控制；切换到 LIVE 前需确认账户所有者授权及生产准入。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-alert
          title="账户号始终只读且已脱敏。所属公司创建后固定，当前绑定不在此页面修改。非 LIVE 时可编辑券商、账户类型、账户状态和开发者账号；LIVE 时这些字段锁定。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />

        <el-form :model="form" label-width="150px">
          <el-form-item label="所属公司">
            <el-input :model-value="accountCompanyName" readonly disabled />
            <span class="field-hint">账户公司归属创建后不可更改；当前绑定请在“用户账户绑定”页面操作</span>
          </el-form-item>
          <el-form-item label="券商">
            <el-select
              v-model="form.brokerName"
              placeholder="请选择券商"
              filterable
              :disabled="isLive"
              @change="handleBrokerChange"
            >
              <el-option
                v-for="broker in brokers"
                :key="broker.id"
                :label="broker.brokerName"
                :value="broker.brokerCode"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="账户号（只读）">
            <el-input :model-value="maskedAccountNo" readonly />
          </el-form-item>
          <el-form-item label="账户类型">
            <el-select v-model="form.accountType" :disabled="isLive">
              <el-option label="现金账户" value="CASH" />
              <el-option label="保证金账户" value="MARGIN" />
            </el-select>
          </el-form-item>
          <el-form-item label="账户状态">
            <el-select v-model="form.status" :disabled="isLive">
              <el-option label="启用" value="ACTIVE" />
              <el-option label="停用" value="SUSPENDED" />
              <el-option label="关闭" value="CLOSED" />
            </el-select>
          </el-form-item>
          <el-form-item label="开发者账号">
            <el-select
              v-model="form.devAccountId"
              clearable
              filterable
              placeholder="不绑定开发者账号"
              :loading="devAccountsLoading"
              :disabled="isLive"
            >
              <el-option
                v-for="account in devAccounts"
                :key="account.id"
                :label="`#${account.id} · ${account.brokerName}${account.active ? '' : '（已停用）'}`"
                :value="account.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="API 环境">
            <el-select
              v-model="form.apiEnvironment"
              :loading="brokerEnvironmentLoading"
              :disabled="brokerEnvironmentLoading || Boolean(brokerEnvironmentError)"
            >
              <el-option
                v-if="isTastytrade && tastytradeEnvironment === 'MOCK'"
                label="MOCK（本地测试桩）"
                value="MOCK"
              />
              <el-option
                v-if="!isTastytrade || tastytradeEnvironment === 'SANDBOX'"
                label="SANDBOX（券商测试环境）"
                value="SANDBOX"
              />
              <el-option
                v-if="!isTastytrade || tastytradeEnvironment === 'LIVE'"
                label="LIVE（真实券商）"
                value="LIVE"
              />
            </el-select>
          </el-form-item>
          <el-alert
            v-if="brokerEnvironmentMismatch"
            :title="`当前部署允许 ${tastytradeEnvironment} 环境，账户记录为 ${form.apiEnvironment}。请选择当前允许的环境后再保存。`"
            type="warning"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <el-alert
            v-if="brokerEnvironmentError"
            :title="brokerEnvironmentError"
            type="error"
            show-icon
            :closable="false"
            class="environment-notice"
          >
            <el-button
              type="primary"
              plain
              :loading="brokerEnvironmentLoading"
              @click="loadTastytradeEnvironment(false)"
            >
              重试
            </el-button>
          </el-alert>
          <el-alert
            v-if="devAccountLoadError"
            :title="devAccountLoadError"
            type="error"
            show-icon
            :closable="false"
            class="environment-notice"
          >
            <el-button type="primary" plain :loading="devAccountsLoading" @click="loadDevAccounts">重试</el-button>
          </el-alert>
          <el-form-item>
            <el-button @click="cancel">返回</el-button>
            <el-button
              type="primary"
              :loading="saving"
              :disabled="Boolean(devAccountLoadError) || Boolean(brokerEnvironmentError)
                || brokerEnvironmentLoading || brokerEnvironmentMismatch"
              @click="save"
            >
              保存
            </el-button>
          </el-form-item>
        </el-form>
      </template>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getErrorMessage } from '@/utils/errorMessage'
import request from '@/utils/request'

interface BrokerOption {
  id: number
  brokerCode: string
  brokerName: string
}

interface DevAccountOption {
  id: number
  brokerName: string
  active: boolean
}

interface AccountResponse {
  companyId: number
  companyName: string
  brokerCode: string
  brokerName: string
  accountNo: string
  accountType: string
  status: string
  devAccountId: number | null
  apiEnvironment: string
}

interface BrokerRuntimeConfig {
  mode: string
}

const route = useRoute()
const router = useRouter()
const brokers = ref<BrokerOption[]>([])
const accountCompanyId = ref<number | null>(null)
const accountCompanyName = ref('')
const devAccounts = ref<DevAccountOption[]>([])
const devAccountsLoading = ref(false)
const devAccountLoadError = ref('')
const brokerEnvironmentError = ref('')
const brokerEnvironmentLoading = ref(false)
const tastytradeEnvironment = ref<string | null>(null)
const loading = ref(true)
const loadError = ref('')
const saving = ref(false)
let devAccountLoadSequence = 0
let brokerEnvironmentLoadSequence = 0
const originalApiEnvironment = ref('SANDBOX')
const form = ref({
  brokerName: '',
  accountNo: '',
  accountType: 'CASH',
  status: 'ACTIVE',
  devAccountId: null as number | null,
  apiEnvironment: 'SANDBOX'
})

const isLive = computed(() => form.value.apiEnvironment === 'LIVE')
const isTastytrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'TASTYTRADE')
const brokerEnvironmentMismatch = computed(() => isTastytrade.value
  && tastytradeEnvironment.value !== null
  && form.value.apiEnvironment !== tastytradeEnvironment.value)
const maskedAccountNo = computed(() => {
  const accountNo = form.value.accountNo
  return accountNo.length <= 4 ? '••••' : `${'•'.repeat(Math.min(accountNo.length - 4, 8))}${accountNo.slice(-4)}`
})

const loadData = async () => {
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    loadError.value = '账户 ID 无效'
    loading.value = false
    return
  }

  loading.value = true
  loadError.value = ''
  devAccountLoadError.value = ''
  try {
    const [brokerResult, account] = await Promise.all([
      request.get<BrokerOption[]>('/admin/broker-dev-accounts/brokers'),
      request.get<AccountResponse>(`/admin/broker-accounts/${id}`)
    ])
    if (!Array.isArray(brokerResult)) throw new Error('券商列表格式无效')
    if (!Number.isSafeInteger(account.companyId) || account.companyId <= 0
        || typeof account.companyName !== 'string' || !account.companyName) {
      throw new Error('账户所属公司信息无效')
    }
    brokers.value = brokerResult
    accountCompanyId.value = account.companyId
    accountCompanyName.value = account.companyName
    form.value = {
      brokerName: account.brokerCode || account.brokerName,
      accountNo: account.accountNo,
      accountType: account.accountType || 'CASH',
      status: account.status || 'ACTIVE',
      devAccountId: account.devAccountId,
      apiEnvironment: account.apiEnvironment || 'SANDBOX'
    }
    originalApiEnvironment.value = form.value.apiEnvironment
    await Promise.all([loadDevAccounts(), loadTastytradeEnvironment(false)])
  } catch (error) {
    loadError.value = `加载账户信息失败：${getErrorMessage(error, '请检查 API 服务后重试')}`
  } finally {
    loading.value = false
  }
}

const loadDevAccounts = async () => {
  const requestId = ++devAccountLoadSequence
  const broker = brokers.value.find(item => item.brokerCode === form.value.brokerName)
  devAccounts.value = []
  devAccountLoadError.value = ''
  if (!broker) {
    devAccountsLoading.value = false
    return
  }

  devAccountsLoading.value = true
  try {
    const result = await request.get<DevAccountOption[]>(
      `/admin/broker-dev-accounts?brokerId=${broker.id}&includeInactive=true`
    )
    if (!Array.isArray(result)) throw new Error('开发者账号列表格式无效')
    if (requestId === devAccountLoadSequence) devAccounts.value = result
  } catch (error) {
    if (requestId === devAccountLoadSequence) {
      devAccountLoadError.value = `加载开发者账号失败：${getErrorMessage(error, '请检查 API 服务后重试')}`
    }
  } finally {
    if (requestId === devAccountLoadSequence) devAccountsLoading.value = false
  }
}

const loadTastytradeEnvironment = async (resetEnvironment: boolean) => {
  const requestId = ++brokerEnvironmentLoadSequence
  brokerEnvironmentError.value = ''
  tastytradeEnvironment.value = null
  if (!isTastytrade.value) {
    brokerEnvironmentLoading.value = false
    return
  }

  brokerEnvironmentLoading.value = true
  try {
    const config = await request.get<BrokerRuntimeConfig>('/admin/brokers/configs/TASTYTRADE')
    const mode = typeof config?.mode === 'string' ? config.mode.toUpperCase() : ''
    const environment = mode === 'PRODUCTION' ? 'LIVE'
      : mode === 'SANDBOX' ? 'SANDBOX'
        : mode === 'MOCK' ? 'MOCK'
          : null
    if (!environment) throw new Error('服务器未返回有效的 Tastytrade 运行模式')
    if (requestId === brokerEnvironmentLoadSequence) {
      tastytradeEnvironment.value = environment
      if (resetEnvironment) form.value.apiEnvironment = environment
    }
  } catch (error) {
    if (requestId === brokerEnvironmentLoadSequence) {
      brokerEnvironmentError.value =
        `读取 Tastytrade 可用环境失败：${getErrorMessage(error, '请检查券商配置后重试')}`
    }
  } finally {
    if (requestId === brokerEnvironmentLoadSequence) brokerEnvironmentLoading.value = false
  }
}

const handleBrokerChange = () => {
  form.value.devAccountId = null
  void loadDevAccounts()
  void loadTastytradeEnvironment(true)
}

const save = async () => {
  if (saving.value) return
  const id = Number(route.params.id)
  const brokerName = form.value.brokerName.trim()
  const validDevAccount = form.value.devAccountId === null
    || devAccounts.value.some(account => account.id === form.value.devAccountId)
  if (!Number.isInteger(id) || id <= 0 || accountCompanyId.value === null
      || !brokers.value.some(broker => broker.brokerCode === brokerName)
      || !validDevAccount) {
    ElMessage.warning('请检查账户和用户信息')
    return
  }
  if (isTastytrade.value && (brokerEnvironmentLoading.value
    || Boolean(brokerEnvironmentError.value) || !tastytradeEnvironment.value)) {
    ElMessage.warning(brokerEnvironmentError.value || '尚未确认 Tastytrade 当前允许的环境')
    return
  }
  if (brokerEnvironmentMismatch.value) {
    ElMessage.warning('请选择服务端当前允许的 Tastytrade 环境')
    return
  }

  if (form.value.apiEnvironment === 'LIVE' && originalApiEnvironment.value !== 'LIVE') {
    try {
      await ElMessageBox.confirm(
        'LIVE 将使此绑定账户访问真实券商 API。请确认账户所有者授权、Production Secret 和生产准入均已完成。',
        '切换到真实券商账户',
        { type: 'warning', confirmButtonText: '确认切换 LIVE', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
  }

  saving.value = true
  try {
    await request.put(`/admin/broker-accounts/${id}`, {
      ...form.value,
      companyId: accountCompanyId.value,
      brokerName,
      apiEnvironment: form.value.apiEnvironment
    })
    ElMessage.success('券商账户已更新')
    await router.push({ name: 'BrokerAccountList' })
  } catch (error) {
    ElMessage.warning(
      `更新请求结果未确认，请返回列表刷新核对：${getErrorMessage(error, '请检查账户和券商环境配置')}`
    )
  } finally {
    saving.value = false
  }
}

const cancel = () => router.push({ name: 'BrokerAccountList' })

onMounted(loadData)
</script>

<style scoped>
.form-page {
  max-width: 760px;
  margin: 0 auto;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.card-header h2 {
  margin: 0;
  font-size: 18px;
}

.field-hint {
  margin-left: 12px;
  color: #64748b;
  font-size: 13px;
}

.environment-notice {
  margin-bottom: 18px;
}
</style>
