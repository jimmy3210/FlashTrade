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
          title="环境由平台管理员按券商账户设置；切换到 LIVE 前请确认账户所有者授权及 Production 凭证。"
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
                v-if="isTastytrade && tastytradeEnvironments.includes('MOCK')"
                label="MOCK（本地测试桩）"
                value="MOCK"
              />
              <el-option
                v-if="isTastytrade && tastytradeEnvironments.includes('SANDBOX')"
                label="SANDBOX（券商测试环境）"
                value="SANDBOX"
              />
              <el-option
                v-if="isTastytrade && tastytradeEnvironments.includes('LIVE')"
                label="LIVE（真实券商）"
                value="LIVE"
              />
              <el-option
                v-if="isTastytrade && brokerEnvironmentMismatch"
                :label="`${form.apiEnvironment}（当前 API 配置不可用）`"
                :value="form.apiEnvironment"
                disabled
              />
              <el-option
                v-if="!isTastytrade"
                label="MOCK（本地测试桩；其他券商外部环境待接入）"
                value="MOCK"
              />
              <el-option
                v-if="!isTastytrade && form.apiEnvironment !== 'MOCK'"
                :label="`${form.apiEnvironment}（尚未接入；请选择 MOCK）`"
                :value="form.apiEnvironment"
                disabled
              />
            </el-select>
          </el-form-item>
          <el-alert
            v-if="!isTastytrade"
            title="其他券商的账户级 Sandbox/Live 环境尚未接入；当前只能使用 MOCK。旧账户若仍显示外部环境，请先改为 MOCK 后保存。"
            type="warning"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <template v-if="requiresTastytradeCredentials">
            <el-alert
              title="Refresh Token 是 Tastytrade personal Grant 签发的授权凭证，不是登录密码。当前需先在 Tastytrade 创建 Grant 并粘贴到此处；FlashTrade 暂无自动授权页面。系统用它自动换取短期 Access Token。留空表示保留当前环境凭证；更换环境或更新凭证时，请同时填写两项。"
              type="info"
              show-icon
              :closable="false"
              class="environment-notice"
            />
            <el-form-item label="Client Secret">
              <el-input
                v-model="form.tastytradeClientSecret"
                type="password"
                show-password
                autocomplete="new-password"
              />
            </el-form-item>
            <el-form-item label="Refresh Token">
              <el-input
                v-model="form.tastytradeRefreshToken"
                type="password"
                show-password
                autocomplete="new-password"
                placeholder="粘贴 Tastytrade personal Grant 提供的 Refresh Token"
              />
            </el-form-item>
          </template>
          <el-alert
            v-if="isTastytrade && brokerEnvironmentMismatch"
            :title="`当前服务器支持的环境：${tastytradeEnvironments.join('、') || '无'}；账户当前环境：${form.apiEnvironment}。请选择可用环境后再保存。`"
            type="warning"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <el-alert
            v-else-if="!isTastytrade && brokerEnvironmentMismatch"
            title="该券商的账户级外部环境尚未接入。请选择 MOCK 后再保存。"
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
import { computed, onMounted, ref, watch } from 'vue'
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
  availableAccountEnvironments: string[]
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
const tastytradeEnvironments = ref<string[]>([])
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
  apiEnvironment: 'SANDBOX',
  tastytradeClientSecret: '',
  tastytradeRefreshToken: ''
})

const isLive = computed(() => form.value.apiEnvironment === 'LIVE')
const isTastytrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'TASTYTRADE')
const requiresTastytradeCredentials = computed(() => isTastytrade.value
  && ['SANDBOX', 'LIVE'].includes(form.value.apiEnvironment))
