<template>
  <div class="view-page">
    <el-card>
      <template #header>
        <div class="card-header">
          <h2>券商账户详情</h2>
          <el-button @click="back">返回</el-button>
        </div>
      </template>

      <el-skeleton v-if="loading" :rows="7" animated />
      <div v-else-if="loadError">
        <el-alert
          title="账户详情加载失败"
          :description="loadError"
          type="error"
          show-icon
          :closable="false"
        />
        <el-button type="primary" plain class="retry-button" @click="loadAccount">重试</el-button>
      </div>
      <template v-else-if="account">
        <el-alert
          v-if="account.apiEnvironment === 'LIVE'"
          title="LIVE 账户不能通过管理端进行编辑。"
          type="warning"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-alert
          v-if="permissionError"
          :title="permissionError"
          type="info"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-alert
          v-if="revealError"
          :title="revealError"
          type="error"
          show-icon
          :closable="false"
          class="environment-notice"
        />
        <el-descriptions :column="2" border>
          <el-descriptions-item label="账户 ID">{{ account.id }}</el-descriptions-item>
          <el-descriptions-item label="所属公司 ID">{{ account.companyId }}</el-descriptions-item>
          <el-descriptions-item label="所属公司">{{ account.companyName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="当前绑定用户">{{ account.currentBindingUsername || '未绑定' }}</el-descriptions-item>
          <el-descriptions-item label="券商">{{ account.brokerName || account.brokerCode || '—' }}</el-descriptions-item>
          <el-descriptions-item label="账户号">
            <div class="account-number">
              <span>{{ revealedAccountNo || account.accountNo }}</span>
              <el-button
                v-if="canRevealAccountNo"
                link
                type="primary"
                :loading="revealLoading"
                @click="toggleAccountNumber"
              >
                {{ revealedAccountNo ? '隐藏完整账号' : '显示完整账号' }}
              </el-button>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="账户类型">{{ account.accountType }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ account.status }}</el-descriptions-item>
          <el-descriptions-item label="API 环境">
            <el-tag :type="account.apiEnvironment === 'SANDBOX' ? 'success' : 'warning'">
              {{ account.apiEnvironment }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="开发者账号 ID">{{ account.devAccountId ?? '—' }}</el-descriptions-item>
        </el-descriptions>
        <div class="actions">
          <el-button v-if="account.apiEnvironment === 'SANDBOX'" type="primary" @click="edit">编辑</el-button>
          <el-button @click="back">返回列表</el-button>
        </div>
      </template>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { loadIsPlatformAdmin } from '@/utils/adminPermissions'
import { getErrorMessage } from '@/utils/errorMessage'
import request from '@/utils/request'

interface BrokerAccount {
  id: number
  companyId: number
  companyName: string | null
  currentBindingUsername: string | null
  brokerName: string | null
  brokerCode: string | null
  accountNo: string
  accountType: string
  status: string
  apiEnvironment: string
  devAccountId: number | null
}

const route = useRoute()
const router = useRouter()
const account = ref<BrokerAccount | null>(null)
const loading = ref(false)
const loadError = ref('')
const canRevealAccountNo = ref(false)
const permissionError = ref('')
const revealedAccountNo = ref('')
const revealLoading = ref(false)
const revealError = ref('')

const loadAccount = async () => {
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    loadError.value = '账户 ID 无效'
    return
  }
  loading.value = true
  loadError.value = ''
  canRevealAccountNo.value = false
  permissionError.value = ''
  revealedAccountNo.value = ''
  revealError.value = ''
  try {
    account.value = await request.get<BrokerAccount>(`/admin/broker-accounts/${id}`)
    try {
      canRevealAccountNo.value = await loadIsPlatformAdmin()
    } catch (error) {
      canRevealAccountNo.value = false
      permissionError.value = `无法确认完整账户号查看权限：${getErrorMessage(error, '请重新登录后重试')}`
    }
  } catch (error) {
    loadError.value = getErrorMessage(error, '请检查管理端 API 服务后重试')
  } finally {
    loading.value = false
  }
}

const toggleAccountNumber = async () => {
  if (revealedAccountNo.value) {
    revealedAccountNo.value = ''
    return
  }

  const id = Number(route.params.id)
  if (!canRevealAccountNo.value || !account.value || !Number.isInteger(id) || id <= 0 || revealLoading.value) {
    return
  }

  try {
    await ElMessageBox.confirm(
      '完整账户号属于敏感信息。确认后仅在当前详情页显示，本次查看会记录在管理 API 审计日志中。',
      '显示完整账户号',
      {
        type: 'warning',
        confirmButtonText: '确认显示',
        cancelButtonText: '取消'
      }
    )
  } catch {
    return
  }

  revealLoading.value = true
  revealError.value = ''
  try {
    const accountNo = await request.get<string>(
      `/admin/broker-accounts/${id}/reveal-account-number`
    )
    if (typeof accountNo !== 'string' || !accountNo.trim()) {
      throw new Error('服务器未返回有效的账户号')
    }
    revealedAccountNo.value = accountNo
  } catch (error) {
    revealError.value = getErrorMessage(error, '完整账户号读取失败，请稍后重试')
  } finally {
    revealLoading.value = false
  }
}

const back = () => router.push({ name: 'BrokerAccountList' })
const edit = () => {
  if (account.value?.apiEnvironment !== 'SANDBOX') return
  router.push({ name: 'BrokerAccountEdit', params: { id: account.value.id } })
}

onMounted(loadAccount)
</script>

<style scoped>
.view-page {
  max-width: 760px;
  margin: 0 auto;
}

.card-header,
.actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-header h2 {
  margin: 0;
  font-size: 18px;
}

.actions {
  justify-content: flex-start;
  margin-top: 20px;
}

.environment-notice,
.retry-button {
  margin-bottom: 16px;
}

.account-number {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
