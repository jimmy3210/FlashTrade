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
        title="账户环境由管理员指定。LIVE 会调用真实券商账户；请确认账户所有者授权和生产准入已完成。"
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
const tastytradeEnvironment = ref<string | null>(null)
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
  apiEnvironment: 'SANDBOX'
})
const isTastytrade = computed(() => form.value.brokerName.trim().toUpperCase() === 'TASTYTRADE')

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

watch(() => form.value.brokerName, (brokerCode, previousCode) => {
  if (brokerCode !== previousCode) form.value.devAccountId = null
  void loadDevAccounts()
  void loadTastytradeEnvironment(true)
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
  if (isTastytrade.value && (brokerEnvironmentLoading.value
    || Boolean(brokerEnvironmentError.value) || !tastytradeEnvironment.value)) {
    ElMessage.warning(brokerEnvironmentError.value || '尚未确认 Tastytrade 当前允许的环境')
    return
  }
  if (isTastytrade.value && form.value.apiEnvironment !== tastytradeEnvironment.value) {
    ElMessage.warning('请选择服务端当前允许的 Tastytrade 环境')
    return
  }

  if (form.value.apiEnvironment === 'LIVE') {
    try {
      await ElMessageBox.confirm(
        'LIVE 将使此绑定账户访问真实券商 API。请确认账户所有者授权、Production Secret 和生产准入均已完成。',
        '创建真实券商账户',
        { type: 'warning', confirmButtonText: '确认创建 LIVE 账户', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
  }

  saving.value = true
  try {
    await request.post('/admin/broker-accounts', {
      ...form.value,
      brokerName,
      accountNo
    })
    ElMessage.success('券商账户已创建')
    await router.push({ name: 'BrokerAccountList' })
  } catch (error) {
    ElMessage.warning(
      `创建请求结果未确认，请先刷新账户列表核对后再提交：${getErrorMessage(error, '请检查账户和券商环境配置')}`
    )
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
