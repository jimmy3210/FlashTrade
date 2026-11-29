<template>
  <div class="page">
    <el-card>
      <template #header>
        <div class="card-header">
          <div>
            <h2>用户账户绑定</h2>
            <p class="subtitle">查看和管理用户当前使用的券商账户</p>
          </div>
          <div class="header-actions">
            <el-button :loading="pageLoading" @click="loadPage">刷新</el-button>
            <el-button
              type="primary"
              :disabled="pageLoading || actionAccountId !== null || !!pageError || bindableUsers.length === 0"
              @click="openBindDialog"
            >
              绑定账户
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        title="绑定后，登录用户的请求将使用该账户配置的 MOCK、SANDBOX 或 LIVE 环境；LIVE 会访问真实券商 API。"
        type="warning"
        show-icon
        :closable="false"
        class="notice"
      />

      <el-alert
        v-if="pageError"
        title="绑定列表加载失败"
        :description="pageError"
        type="error"
        show-icon
        :closable="false"
        class="notice"
      >
        <el-button type="primary" plain @click="loadPage">重试</el-button>
      </el-alert>

      <el-form v-else :inline="true" class="filters" @submit.prevent>
        <el-form-item label="搜索">
          <el-input
            v-model="keyword"
            clearable
            placeholder="用户名、券商或账户尾号"
            class="search-input"
          />
        </el-form-item>
      </el-form>

      <el-table
        v-if="!pageError"
        v-loading="pageLoading || actionAccountId !== null"
        :data="pageBindings"
        row-key="id"
        stripe
        empty-text="暂无当前绑定账户"
      >
        <el-table-column prop="currentBindingUserId" label="用户 ID" width="100" />
        <el-table-column label="用户名" min-width="150" show-overflow-tooltip>
          <template #default="{ row }: { row: BrokerAccount }">
            {{ row.currentBindingUsername || '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="companyName" label="所属公司" min-width="150" show-overflow-tooltip />
        <el-table-column prop="brokerName" label="券商" min-width="130" show-overflow-tooltip>
          <template #default="{ row }: { row: BrokerAccount }">
            {{ row.brokerName || '—' }}
          </template>
        </el-table-column>
        <el-table-column label="账户号" min-width="140">
          <template #default="{ row }: { row: BrokerAccount }">
            {{ maskAccount(row.accountNo) }}
          </template>
        </el-table-column>
        <el-table-column prop="accountType" label="类型" width="100" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }: { row: BrokerAccount }">
            <el-tag :type="statusType(row.status)">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="API 环境" width="120">
          <template #default="{ row }: { row: BrokerAccount }">
            <el-tag :type="environmentType(row.apiEnvironment)">
              {{ row.apiEnvironment }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }: { row: BrokerAccount }">
            <el-button
              link
              type="primary"
              :disabled="actionAccountId !== null || row.currentBindingUserId === null
                || !isUserEnabled(row.currentBindingUserId)"
              @click="openSwitchDialog(row)"
            >
              切换账户
            </el-button>
            <el-button
              link
              type="danger"
              :loading="actionAccountId === row.id"
              :disabled="actionAccountId !== null || row.currentBindingUserId === null"
              @click="unbindAccount(row)"
            >
              解除绑定
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="!pageError" class="table-footer">
        <span>共 {{ filteredBindings.length }} 条绑定</span>
        <el-pagination
          v-model:current-page="currentPage"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="filteredBindings.length"
          layout="sizes, prev, pager, next"
          background
        />
      </div>
    </el-card>

    <el-dialog
      v-model="bindingDialogVisible"
      :title="dialogMode === 'switch' ? '切换绑定账户' : '绑定账户'"
      width="520px"
      @closed="resetBindingDialog"
    >
      <el-alert
        v-if="dialogError"
        title="绑定状态未确认"
        :description="dialogError"
        type="error"
        show-icon
        :closable="false"
        class="notice"
      />

      <el-form label-position="top">
        <el-form-item label="用户">
          <el-select
            v-model="targetUserId"
            filterable
            placeholder="请选择用户"
            :disabled="dialogMode === 'switch' || actionAccountId !== null"
            class="full-width"
            @change="targetAccountId = null"
          >
            <el-option
              v-for="user in dialogUsers"
              :key="user.userId"
              :label="`${user.username} · ${user.companyName} (ID: ${user.userId})`"
              :value="user.userId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="券商账户">
          <el-select
            v-model="targetAccountId"
            filterable
            placeholder="请选择未绑定的活跃账户"
            :disabled="targetUserId === null || actionAccountId !== null"
            class="full-width"
          >
            <el-option
              v-for="account in availableAccounts"
              :key="account.id"
              :label="`${account.brokerName || '券商'} · ${maskAccount(account.accountNo)} · ${account.apiEnvironment}`"
              :value="account.id"
            />
          </el-select>
          <el-empty
            v-if="targetUserId !== null && availableAccounts.length === 0"
            description="该公司没有未绑定的活跃账户"
            :image-size="64"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button :disabled="actionAccountId !== null" @click="bindingDialogVisible = false">
          取消
        </el-button>
        <el-button
          type="primary"
          :loading="actionAccountId !== null"
          :disabled="targetUserId === null || targetAccountId === null"
          @click="submitBinding"
        >
          确认{{ dialogMode === 'switch' ? '切换' : '绑定' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getErrorMessage } from '@/utils/errorMessage'
import request from '@/utils/request'

interface UserOption {
  userId: number
  username: string
  companyId: number
  companyName: string
  deleteFlag: number
}

interface BrokerAccount {
  id: number
  companyId: number
  companyName: string | null
  brokerName: string | null
  brokerCode: string | null
  accountNo: string
  accountType: string
  status: string
  apiEnvironment: string
  currentBindingUsername: string | null
  currentBindingUserId: number | null
}

type DialogMode = 'bind' | 'switch'

const users = ref<UserOption[]>([])
const allAccounts = ref<BrokerAccount[]>([])
const pageLoading = ref(false)
const pageError = ref('')
const actionAccountId = ref<number | null>(null)
const keyword = ref('')
const currentPage = ref(1)
const pageSize = ref(10)
const bindingDialogVisible = ref(false)
const dialogMode = ref<DialogMode>('bind')
const dialogError = ref('')
const targetUserId = ref<number | null>(null)
const targetAccountId = ref<number | null>(null)

const bindings = computed(() =>
  allAccounts.value.filter(account => account.currentBindingUserId !== null)
)
const bindableUsers = computed(() => {
  const boundUserIds = new Set(
    bindings.value.flatMap(account =>
      account.currentBindingUserId === null ? [] : [account.currentBindingUserId]
    )
  )
  return users.value.filter(user =>
    user.deleteFlag === 0 && !boundUserIds.has(user.userId)
  )
})
const dialogUsers = computed(() =>
  dialogMode.value === 'switch'
    ? users.value.filter(user => user.userId === targetUserId.value && user.deleteFlag === 0)
    : bindableUsers.value
)
const availableAccounts = computed(() => {
  const targetUser = users.value.find(user => user.userId === targetUserId.value)
  if (!targetUser || targetUser.deleteFlag !== 0) return []
  return allAccounts.value.filter(account =>
    account.companyId === targetUser.companyId
      && account.status === 'ACTIVE'
      && account.currentBindingUserId === null
  )
})
const filteredBindings = computed(() => {
  const search = keyword.value.trim().toLocaleLowerCase()
  if (!search) return bindings.value
  return bindings.value.filter(account =>
    [
      account.currentBindingUsername,
      account.brokerName,
      account.accountNo,
      account.apiEnvironment
    ].some(value => value?.toLocaleLowerCase().includes(search))
  )
})
const pageBindings = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredBindings.value.slice(start, start + pageSize.value)
})

