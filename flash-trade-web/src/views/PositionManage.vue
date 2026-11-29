<template>
  <div class="positions-container">
    <div class="toolbar">
      <h2>在仓一览</h2>
      <button type="button" :disabled="loading" @click="fetchPositions">
        {{ loading ? '加载中...' : '刷新' }}
      </button>
    </div>
    <div class="snapshot-notice" role="note">
      下方持仓为系统同步快照，并非实时券商状态。平仓预览会重新读取券商持仓；仅允许 SANDBOX / MOCK 账户，
      并须逐次核对预览后确认。券商受理不代表已成交，结果未确认时不要重复提交。
    </div>
    <div v-if="loading" class="loading">加载中...</div>
    <div v-else-if="loadError" class="error-state" role="alert">
      <span>{{ loadError }}</span>
      <button type="button" @click="fetchPositions">重试</button>
    </div>

    <div
      v-else-if="Object.keys(groupedPositions).length === 0"
      class="empty-state"
      role="status"
    >
      暂无仓位数据
    </div>

    <div v-else>
      <div
        v-for="company in groupedPositions"
        :key="company.id"
        class="company-block"
      >
        <div class="company-header">
          <h3 class="company-title">
            <button
              type="button"
              class="collapse-button"
              :aria-expanded="!collapsedCompanies[company.id]"
              :aria-label="`${collapsedCompanies[company.id] ? '展开' : '收起'}公司 ${company.name} 的在仓`"
              @click="toggleCompany(company.id)"
            >
              <span
                class="collapse-icon"
                :class="{ collapsed: collapsedCompanies[company.id] }"
                aria-hidden="true"
              >
                ▶
              </span>
              {{ company.name }}
            </button>
          </h3>
        </div>

        <div class="company-content" v-show="!collapsedCompanies[company.id]">
          <section
            v-for="user in company.users"
            :key="user.key"
            class="user-block"
          >
            <div class="user-header">
              <h4 class="user-title">
                <button
                  type="button"
                  class="collapse-button"
                  :aria-expanded="!collapsedUsers[user.key]"
                  :aria-label="`${collapsedUsers[user.key] ? '展开' : '收起'}${user.username} 的在仓`"
                  @click="toggleUser(user.key)"
                >
                  <span
                    class="collapse-icon"
                    :class="{ collapsed: collapsedUsers[user.key] }"
                    aria-hidden="true"
                  >
                    ▶
                  </span>
                  {{ user.username }}
                </button>
              </h4>

              <div class="user-actions">
                <span v-if="user.userEnabled === false" class="environment live">
                  用户已停用
                </span>
                <span class="summary" :class="profitClass(user.summary.unrealized)">
                  浮盈：{{ formatNumber(user.summary.unrealized) }}
                </span>
                <span class="summary" :class="profitClass(user.summary.marketValue)">
                  市值：{{ formatNumber(user.summary.marketValue) }}
                </span>
                <span class="environment" :class="{ live: user.apiEnvironment?.toUpperCase() === 'LIVE' }">
                  {{ user.apiEnvironment || '环境未知' }}
                </span>
                <button
                  type="button"
                  class="close-button"
                  :disabled="!canClose(user) || processingCloseUserId !== null"
                  :title="closeButtonTitle(user)"
                  :aria-label="`${user.username} 一键平仓`"
                  @click="startCloseAllPreview(user)"
                >
                  {{ processingCloseUserId === user.userId ? '处理中...' : '一键平仓' }}
                </button>
              </div>
            </div>

            <div class="table-wrapper" v-show="!collapsedUsers[user.key]">
              <table class="position-table" :aria-label="`${user.username} 在仓明细`">
                <thead>
                  <tr>
                    <th>券商</th>
                    <th>账户</th>
                    <th>股票</th>
                    <th>方向</th>
                    <th>数量</th>
                    <th>均价</th>
                    <th>现价</th>
                    <th>市值</th>
                    <th>浮动盈亏</th>
                    <th>更新时间</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-if="user.positions.length === 0">
                    <td colspan="10" class="empty-row">当前账户暂无在仓</td>
                  </tr>
                  <tr v-for="pos in user.positions" :key="pos.brokerAccountId + '-' + pos.symbol">
                    <td>{{ pos.brokerName }}</td>
                    <td>{{ pos.accountId }}</td>
                    <td>{{ pos.symbol }}</td>
                    <td>{{ pos.direction }}</td>
                    <td>{{ pos.quantity }}</td>
                    <td>{{ pos.averageCost.toFixed(2) }}</td>
                    <td>{{ pos.currentPrice.toFixed(2) }}</td>
                    <td>{{ pos.marketValue.toFixed(2) }}</td>
                    <td :class="profitClass(pos.unrealizedPnl)">{{ pos.unrealizedPnl.toFixed(2) }}</td>
                    <td>{{ pos.updatedAt }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>
        </div>
      </div>
    </div>

    <el-dialog
      v-model="closeDialogVisible"
      title="核对一键平仓计划"
      width="min(760px, 94vw)"
      :close-on-click-modal="!closeExecuting"
      :close-on-press-escape="!closeExecuting"
    >
      <template v-if="closePreview">
        <p>
          用户：{{ closePreview.username }}；
          券商：{{ closePreview.brokerName }}；
          账户：{{ closePreview.maskedAccountNo }}；
          环境：{{ closePreview.apiEnvironment }}
        </p>
        <div v-if="closePreview.apiEnvironment.toUpperCase() === 'LIVE'" class="live-warning" role="alert">
          LIVE 账户禁止由此页面执行平仓。
        </div>
        <p v-else-if="closePreview.preview.orders.length === 0" role="status">
          券商当前没有可平仓持仓。
        </p>
        <template v-else>
          <div class="live-warning" role="note">
            下列订单为市价 DAY 平仓委托。提交后可能无法撤回；券商受理不代表成交。
          </div>
          <div class="table-wrapper">
            <table class="position-table">
              <thead>
                <tr>
                  <th>标的</th>
                  <th>方向</th>
                  <th>数量</th>
                  <th>类型</th>
                  <th>有效期</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="order in closePreview.preview.orders" :key="order.symbol">
                  <td>{{ order.symbol }}</td>
                  <td>{{ order.side === 'BUY' ? '买入平仓' : '卖出平仓' }}</td>
                  <td>{{ order.quantity }}</td>
                  <td>{{ order.orderType }}</td>
                  <td>{{ order.timeInForce }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>
        <div v-if="closeExecutionError" class="error-state" role="alert">
          {{ closeExecutionError }}
        </div>
        <div v-if="closeExecution" class="execution-result" role="status">
          <strong>
            {{ closeExecution.execution.allAccepted
              ? '券商已受理全部委托，成交尚未确认。'
              : '部分委托结果未确认；请核对券商订单，勿重复提交。' }}
          </strong>
          <ul>
            <li v-for="(result, index) in closeExecution.execution.results" :key="`${result.symbol}-${index}`">
              {{ result.symbol }} · {{ result.side }} {{ result.quantity }} · {{ result.status }}
              <span v-if="result.message">· {{ result.message }}</span>
            </li>
          </ul>
        </div>
      </template>
      <template #footer>
        <button type="button" class="dialog-button" :disabled="closeExecuting" @click="closeDialogVisible = false">
          关闭
        </button>
        <button
          v-if="closePreview && closePreview.preview.orders.length > 0 && !closeExecutionAttempted"
          type="button"
          class="dialog-confirm-button"
          :disabled="closeExecuting || closePreview.apiEnvironment.toUpperCase() === 'LIVE'"
          @click="executeCloseAll"
        >
          {{ closeExecuting ? '提交中...' : '确认提交平仓委托' }}
        </button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'

interface Position {
  companyId: number
  companyName: string
  brokerAccountId: number
  currentBindingUserId: number | null
  currentBindingUsername: string | null
  accountId: string
  brokerName: string
  apiEnvironment: string | null
  symbol: string
  quantity: number
  direction: string
  averageCost: number
  currentPrice: number
  marketValue: number
  unrealizedPnl: number
  updatedAt: string
}

interface PositionApiRecord {
  company_id?: number | string | null
  company_name?: string | null
  broker_account_id?: number | string | null
  current_binding_user_id?: number | string | null
  current_binding_username?: string | null
  current_binding_user_enabled?: boolean | number | null
  account_id?: string | null
  broker_name?: string | null
  api_environment?: string | null
  has_position?: boolean
  symbol?: string | null
  quantity?: number | string | null
  average_cost?: number | string | null
  current_price?: number | string | null
  market_value?: number | string | null
  unrealized_pnl?: number | string | null
  updated_at?: string | null
}

interface UserPositionGroup {
  key: string
  userId: number | null
  username: string
  userEnabled: boolean | null
  brokerAccountId: number
  apiEnvironment: string | null
  positions: Position[]
  summary: { unrealized: number; marketValue: number }
}

interface CompanyPositionGroup {
  id: number
  name: string
  users: UserPositionGroup[]
}

interface PositionMetadata {
  companyId: number
  companyName: string
  brokerAccountId: number
  currentBindingUserId: number | null
  currentBindingUsername: string | null
  currentBindingUserEnabled: boolean | null
  accountId: string
  apiEnvironment: string | null
}

interface CloseOrderPlan {
  symbol: string
  side: string
  quantity: number
  orderType: string
  timeInForce: string
}

interface AdminClosePreview {
  userId: number
  username: string
  brokerAccountId: number
  brokerName: string
  maskedAccountNo: string
  apiEnvironment: string
  preview: {
    clientOperationId: string
    snapshotFingerprint: string
    orders: CloseOrderPlan[]
  }
}

interface CloseOrderExecutionResult {
  symbol: string
  side: string
  quantity: number
  status: string
  message: string
}

interface AdminCloseExecution {
  userId: number
  username: string
  execution: {
    clientOperationId: string
    allAccepted: boolean
    results: CloseOrderExecutionResult[]
  }
}

const groupedPositions = ref<CompanyPositionGroup[]>([])
const collapsedCompanies = reactive<Record<number, boolean>>({})
const collapsedUsers = reactive<Record<string, boolean>>({})
const loading = ref(true)
const loadError = ref('')
const closeDialogVisible = ref(false)
const closeExecuting = ref(false)
const closeExecutionAttempted = ref(false)
const closeExecutionError = ref('')
const processingCloseUserId = ref<number | null>(null)
const closePreview = ref<AdminClosePreview | null>(null)
const closeExecution = ref<AdminCloseExecution | null>(null)

let activeRequestId = 0

const profitClass = (value: number) => (value > 0 ? 'profit' : value < 0 ? 'loss' : '')
const formatNumber = (value: number) => Number.isFinite(value) ? value.toFixed(2) : '—'
const numericValue = (value: number | string | null | undefined) => {
  const parsed = Number(value ?? 0)
  return Number.isFinite(parsed) ? parsed : 0
}

const errorMessage = (error: unknown) => {
  if (typeof error === 'object' && error !== null && 'error' in error) {
    const body = error.error
    if (typeof body === 'object' && body !== null && 'message' in body && typeof body.message === 'string') {
      return body.message
    }
  }
  if (error instanceof Error && error.message) return error.message
  return String(error)
}

const normalizeMetadata = (row: PositionApiRecord): PositionMetadata => {
  const companyId = Number(row.company_id)
  const brokerAccountId = Number(row.broker_account_id)
  const currentBindingUserId = row.current_binding_user_id == null
    ? null
    : Number(row.current_binding_user_id)
  const enabledValue = row.current_binding_user_enabled
  const currentBindingUserEnabled = typeof enabledValue === 'boolean'
    ? enabledValue
    : enabledValue === 1
      ? true
      : enabledValue === 0
        ? false
        : null
  if (!Number.isSafeInteger(companyId) || companyId <= 0
      || !Number.isSafeInteger(brokerAccountId) || brokerAccountId <= 0
      || (currentBindingUserId != null
        && (!Number.isSafeInteger(currentBindingUserId) || currentBindingUserId <= 0))
      || (enabledValue != null && currentBindingUserEnabled == null)
      || (currentBindingUserId != null && currentBindingUserEnabled == null)
      || typeof row.company_name !== 'string'
      || typeof row.account_id !== 'string'
      || (row.api_environment != null && typeof row.api_environment !== 'string')
      || (row.current_binding_username != null
        && typeof row.current_binding_username !== 'string')) {
    throw new Error('服务器返回的持仓所属公司、账户或用户信息无效')
  }
  return {
    companyId,
    companyName: row.company_name,
    brokerAccountId,
    currentBindingUserId,
    currentBindingUsername: row.current_binding_username ?? null,
    currentBindingUserEnabled,
    accountId: row.account_id,
    apiEnvironment: row.api_environment ?? null
  }
}

const normalizePosition = (row: PositionApiRecord, metadata: PositionMetadata): Position => {
  const quantity = numericValue(row.quantity)
  if (typeof row.symbol !== 'string'
      || !row.symbol) {
    throw new Error('服务器返回的持仓记录格式无效')
  }
  return {
    ...metadata,
    brokerName: String(row.broker_name ?? ''),
    symbol: row.symbol,
    quantity,
    direction: quantity >= 0 ? '多头' : '空头',
    averageCost: numericValue(row.average_cost),
    currentPrice: numericValue(row.current_price),
    marketValue: numericValue(row.market_value),
    unrealizedPnl: numericValue(row.unrealized_pnl),
    updatedAt: row.updated_at ? String(row.updated_at) : ''
  }
}

const normalizeGroups = (records: Record<string, PositionApiRecord[]>) => {
  const companies = new Map<number, CompanyPositionGroup>()
  Object.entries(records).forEach(([key, rows]) => {
    if (!Array.isArray(rows)) throw new Error(`持仓分组 ${key} 的格式无效`)
    rows.forEach(row => {
      if (!row || typeof row !== 'object'
          || typeof row.has_position !== 'boolean') {
        throw new Error(`持仓分组 ${key} 的账户记录格式无效`)
      }
      const metadata = normalizeMetadata(row)
      let company = companies.get(metadata.companyId)
      if (!company) {
        company = { id: metadata.companyId, name: metadata.companyName, users: [] }
        companies.set(metadata.companyId, company)
      } else if (company.name !== metadata.companyName) {
        throw new Error(`公司 ${metadata.companyId} 的名称数据不一致`)
      }

      const userKey = metadata.currentBindingUserId == null
        ? `unbound:${metadata.brokerAccountId}`
        : `user:${metadata.currentBindingUserId}`
      let user = company.users.find(item => item.key === userKey)
      if (!user) {
        user = {
          key: userKey,
          userId: metadata.currentBindingUserId,
          userEnabled: metadata.currentBindingUserEnabled,
          username: metadata.currentBindingUsername
            || (metadata.currentBindingUserId == null
              ? `未绑定用户 · 账户 ${metadata.accountId}`
              : `用户 ${metadata.currentBindingUserId}`),
          brokerAccountId: metadata.brokerAccountId,
          apiEnvironment: metadata.apiEnvironment,
          positions: [],
          summary: { unrealized: 0, marketValue: 0 }
        }
        company.users.push(user)
      } else if (user.brokerAccountId !== metadata.brokerAccountId) {
        throw new Error(`用户 ${user.username} 绑定了多个券商账户，拒绝执行一键平仓`)
      } else if (user.apiEnvironment !== metadata.apiEnvironment) {
        throw new Error(`用户 ${user.username} 的账户环境数据不一致`)
      }
      if (!row.has_position) return

      const position = normalizePosition(row, metadata)
      user.positions.push(position)
      user.summary.unrealized += position.unrealizedPnl
      user.summary.marketValue += position.marketValue
    })
  })

  return [...companies.values()]
    .sort((left, right) => left.name.localeCompare(right.name))
    .map(company => ({
      ...company,
      users: company.users.sort((left, right) => left.username.localeCompare(right.username))
    }))
}

const fetchPositions = async () => {
  const requestId = ++activeRequestId
  loading.value = true
  loadError.value = ''
  try {
    const res = await request.get<Record<string, PositionApiRecord[]>>('/positions')
    if (!res || typeof res !== 'object' || Array.isArray(res)) {
      throw new Error('服务器返回的持仓数据格式无效')
    }
    if (requestId === activeRequestId) {
      const nextGrouped = normalizeGroups(res)
      nextGrouped.forEach(company => {
        if (!(company.id in collapsedCompanies)) collapsedCompanies[company.id] = false
        company.users.forEach(user => {
          if (!(user.key in collapsedUsers)) collapsedUsers[user.key] = false
        })
      })
      groupedPositions.value = nextGrouped
    }
  } catch (error) {
    if (requestId === activeRequestId) loadError.value = `加载仓位失败：${errorMessage(error)}`
  } finally {
    if (requestId === activeRequestId) loading.value = false
  }
}

const toggleCompany = (companyId: number) => {
  collapsedCompanies[companyId] = !collapsedCompanies[companyId]
}

const toggleUser = (userKey: string) => {
  collapsedUsers[userKey] = !collapsedUsers[userKey]
}

const canClose = (user: UserPositionGroup) => user.userId != null
  && user.userEnabled === true
  && ['SANDBOX', 'MOCK'].includes((user.apiEnvironment ?? '').toUpperCase())

const closeButtonTitle = (user: UserPositionGroup) => {
  if (user.userId == null) return '账户当前未绑定用户'
  if (user.userEnabled !== true) return '用户已停用或状态未知，已拒绝一键平仓'
  if (!user.apiEnvironment) return '账户环境未知，已拒绝一键平仓'
  if (user.apiEnvironment.toUpperCase() === 'LIVE') return 'LIVE 账户禁止由此页面执行平仓'
  if (!canClose(user)) return '仅允许 SANDBOX / MOCK 账户'
  return '先预览券商实时持仓，再确认提交市价平仓委托'
}

const createOperationId = () => Array.from(window.crypto.getRandomValues(new Uint8Array(16)))
  .map(value => value.toString(16).padStart(2, '0'))
  .join('')

const startCloseAllPreview = async (user: UserPositionGroup) => {
  if (!canClose(user) || user.userId == null) return
  processingCloseUserId.value = user.userId
  closePreview.value = null
  closeExecution.value = null
  closeExecutionError.value = ''
  closeExecutionAttempted.value = false
  try {
    const preview = await request.post<AdminClosePreview>('/positions/close_all/preview', {
      userId: user.userId,
      clientOperationId: createOperationId()
    })
    closePreview.value = preview
    closeDialogVisible.value = true
  } catch (error) {
    ElMessage.error(`平仓预览失败：${errorMessage(error)}`)
  } finally {
    processingCloseUserId.value = null
  }
}

const executeCloseAll = async () => {
  const preview = closePreview.value
  if (!preview || closeExecuting.value || closeExecutionAttempted.value
      || preview.preview.orders.length === 0
      || preview.apiEnvironment.toUpperCase() === 'LIVE') return

  closeExecuting.value = true
  closeExecutionAttempted.value = true
  closeExecutionError.value = ''
  try {
    closeExecution.value = await request.post<AdminCloseExecution>('/positions/close_all', {
      userId: preview.userId,
      clientOperationId: preview.preview.clientOperationId,
      snapshotFingerprint: preview.preview.snapshotFingerprint
    })
    ElMessage.warning(
      closeExecution.value.execution.allAccepted
        ? '券商已受理平仓委托，成交状态尚未确认。'
        : '平仓结果部分或全部未确认，请核对券商订单；不要重复提交。'
    )
    await fetchPositions()
  } catch (error) {
    closeExecutionError.value = `执行结果未确认，可能已有委托提交。请核对券商订单后再操作；不要重复提交。(${errorMessage(error)})`
    ElMessage.error('平仓执行结果未确认，请勿重复提交。')
  } finally {
    closeExecuting.value = false
  }
}

onMounted(fetchPositions)
</script>

<style scoped>
.positions-container {
  padding: 16px;
}

.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}

.toolbar h2 {
  margin: 0;
}

.snapshot-notice {
  margin-bottom: 16px;
  padding: 10px 12px;
  color: #854d0e;
  background: #fefce8;
  border: 1px solid #fde68a;
  border-radius: 4px;
}

.toolbar button,
.error-state button,
.close-button {
  padding: 8px 14px;
  border: 1px solid #cbd5e1;
  border-radius: 4px;
  background: #fff;
  cursor: pointer;
}

.close-button:disabled {
  color: #64748b;
  background: #e2e8f0;
  cursor: not-allowed;
  opacity: 0.8;
}

.environment {
  padding: 3px 7px;
  border-radius: 4px;
  color: #1e3a8a;
  background: #dbeafe;
  font-size: 12px;
}

.environment.live {
  color: #991b1b;
  background: #fee2e2;
}

.live-warning {
  margin: 10px 0;
  padding: 10px 12px;
  color: #991b1b;
  background: #fef2f2;
  border: 1px solid #fecaca;
  border-radius: 4px;
}

.execution-result {
  margin-top: 12px;
  padding: 12px;
  background: #f8fafc;
  border: 1px solid #cbd5e1;
}

.dialog-button,
.dialog-confirm-button {
  margin-left: 8px;
  padding: 8px 14px;
  border: 1px solid #cbd5e1;
  border-radius: 4px;
  cursor: pointer;
}

.dialog-confirm-button {
  color: #fff;
  background: #b91c1c;
  border-color: #b91c1c;
}

.dialog-button:disabled,
.dialog-confirm-button:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.toolbar button:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.error-state {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 14px;
  color: #b91c1c;
  background: #fef2f2;
  border: 1px solid #fecaca;
}

.empty-state {
  display: grid;
  min-height: 220px;
  place-items: center;
  padding: 24px;
  color: #64748b;
  text-align: center;
  background: #fff;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
}

.company-block {
  margin-bottom: 20px;
  border: 1px solid #ddd;
  background: #fff;
}

.company-header {
  padding: 10px 14px;
  background: #1f2937;
  color: #fff;
}

.company-title,
.user-title {
  margin: 0;
}

.company-content {
  padding: 12px;
}

.user-block {
  margin-bottom: 12px;
  border: 1px solid #ddd;
  background: #fff;
}

.user-block:last-child {
  margin-bottom: 0;
}

.user-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 14px;
  background: #2c3e50;
  color: #fff;
}

.collapse-button {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 0;
  border: 0;
  color: inherit;
  background: transparent;
  font: inherit;
  cursor: pointer;
}

.collapse-button:focus-visible {
  outline: 2px solid #42b883;
  outline-offset: 3px;
}

.collapse-icon {
  transition: transform 0.2s ease;
}

.collapse-icon:not(.collapsed) {
  transform: rotate(90deg);
}

.user-actions {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.position-table {
  width: 100%;
  border-collapse: collapse;
}

.position-table th,
.position-table td {
  border: 1px solid #ddd;
  padding: 8px;
  text-align: center;
}

.position-table th {
  background: #f5f5f5;
}

.summary-row {
  font-weight: bold;
  background: #fafafa;
}

.table-wrapper {
  max-height: 320px;
  overflow: auto;
}

.empty-row {
  height: 60px;
  color: #bbb;
}

.profit {
  color: #e53935;
  font-weight: bold;
}

.loss {
  color: #43a047;
  font-weight: bold;
}

.loading {
  padding: 40px;
  text-align: center;
  color: #999;
}

@media (max-width: 760px) {
  .user-header {
    align-items: flex-start;
    flex-direction: column;
  }

  .user-actions {
    justify-content: flex-start;
  }
}
</style>
