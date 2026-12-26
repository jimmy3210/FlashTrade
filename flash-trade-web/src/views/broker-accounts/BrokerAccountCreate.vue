<template>
  <div class="form-page">
    <el-card>
      <template #header>
        <div class="card-header">
          <h2>新建券商账户</h2>
          <el-button @click="cancel">返回</el-button>
        </div>
      </template>

      <el-alert
        title="环境属于单个券商账户。LIVE 会访问真实券商账户，请确认账户所有者授权并使用对应的 Production 凭证。"
        type="warning"
        show-icon
        :closable="false"
        class="environment-notice"
      />

      <el-alert
        v-if="loadError"
        :title="loadError"
        type="error"
        show-icon
        :closable="false"
        class="environment-notice"
      >
        <el-button type="primary" plain :loading="optionsLoading" @click="loadOptions">重试</el-button>
      </el-alert>

      <el-alert
        v-if="!optionsLoading && !loadError && companies.length === 0"
        title="当前没有可用公司"
        description="请先创建并启用公司。新建账户不会绑定用户；当前绑定请在“用户账户绑定”页面操作。"
        type="info"
        show-icon
        :closable="false"
        class="environment-notice"
      />

      <el-form
        v-else
        :model="form"
        label-width="150px"
        @submit.prevent="save"
      >
        <el-form-item label="所属公司" required>
          <el-select
            v-model="form.companyId"
            placeholder="请选择公司"
            filterable
            :loading="optionsLoading"
          >
            <el-option
              v-for="company in companies"
              :key="company.id"
              :label="company.name"
              :value="company.id"
            />
          </el-select>
          <span class="field-hint">账户按公司隔离；此处不创建用户绑定</span>
        </el-form-item>
        <el-form-item label="券商" required>
          <el-select
            v-model="form.brokerName"
            placeholder="请选择券商"
            filterable
            :loading="optionsLoading"
          >
            <el-option
              v-for="broker in brokers"
              :key="broker.id"
              :label="broker.brokerName"
              :value="broker.brokerCode"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="账户号" required>
          <el-input v-model="form.accountNo" maxlength="128" autocomplete="off" />
        </el-form-item>
        <el-form-item label="账户类型">
          <el-select v-model="form.accountType">
            <el-option label="现金账户" value="CASH" />
            <el-option label="保证金账户" value="MARGIN" />
          </el-select>
        </el-form-item>
        <el-form-item label="账户状态">
          <el-select v-model="form.status">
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
            :disabled="!form.brokerName || devAccountsLoading"
          >
            <el-option
              v-for="account in devAccounts"
              :key="account.id"
              :label="`#${account.id} · ${account.brokerName}`"
              :value="account.id"
            />
          </el-select>
          <span class="field-hint">可选；仅显示所选券商的启用账号</span>
        </el-form-item>
        <el-form-item label="API 环境" required>
          <el-select
            v-model="form.apiEnvironment"
            :loading="brokerEnvironmentLoading"
            :disabled="brokerEnvironmentLoading || Boolean(brokerEnvironmentError)"
          >
            <el-option
              v-if="externalEnvironments.includes('MOCK')"
              label="MOCK（本地测试桩）"
              value="MOCK"
            />
            <el-option
              v-if="externalEnvironments.includes('SANDBOX')"
              label="SANDBOX（券商测试环境）"
              value="SANDBOX"
            />
            <el-option
              v-if="externalEnvironments.includes('LIVE')"
              label="LIVE（真实券商）"
              value="LIVE"
            />
            <el-option
              v-if="externalEnvironments.length === 0"
              label="MOCK（本地测试桩；其他券商外部环境待接入）"
              value="MOCK"
            />
          </el-select>
          <span class="field-hint">Sandbox 与 LIVE 使用不同凭证；LIVE 会访问真实账户。</span>
        </el-form-item>
        <el-alert
          v-if="externalEnvironments.length === 0 && form.brokerName"
          title="该券商的账户级 Sandbox/Live 环境尚未接入；当前只能使用 MOCK。"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <template v-if="requiresTastytradeCredentials">
          <el-alert
            title="请粘贴 Tastytrade personal Grant 创建结果中标注的 REFRESH TOKEN。GRANTS 列表里的 G... 是 Grant ID，不是 Refresh Token。请使用 Copy 复制完整 Token；保存时系统会自动验证并加密保存凭证。"
            type="info"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <el-form-item label="Client Secret" required>
            <el-input
              v-model="form.tastytradeClientSecret"
              type="password"
              show-password
              autocomplete="new-password"
            />
            <span class="field-hint">填写 Tastytrade OAuth 应用的 Client Secret，不是 Client ID。</span>
          </el-form-item>
          <el-form-item label="Refresh Token" required>
            <el-input
              v-model="form.tastytradeRefreshToken"
              type="password"
              show-password
              autocomplete="new-password"
              placeholder="粘贴 Grant 创建结果中的 REFRESH TOKEN，不是 Grant ID"
            />
            <span class="field-hint">请使用 Grant 创建结果卡片中 REFRESH TOKEN 旁的 Copy；GRANTS 列表里的 G... 仅是 Grant ID。</span>
          </el-form-item>
        </template>
        <template v-if="isTradier && ['SANDBOX', 'LIVE'].includes(form.apiEnvironment)">
          <el-alert
            title="填写当前 Tradier 环境对应的 Access Token。令牌会由后端按券商账户和环境加密保存，不会回显。"
            type="info"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <el-form-item label="Access Token" required>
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
            title="填写已通过 E*TRADE 官方授权获得的 Sandbox Access Token 和 Token Secret。凭证会由后端按账户和环境加密保存。"
            type="info"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <el-form-item label="Access Token" required>
            <el-input
              v-model="form.etradeAccessToken"
              type="password"
              show-password
              autocomplete="new-password"
            />
          </el-form-item>
          <el-form-item label="Token Secret" required>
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
            title="填写 Binance Stocks LIVE 账户对应的 API Key 和 API Secret。凭证会由后端按账户和环境加密保存。"
            type="info"
            show-icon
            :closable="false"
            class="environment-notice"
          />
          <el-form-item label="API Key" required>
            <el-input
              v-model="form.binanceStocksApiKey"
              type="password"
              show-password
              autocomplete="new-password"
            />
          </el-form-item>
          <el-form-item label="API Secret" required>
            <el-input
              v-model="form.binanceStocksSecretKey"
              type="password"
              show-password
              autocomplete="new-password"
            />
          </el-form-item>
        </template>
        <el-form-item>
          <el-button @click="cancel">取消</el-button>
          <el-button
            type="primary"
            :loading="saving"
            :disabled="optionsLoading || devAccountsLoading || brokerEnvironmentLoading
              || Boolean(devAccountLoadError) || Boolean(brokerEnvironmentError)
              || !companies.length || !brokers.length"
            @click="save"
          >
            保存
          </el-button>
        </el-form-item>
      </el-form>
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
          @click="loadTastytradeEnvironment(true)"
        >
          重试
        </el-button>
      </el-alert>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getErrorMessage } from '@/utils/errorMessage'