watch([keyword, pageSize], () => {
  currentPage.value = 1
})

const errorMessage = (error: unknown) =>
  getErrorMessage(error, '请求失败，请稍后重试')

const maskAccount = (accountNo: string) =>
  accountNo.length <= 4 ? '••••' : `${'•'.repeat(Math.min(accountNo.length - 4, 8))}${accountNo.slice(-4)}`

const environmentType = (environment: string) => ({
  MOCK: 'info',
  SANDBOX: 'success',
  LIVE: 'danger'
}[environment] ?? 'warning')

const statusType = (status: string) => ({
  ACTIVE: 'success',
  SUSPENDED: 'warning',
  CLOSED: 'info'
}[status] ?? 'info')

const loadPage = async () => {
  pageLoading.value = true
  pageError.value = ''
  try {
    const [userResult, accountResult] = await Promise.all([
      request.get<UserOption[]>('/users'),
      request.get<BrokerAccount[]>('/admin/broker-accounts')
    ])
    if (!Array.isArray(userResult) || !Array.isArray(accountResult)) {
      throw new Error('服务器返回的数据格式无效')
    }
    users.value = userResult
    allAccounts.value = accountResult
    const lastPage = Math.max(1, Math.ceil(filteredBindings.value.length / pageSize.value))
    if (currentPage.value > lastPage) currentPage.value = lastPage
    return true
  } catch (error) {
    pageError.value = errorMessage(error)
    return false
  } finally {
    pageLoading.value = false
  }
}

const openBindDialog = () => {
  dialogMode.value = 'bind'
  targetUserId.value = null
  targetAccountId.value = null
  dialogError.value = ''
  bindingDialogVisible.value = true
}

const openSwitchDialog = (account: BrokerAccount) => {
  if (account.currentBindingUserId === null) return
  dialogMode.value = 'switch'
  targetUserId.value = account.currentBindingUserId
  targetAccountId.value = null
  dialogError.value = ''
  bindingDialogVisible.value = true
}

