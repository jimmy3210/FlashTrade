<template>
  <div class="form-page">
    <el-card>
      <template #header>
        <div class="card-header">
          <h2>编辑券商账户</h2>
          <el-button @click="cancel">返回</el-button>
        </div>
      </template>
      <template v-if="isTradier && ['SANDBOX', 'LIVE'].includes(form.apiEnvironment)">
        <el-alert
          title="填写当前绑定环境对应的 Access Token。留空表示保留已保存凭证；券商和环境创建后不可更改。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-form-item label="Access Token">
          <el-input
            v-model="form.tradierAccessToken"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
      </template>
      <template v-if="isEtrade && form.apiEnvironment === 'SANDBOX'">
        <el-alert
          title="填写已通过 E*TRADE 官方授权获得的 Sandbox Access Token 和 Token Secret。留空表示保留已保存凭证。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-form-item label="Access Token">
          <el-input
            v-model="form.etradeAccessToken"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="Token Secret">
          <el-input
            v-model="form.etradeTokenSecret"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
      </template>
      <template v-if="isBinanceStocks && form.apiEnvironment === 'LIVE'">
        <el-alert
          title="填写 Binance Stocks LIVE 账户对应的 API Key 和 API Secret。留空表示保留已保存凭证。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-form-item label="API Key">
          <el-input
            v-model="form.binanceStocksApiKey"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="API Secret">
          <el-input
            v-model="form.binanceStocksSecretKey"
            type="password"
            show-password
            autocomplete="new-password"
          />
        </el-form-item>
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
          title="此账户调用真实券商 API。账户绑定的券商和环境固定不变；停用账户不会撤销既有订单。"
          type="error"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-alert
          v-else
          title="账户绑定的券商和环境创建后固定。如需使用其他券商或环境，请创建独立账户并按权限绑定。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-alert
          title="账户号、所属公司、券商和 API 环境创建后固定；当前用户绑定不在此页面修改。账户类型、状态和开发者账号可按权限维护。"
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
            <el-input :model-value="selectedBrokerName" readonly disabled />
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
            <el-input :model-value="form.apiEnvironment" readonly disabled />
          </el-form-item>
          <template v-if="requiresTastytradeCredentials">
            <el-alert
              title="Refresh Token 是 Tastytrade personal Grant 签发的授权凭证，不是登录密码。当前需先在 Tastytrade 创建 Grant 并粘贴到此处；FlashTrade 暂无自动授权页面。系统用它自动换取短期 Access Token。留空表示保留当前环境凭证；轮换凭证时，请同时填写两项。"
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
              :disabled="Boolean(devAccountLoadError)"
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
import { ElMessage } from 'element-plus'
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

const route = useRoute()
const router = useRouter()
const brokers = ref<BrokerOption[]>([])
const accountCompanyId = ref<number | null>(null)
const accountCompanyName = ref('')
const devAccounts = ref<DevAccountOption[]>([])
const devAccountsLoading = ref(false)
const devAccountLoadError = ref('')
const loading = ref(true)
const loadError = ref('')
const saving = ref(false)
let devAccountLoadSequence = 0
const form = ref({
  brokerName: '',
  accountNo: '',
  accountType: 'CASH',
  status: 'ACTIVE',
  devAccountId: null as number | null,
  apiEnvironment: 'SANDBOX',
  tastytradeClientSecret: '',
  tastytradeRefreshToken: '',
  tradierAccessToken: '',
  etradeAccessToken: '',
  etradeTokenSecret: '',
  binanceStocksApiKey: '',
  binanceStocksSecretKey: ''
})

const isLive = computed(() => form.value.apiEnvironment === 'LIVE')
const isTastytrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'TASTYTRADE')
const isTradier = computed(() => form.value.brokerName.trim().toUpperCase() === 'TRADIER')
const isEtrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'ETRADE')
const isBinanceStocks = computed(() =>
  form.value.brokerName.trim().toUpperCase() === 'BINANCE_STOCKS')
const requiresTastytradeCredentials = computed(() => isTastytrade.value
  && ['SANDBOX', 'LIVE'].includes(form.value.apiEnvironment))
const selectedBrokerName = computed(() =>
  brokers.value.find(broker => broker.brokerCode === form.value.brokerName)?.brokerName
  || form.value.brokerName)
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
      tastytradeRefreshToken: '',
      tradierAccessToken: '',
      etradeAccessToken: '',
      etradeTokenSecret: '',
      binanceStocksApiKey: '',
      binanceStocksSecretKey: ''
    }
    await loadDevAccounts()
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
  const clientSecret = form.value.tastytradeClientSecret.trim()
  const refreshToken = form.value.tastytradeRefreshToken.trim()
  const hasClientSecret = Boolean(clientSecret)
  const hasRefreshToken = Boolean(refreshToken)
  if (requiresTastytradeCredentials.value
      && hasClientSecret !== hasRefreshToken) {
    ElMessage.warning('请同时填写 Client Secret 和 personal Grant Refresh Token')
    return
  }
  const tradierAccessToken = form.value.tradierAccessToken.trim()
  const etradeAccessToken = form.value.etradeAccessToken.trim()
  const etradeTokenSecret = form.value.etradeTokenSecret.trim()
  const binanceStocksApiKey = form.value.binanceStocksApiKey.trim()
  const binanceStocksSecretKey = form.value.binanceStocksSecretKey.trim()
  if (isEtrade.value
      && (Boolean(etradeAccessToken) !== Boolean(etradeTokenSecret))) {
    ElMessage.warning('请同时填写 E*TRADE Access Token 和 Token Secret')
    return
  }
  if (isBinanceStocks.value
      && (Boolean(binanceStocksApiKey) !== Boolean(binanceStocksSecretKey))) {
    ElMessage.warning('请同时填写 Binance Stocks API Key 和 API Secret')
    return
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
        : {}),
      ...(tradierAccessToken ? { tradierAccessToken } : {}),
      ...(etradeAccessToken && etradeTokenSecret
        ? { etradeAccessToken, etradeTokenSecret }
        : {}),
      ...(binanceStocksApiKey && binanceStocksSecretKey
        ? { binanceStocksApiKey, binanceStocksSecretKey }
        : {})
    }
    await request.put(`/admin/broker-accounts/${id}`, {
      ...payload
    })
    form.value.tastytradeClientSecret = ''
    form.value.tastytradeRefreshToken = ''
    form.value.etradeAccessToken = ''
    form.value.etradeTokenSecret = ''
    form.value.binanceStocksApiKey = ''
    form.value.binanceStocksSecretKey = ''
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