import { loadAdminCompanies, type AdminCompanyOption } from '@/utils/adminCompanies'
import request from '@/utils/request'

interface BrokerOption {
  id: number
  brokerCode: string
  brokerName: string
}

interface DevAccountOption {
  id: number
  brokerName: string
}

interface BrokerRuntimeConfig {
  mode: string
  availableAccountEnvironments: string[]
}

const router = useRouter()
const companies = ref<AdminCompanyOption[]>([])
const brokers = ref<BrokerOption[]>([])
const devAccounts = ref<DevAccountOption[]>([])
const optionsLoading = ref(false)
const devAccountsLoading = ref(false)
const loadError = ref('')
const devAccountLoadError = ref('')
const brokerEnvironmentError = ref('')
const brokerEnvironmentLoading = ref(false)
const tastytradeEnvironments = ref<string[]>([])
const externalEnvironments = ref<string[]>([])
const saving = ref(false)
let devAccountLoadSequence = 0
let brokerEnvironmentLoadSequence = 0
const form = ref({
  companyId: null as number | null,
  brokerName: '',
  accountNo: '',
  accountType: 'CASH',
  status: 'ACTIVE',
  devAccountId: null as number | null,
  apiEnvironment: '',
  tastytradeClientSecret: '',
  tastytradeRefreshToken: '',
  tradierAccessToken: '',
  etradeAccessToken: '',
  etradeTokenSecret: '',
  binanceStocksApiKey: '',
  binanceStocksSecretKey: ''
})
const isTastytrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'TASTYTRADE')
const isTradier = computed(() => form.value.brokerName.trim().toUpperCase() === 'TRADIER')
const isEtrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'ETRADE')
const isBinanceStocks = computed(() =>
  form.value.brokerName.trim().toUpperCase() === 'BINANCE_STOCKS')