const resetBindingDialog = () => {
  dialogMode.value = 'bind'
  dialogError.value = ''
  targetUserId.value = null
  targetAccountId.value = null
}

const isUserBound = (userId: number) =>
  allAccounts.value.some(account => account.currentBindingUserId === userId)

const isUserEnabled = (userId: number) =>
  users.value.some(user => user.userId === userId && user.deleteFlag === 0)

const submitBinding = async () => {
  const userId = targetUserId.value
  const accountId = targetAccountId.value
  if (userId === null || accountId === null || actionAccountId.value !== null) return

  const user = users.value.find(option => option.userId === userId)
  const account = availableAccounts.value.find(option => option.id === accountId)
  if (!user || user.deleteFlag !== 0 || !account) {
    dialogError.value = '所选用户或账户已变化，请刷新后重试'
    return
  }

  try {
    await ElMessageBox.confirm(
      `确认将用户“${user.username}”${dialogMode.value === 'switch' ? '切换到' : '绑定到'} ${account.apiEnvironment} 账户 ${maskAccount(account.accountNo)}？`,
      account.apiEnvironment === 'LIVE' ? '绑定真实券商账户' : '确认账户绑定',
      {
        type: account.apiEnvironment === 'LIVE' ? 'error' : 'warning',
        confirmButtonText: account.apiEnvironment === 'LIVE' ? '确认绑定 LIVE' : '确认',
        cancelButtonText: '取消'
      }
    )
  } catch {
    return
  }

  actionAccountId.value = account.id
  dialogError.value = ''
  try {
    await request.post<void>(`/admin/broker-accounts/user/${userId}/bind/${account.id}`)
    const refreshed = await loadPage()
    if (!refreshed) {
      dialogError.value = '绑定请求已提交，但刷新失败；请刷新列表核对当前状态'
      return
    }
    const isBoundToTarget = allAccounts.value.some(
      item => item.id === account.id && item.currentBindingUserId === userId
    )
    if (isBoundToTarget) {
      bindingDialogVisible.value = false
      ElMessage.success(dialogMode.value === 'switch' ? '账户切换成功' : '账户绑定成功')
    } else {
      dialogError.value = '请求已返回，但绑定状态未确认；请刷新列表后核对'
    }
  } catch (error) {
    const refreshed = await loadPage()
    if (refreshed && allAccounts.value.some(
      item => item.id === account.id && item.currentBindingUserId === userId
    )) {
      bindingDialogVisible.value = false
      ElMessage.success('账户绑定已确认')
    } else {
      dialogError.value = `绑定结果未确认：${errorMessage(error)}`
    }
  } finally {
    actionAccountId.value = null
  }
}

const unbindAccount = async (account: BrokerAccount) => {
  const userId = account.currentBindingUserId
  if (userId === null || actionAccountId.value !== null) return

  try {
    await ElMessageBox.confirm(
      `确认解除用户“${account.currentBindingUsername || userId}”与 ${account.apiEnvironment} 账户 ${maskAccount(account.accountNo)} 的绑定？账户记录和交易历史不会删除。`,
      '解除账户绑定',
      {
        type: 'warning',
        confirmButtonText: '确认解除',
        cancelButtonText: '取消'
      }
    )
  } catch {
    return
  }

  actionAccountId.value = account.id
  try {
    await request.delete<void>(
      `/admin/broker-accounts/user/${userId}/bind/${account.id}`
    )
    const refreshed = await loadPage()
    if (!refreshed) {
      ElMessage.warning('解除请求已提交，但列表刷新失败，请刷新后核对')
    } else if (!isUserBound(userId)) {
      ElMessage.success('账户绑定已解除')
    } else {
      ElMessage.warning('用户当前绑定状态已变化，请刷新后核对')
    }
  } catch (error) {
    const refreshed = await loadPage()
    if (refreshed && !isUserBound(userId)) {
      ElMessage.success('账户绑定已解除')
    } else {
      ElMessage.error(`解除结果未确认，请刷新后核对：${errorMessage(error)}`)
    }
  } finally {
    actionAccountId.value = null
  }
}

onMounted(loadPage)
</script>

<style scoped>
.page {
  max-width: 1280px;
  margin: 0 auto;
  padding: 16px;
}

.card-header,
.header-actions,
.table-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-header h2 {
  margin: 0;
  font-size: 20px;
}

.subtitle {
  margin: 6px 0 0;
  color: #909399;
  font-size: 13px;
}

.notice {
  margin-bottom: 16px;
}

.filters {
  margin-bottom: 12px;
}

.search-input {
  width: 280px;
}

.table-footer {
  margin-top: 16px;
  color: #606266;
  font-size: 13px;
}

.full-width {
  width: 100%;
}

@media (max-width: 640px) {
  .card-header,
  .table-footer {
    align-items: flex-start;
    flex-direction: column;
  }

  .header-actions {
    justify-content: flex-start;
  }

  .search-input {
    width: 100%;
  }
}
</style>