const brokerEnvironmentMismatch = computed(() => isTastytrade.value
  ? !tastytradeEnvironments.value.includes(form.value.apiEnvironment)
  : form.value.apiEnvironment !== 'MOCK')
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
      apiEnvironment: account.apiEnvironment || 'SANDBOX',
      tastytradeClientSecret: '',
      tastytradeRefreshToken: ''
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
  tastytradeEnvironments.value = []
  if (!isTastytrade.value) {
    brokerEnvironmentLoading.value = false
    return
  }

  brokerEnvironmentLoading.value = true
  try {
    const config = await request.get<BrokerRuntimeConfig>('/admin/brokers/configs/TASTYTRADE')
    if (!Array.isArray(config?.availableAccountEnvironments)) {
      throw new Error('服务器未返回可用的 Tastytrade 账户环境')
    }
    const availableEnvironments = ['MOCK', 'SANDBOX', 'LIVE']
      .filter(environment => config.availableAccountEnvironments.includes(environment))
    if (availableEnvironments.length === 0) {
      throw new Error('服务器未返回可用的 Tastytrade 账户环境')
    }
    if (requestId === brokerEnvironmentLoadSequence) {
      tastytradeEnvironments.value = availableEnvironments
      if (resetEnvironment) {
        form.value.apiEnvironment = availableEnvironments.includes('MOCK')
          ? 'MOCK'
          : availableEnvironments.includes('SANDBOX') ? 'SANDBOX' : ''
      }
    }
  } catch (error) {
    if (requestId === brokerEnvironmentLoadSequence) {
      tastytradeEnvironments.value = []
      brokerEnvironmentError.value =
        `读取 Tastytrade 可用环境失败：${getErrorMessage(error, '请检查券商配置后重试')}`
    }
  } finally {
    if (requestId === brokerEnvironmentLoadSequence) brokerEnvironmentLoading.value = false
  }
}

const handleBrokerChange = () => {
  form.value.devAccountId = null
  form.value.tastytradeClientSecret = ''
  form.value.tastytradeRefreshToken = ''
  if (!isTastytrade.value) form.value.apiEnvironment = 'MOCK'
  void loadDevAccounts()
  void loadTastytradeEnvironment(true)
}

watch(() => form.value.apiEnvironment, (environment, previousEnvironment) => {
  if (environment !== previousEnvironment) {
    form.value.tastytradeClientSecret = ''
    form.value.tastytradeRefreshToken = ''
  }
})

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
    || Boolean(brokerEnvironmentError.value) || brokerEnvironmentMismatch.value)) {
    ElMessage.warning(brokerEnvironmentError.value || '请选择当前服务器可用的 Tastytrade 环境')
    return
  }
  const clientSecret = form.value.tastytradeClientSecret.trim()
  const refreshToken = form.value.tastytradeRefreshToken.trim()
  const hasClientSecret = Boolean(clientSecret)
  const hasRefreshToken = Boolean(refreshToken)
  const environmentChanged = form.value.apiEnvironment !== originalApiEnvironment.value
  if (requiresTastytradeCredentials.value
      && (hasClientSecret !== hasRefreshToken
        || (environmentChanged && (!hasClientSecret || !hasRefreshToken)))) {
    ElMessage.warning('请同时填写 Client Secret 和 personal Grant Refresh Token；切换环境时不可留空')
    return
  }

  if (form.value.apiEnvironment === 'LIVE' && originalApiEnvironment.value !== 'LIVE') {
    try {
      await ElMessageBox.confirm(
        'LIVE 将使此账户访问真实券商 API。请确认账户所有者授权，并使用此 Production 账户对应的凭证。',
        '切换到真实券商账户',
        { type: 'warning', confirmButtonText: '确认切换 LIVE', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
  }

  saving.value = true
  try {
    const payload = {
      ...form.value,
      companyId: accountCompanyId.value,
      brokerName,
      apiEnvironment: form.value.apiEnvironment,
      ...(hasClientSecret && hasRefreshToken
        ? {
            tastytradeClientSecret: clientSecret,
            tastytradeRefreshToken: refreshToken
          }
        : {})
    }
    await request.put(`/admin/broker-accounts/${id}`, {
      ...payload
    })
    form.value.tastytradeClientSecret = ''
    form.value.tastytradeRefreshToken = ''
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