const requiresTastytradeCredentials = computed(() => isTastytrade.value
  && ['SANDBOX', 'LIVE'].includes(form.value.apiEnvironment))

const isDefinitiveApiError = (error: unknown): error is { code: string; message: string } =>
  typeof error === 'object'
  && error !== null
  && 'code' in error
  && typeof error.code === 'string'
  && error.code !== 'INTERNAL_ERROR'
  && 'message' in error
  && typeof error.message === 'string'
  && !('isAxiosError' in error)

const loadOptions = async () => {
  optionsLoading.value = true
  loadError.value = ''
  try {
    const [companyResult, brokerResult] = await Promise.all([
      loadAdminCompanies(),
      request.get<BrokerOption[]>('/admin/broker-dev-accounts/brokers')
    ])
    if (!Array.isArray(companyResult)) throw new Error('公司列表格式无效')
    if (!Array.isArray(brokerResult) || brokerResult.length === 0) {
      throw new Error('服务器未返回可选择的券商')
    }
    companies.value = companyResult.filter(company => company.isActive)
    brokers.value = brokerResult
  } catch (error) {
    companies.value = []
    brokers.value = []
    loadError.value = `加载公司或券商列表失败：${getErrorMessage(error, '请检查 API 服务后重试')}`
  } finally {
    optionsLoading.value = false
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
      `/admin/broker-dev-accounts?brokerId=${broker.id}`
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
  externalEnvironments.value = []
  if (!isTastytrade.value && !isTradier.value && !isEtrade.value && !isBinanceStocks.value) {
    externalEnvironments.value = ['MOCK']
    if (resetEnvironment) form.value.apiEnvironment = 'MOCK'
    brokerEnvironmentLoading.value = false
    return
  }

  brokerEnvironmentLoading.value = true
  try {
    const brokerCode = isTradier.value
      ? 'TRADIER'
      : isEtrade.value
        ? 'ETRADE'
        : isBinanceStocks.value ? 'BINANCE_STOCKS' : 'TASTYTRADE'
    const config = await request.get<BrokerRuntimeConfig>(`/admin/brokers/configs/${brokerCode}`)
    if (!Array.isArray(config?.availableAccountEnvironments)) {
      throw new Error('服务器未返回可用的券商账户环境')
    }
    const availableEnvironments = ['MOCK', 'SANDBOX', 'LIVE']
      .filter(environment => config.availableAccountEnvironments.includes(environment))
    if (availableEnvironments.length === 0) {
      throw new Error('服务器未返回有效的券商账户环境')
    }
    if (requestId === brokerEnvironmentLoadSequence) {
      tastytradeEnvironments.value = availableEnvironments
      externalEnvironments.value = availableEnvironments
      if (resetEnvironment) {
        form.value.apiEnvironment = availableEnvironments.includes('SANDBOX')
          ? 'SANDBOX'
          : availableEnvironments.includes('MOCK') ? 'MOCK' : ''
      }
    }
  } catch (error) {
    if (requestId === brokerEnvironmentLoadSequence) {
      tastytradeEnvironments.value = []
      brokerEnvironmentError.value =
        `读取券商可用环境失败：${getErrorMessage(error, '请检查券商配置后重试')}`
    }
  } finally {
    if (requestId === brokerEnvironmentLoadSequence) brokerEnvironmentLoading.value = false
  }
}

watch(() => form.value.brokerName, (brokerCode, previousCode) => {
  if (brokerCode !== previousCode) {
    form.value.devAccountId = null
    form.value.tastytradeClientSecret = ''
    form.value.tastytradeRefreshToken = ''
    form.value.tradierAccessToken = ''
    form.value.etradeAccessToken = ''
    form.value.etradeTokenSecret = ''
    form.value.binanceStocksApiKey = ''
    form.value.binanceStocksSecretKey = ''
    form.value.apiEnvironment = ''
  }
  void loadDevAccounts()
  void loadTastytradeEnvironment(true)
})

watch(() => form.value.apiEnvironment, (environment, previousEnvironment) => {
  if (environment !== previousEnvironment) {
    form.value.tastytradeClientSecret = ''
    form.value.tastytradeRefreshToken = ''
    form.value.etradeAccessToken = ''
    form.value.etradeTokenSecret = ''
    form.value.binanceStocksApiKey = ''
    form.value.binanceStocksSecretKey = ''
  }
})

const save = async () => {
  if (saving.value) return
  const brokerName = form.value.brokerName.trim()
  const accountNo = form.value.accountNo.trim()
  const validDevAccount = form.value.devAccountId === null
    || devAccounts.value.some(account => account.id === form.value.devAccountId)
  if (!form.value.companyId
      || !companies.value.some(company => company.id === form.value.companyId)
      || !brokers.value.some(broker => broker.brokerCode === brokerName)
      || !validDevAccount
      || !accountNo) {
    ElMessage.warning('请选择有效公司和券商，并填写账户号')
    return
  }
  if ((isTastytrade.value || isTradier.value || isEtrade.value || isBinanceStocks.value)
      && (brokerEnvironmentLoading.value
    || Boolean(brokerEnvironmentError.value)
    || !externalEnvironments.value.includes(form.value.apiEnvironment))) {
    ElMessage.warning(brokerEnvironmentError.value || '所选券商环境当前不可用')
    return
  }
  if (!form.value.apiEnvironment) {
    ElMessage.warning('请选择账户 API 环境')
    return
  }
  if (requiresTastytradeCredentials.value
      && (!form.value.tastytradeClientSecret.trim()
        || !form.value.tastytradeRefreshToken.trim())) {
    ElMessage.warning('请填写 Tastytrade Client Secret 和 personal Grant Refresh Token')
    return
  }
  if (isTradier.value
      && ['SANDBOX', 'LIVE'].includes(form.value.apiEnvironment)
      && !form.value.tradierAccessToken.trim()) {
    ElMessage.warning('请填写 Tradier 对应环境的 Access Token')
    return
  }
  if (isEtrade.value
      && form.value.apiEnvironment === 'SANDBOX'
      && (!form.value.etradeAccessToken.trim()
        || !form.value.etradeTokenSecret.trim())) {
    ElMessage.warning('请填写 E*TRADE Sandbox 对应的 Access Token 和 Token Secret')
    return
  }
  if (isBinanceStocks.value
      && form.value.apiEnvironment === 'LIVE'
      && (!form.value.binanceStocksApiKey.trim()
        || !form.value.binanceStocksSecretKey.trim())) {
    ElMessage.warning('请填写 Binance Stocks LIVE 对应的 API Key 和 API Secret')
    return
  }

  if (form.value.apiEnvironment === 'LIVE') {
    try {
      await ElMessageBox.confirm(
        'LIVE 将使此账户访问真实券商 API。请确认账户所有者授权，并使用此 Production 账户对应的凭证。',
        '创建真实券商账户',
        { type: 'warning', confirmButtonText: '确认创建 LIVE 账户', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
  }

  saving.value = true
  try {
    const payload = {
      ...form.value,
      brokerName,
      accountNo,
      ...(requiresTastytradeCredentials.value
        ? {
            tastytradeClientSecret: form.value.tastytradeClientSecret.trim(),
            tastytradeRefreshToken: form.value.tastytradeRefreshToken.trim()
          }
        : {}),
      ...(isTradier.value
        ? { tradierAccessToken: form.value.tradierAccessToken.trim() }
        : {}),
      ...(isEtrade.value
        ? {
            etradeAccessToken: form.value.etradeAccessToken.trim(),
            etradeTokenSecret: form.value.etradeTokenSecret.trim()
          }
        : {}),
      ...(isBinanceStocks.value
        ? {
            binanceStocksApiKey: form.value.binanceStocksApiKey.trim(),
            binanceStocksSecretKey: form.value.binanceStocksSecretKey.trim()
          }
        : {})
    }
    await request.post('/admin/broker-accounts', {
      ...payload
    })
    form.value.tastytradeClientSecret = ''
    form.value.tastytradeRefreshToken = ''
    form.value.etradeAccessToken = ''
    form.value.etradeTokenSecret = ''
    form.value.binanceStocksApiKey = ''
    form.value.binanceStocksSecretKey = ''
    ElMessage.success('券商账户已创建')
    await router.push({ name: 'BrokerAccountList' })
  } catch (error) {
    const message = getErrorMessage(error, '请检查账户和券商环境配置')
    if (isDefinitiveApiError(error)) {
      ElMessage.error(`创建失败，账户未创建：${message}`)
    } else {
      ElMessage.warning(`创建请求结果未确认，请先刷新账户列表核对后再提交：${message}`)
    }
  } finally {
    saving.value = false
  }
}

const cancel = () => router.push({ name: 'BrokerAccountList' })

onMounted(loadOptions)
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

.environment-notice {
  margin-bottom: 18px;
}

.field-hint {
  margin-left: 12px;
  color: #64748b;
  font-size: 13px;
}
</style>
